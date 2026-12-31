package br.com.fluxocaixa.relay.infrastructure.cdc;

import br.com.fluxocaixa.relay.application.EstrategiaOutbox;
import br.com.fluxocaixa.relay.application.PublicarOutbox;
import br.com.fluxocaixa.relay.application.TipoOutbox;
import java.nio.ByteBuffer;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.postgresql.PGConnection;
import org.postgresql.PGProperty;
import org.postgresql.replication.LogSequenceNumber;
import org.postgresql.replication.PGReplicationStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.TaskScheduler;

/**
 * Recebe, pela replicação lógica, o id de cada evento confirmado (spec 002).
 *
 * <p>O slot é temporário: o PostgreSQL o apaga quando a conexão cai e não acumula histórico com o serviço
 * parado. Quem garante a retomada é a situação PENDING, coberta por uma busca a cada 10 s.
 */
public class OutboxCdc implements EstrategiaOutbox {

    public static final String SLOT = "outbox_cdc";
    private static final String PUBLICACAO = "outbox_cdc";
    private static final String JA_EXISTE = "42710";
    private static final Duration BUSCA_DE_SEGURANCA = Duration.ofSeconds(10);
    private static final long PAUSA_MS = 20;
    private static final int TENTATIVAS_VISIBILIDADE = 50; // com a pausa, cerca de 1 s
    private static final long ESPERA_RESERVA_MS = 5_000;
    private static final long ESPERA_MAXIMA_MS = 30_000;
    private static final Logger LOG = LoggerFactory.getLogger(OutboxCdc.class);

    private enum Estado { PARADA, FALHA, RESERVA, LENDO }

    private final PublicarOutbox publicar;
    private final TaskScheduler agendador;
    private final CdcProperties propriedades;
    private final AtomicBoolean buscando = new AtomicBoolean();
    private volatile Estado estado = Estado.PARADA;
    private volatile Thread leitura;
    private ScheduledFuture<?> busca;

    public OutboxCdc(PublicarOutbox publicar, TaskScheduler agendador, CdcProperties propriedades) {
        this.publicar = publicar;
        this.agendador = agendador;
        this.propriedades = propriedades;
    }

    @Override
    public TipoOutbox tipo() {
        return TipoOutbox.CDC;
    }

    /** A instância de reserva também está pronta: outra lê, e esta assume se ela cair. */
    @Override
    public boolean pronta() {
        return estado == Estado.LENDO || estado == Estado.RESERVA;
    }

    /** @return verdadeiro se é esta instância que recebe os avisos */
    public boolean lendo() {
        return estado == Estado.LENDO;
    }

    @Override
    public synchronized void start() {
        if (leitura == null) {
            leitura = Thread.ofPlatform().name("outbox-cdc").unstarted(this::manterLeitura);
            leitura.start();
            busca = agendador.scheduleWithFixedDelay(this::buscarPendentes, BUSCA_DE_SEGURANCA);
        }
    }

