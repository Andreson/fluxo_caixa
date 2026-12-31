package br.com.fluxocaixa.relay;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/** Repassa TCP e, quando emudecido, descarta os dados das conexões abertas sem fechá-las. */
final class ProxyMudo implements AutoCloseable {

    private final ServerSocket entrada = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
    private final List<Socket> sockets = new CopyOnWriteArrayList<>();
    private final URI destino;
    private volatile AtomicBoolean mudo = new AtomicBoolean();

    ProxyMudo(String urlJdbc) throws IOException {
        destino = URI.create(urlJdbc.substring("jdbc:".length()));
        Thread.ofVirtual().start(this::aceitar);
    }

    String url() {
        return "jdbc:postgresql://127.0.0.1:" + entrada.getLocalPort() + destino.getPath();
    }

    /** Vale para as conexões atuais; as próximas funcionam. */
    void emudecer() {
        AtomicBoolean atual = mudo;
        mudo = new AtomicBoolean();
        atual.set(true);
    }

    private void aceitar() {
        try {
            while (true) {
                Socket cliente = entrada.accept();
                Socket servidor = new Socket(destino.getHost(), destino.getPort());
                sockets.addAll(List.of(cliente, servidor));
                AtomicBoolean grupo = mudo;
                Thread.ofVirtual().start(() -> repassar(cliente, servidor, grupo));
                Thread.ofVirtual().start(() -> repassar(servidor, cliente, grupo));
            }
        } catch (IOException e) {
            // Proxy encerrado.
        }
    }

    private static void repassar(Socket de, Socket para, AtomicBoolean mudo) {
        byte[] dados = new byte[8192];
        try {
            for (int n; (n = de.getInputStream().read(dados)) >= 0; ) {
                if (!mudo.get()) {
                    para.getOutputStream().write(dados, 0, n);
                }
            }
            if (!mudo.get()) {
                para.close();
            }
        } catch (IOException e) {
            // Conexão encerrada.
        }
    }

    @Override
    public void close() throws IOException {
        entrada.close();
        for (Socket s : sockets) {
            s.close();
        }
    }
}