    @Override
    public synchronized void stop() {
        Thread atual = leitura;
        if (atual == null) {
            return;
        }
        leitura = null;
        busca.cancel(false);
        atual.interrupt();
        try {
            atual.join(Duration.ofSeconds(10));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        estado = Estado.PARADA;
    }

    @Override
    public boolean isRunning() {
        return leitura != null;
    }

    private boolean ativa() {
        return leitura == Thread.currentThread();
    }

    private void manterLeitura() {
        long espera = 1_000;
        while (ativa()) {
            try (Connection conexao = conectar()) {
                verificarPreRequisitos(conexao);
                PGConnection pg = conexao.unwrap(PGConnection.class);
                if (criarSlot(pg)) {
                    espera = 1_000;
                    ler(pg);
                } else {
                    mudarPara(Estado.RESERVA);
                    dormir(ESPERA_RESERVA_MS);
                }
            } catch (InterruptedException e) {
                return;
            } catch (SQLException | RuntimeException e) {
                if (!ativa()) {
                    return;
                }
                estado = Estado.FALHA;
                LOG.warn("CDC interrompido ({}); nova tentativa em {} ms", motivo(e), espera);
                try {
                    dormir(espera);
                } catch (InterruptedException i) {
                    return;
                }
                espera = Math.min(espera * 2, ESPERA_MAXIMA_MS);
            }
        }
    }

    private Connection conectar() throws SQLException {
        Properties p = new Properties();
        PGProperty.USER.set(p, propriedades.usuario());
        PGProperty.PASSWORD.set(p, propriedades.senha());
        PGProperty.REPLICATION.set(p, "database");
        PGProperty.ASSUME_MIN_SERVER_VERSION.set(p, "17");
        PGProperty.PREFER_QUERY_MODE.set(p, "simple");
        PGProperty.CONNECT_TIMEOUT.set(p, 5);
        PGProperty.TCP_KEEP_ALIVE.set(p, true);
        return DriverManager.getConnection(propriedades.url(), p);
    }

    private static void verificarPreRequisitos(Connection conexao) throws SQLException {
        try (Statement s = conexao.createStatement();
                ResultSet r = s.executeQuery("SELECT current_setting('wal_level'), EXISTS ("
                        + "SELECT 1 FROM pg_publication WHERE pubname = '" + PUBLICACAO + "')")) {
            r.next();
            if (!"logical".equals(r.getString(1))) {
                throw new PreRequisitoException("o PostgreSQL precisa de wal_level=logical");
            }
            if (!r.getBoolean(2)) {
                throw new PreRequisitoException("falta a publicação outbox_cdc, criada pela migration V5");
            }
        }
    }

    /** @return falso se outra instância já está lendo */
    private static boolean criarSlot(PGConnection pg) throws SQLException {
        try {
            pg.getReplicationAPI().createReplicationSlot().logical().withSlotName(SLOT)
                    .withTemporaryOption().withOutputPlugin("pgoutput").make();
            return true;
        } catch (SQLException e) {
            if (JA_EXISTE.equals(e.getSQLState())) {
                return false;
            }
            throw e;
        }
    }

    private void ler(PGConnection pg) throws SQLException, InterruptedException {
        try (PGReplicationStream fluxo = pg.getReplicationAPI().replicationStream().logical().withSlotName(SLOT)
                .withSlotOption("proto_version", "1").withSlotOption("publication_names", PUBLICACAO)
                .withStatusInterval(10, TimeUnit.SECONDS).start()) {
            mudarPara(Estado.LENDO);
            // O que foi confirmado antes do slot não é avisado.
            agendador.schedule(this::buscarPendentes, Instant.now());

            Set<UUID> ids = new LinkedHashSet<>();
            int tentativas = 0;
            while (ativa()) {
                ByteBuffer mensagem = fluxo.readPending();
                if (mensagem != null) {
                    LeitorPgoutput.idIncluido(mensagem).ifPresent(ids::add);
                    if (ids.size() < PublicarOutbox.LOTE) {
                        continue;
                    }
                }
                if (!ids.isEmpty()) {
                    // O aviso pode chegar um instante antes de a linha ficar visível para as outras sessões.
                    ids.retainAll(publicar.executar(ids));
                    tentativas = ids.isEmpty() ? 0 : tentativas + 1;
                    if (tentativas >= TENTATIVAS_VISIBILIDADE) {
                        ids.clear(); // fica para a busca de segurança
                        tentativas = 0;
                    }
                }
                // A pendência está na tabela, então o histórico lido já pode ser descartado.
                LogSequenceNumber lido = fluxo.getLastReceiveLSN();
                fluxo.setAppliedLSN(lido);
                fluxo.setFlushedLSN(lido);
                if (mensagem == null || !ids.isEmpty()) {
                    dormir(PAUSA_MS);
                }
            }
        }
    }

    private void buscarPendentes() {
        if (!buscando.compareAndSet(false, true)) {
            return;
        }
        try {
            while (isRunning() && publicar.executar()) {
                // Esvazia o acúmulo.
            }
        } catch (RuntimeException e) {
            LOG.warn("Falha na busca de segurança: {}", e.getClass().getSimpleName());
        } finally {
            buscando.set(false);
        }
    }

    private void mudarPara(Estado novo) {
        if (estado != novo) {
            LOG.info("CDC: {}", novo);
            estado = novo;
        }
    }

    private static void dormir(long ms) throws InterruptedException {
        Thread.sleep(ms);
    }

    /** Sem a mensagem do driver, que pode trazer dados. */
    private static String motivo(Exception e) {
        return switch (e) {
            case PreRequisitoException p -> p.getMessage();
            case SQLException s -> "SQLSTATE " + s.getSQLState();
            default -> e.getClass().getSimpleName();
        };
    }

    private static final class PreRequisitoException extends RuntimeException {
        PreRequisitoException(String mensagem) {
            super(mensagem);
        }
    }
}
