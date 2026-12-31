package br.com.fluxocaixa.relay.infrastructure.cdc;

import br.com.fluxocaixa.relay.application.dto.TipoOutbox;
import br.com.fluxocaixa.relay.application.usecases.EstrategiaOutbox;
import br.com.fluxocaixa.relay.application.usecases.PublicarOutbox;
import br.com.fluxocaixa.relay.infrastructure.cdc.model.CdcProperties;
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
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.TaskScheduler;

/**
 * Recebe, pela replicação lógica, o aviso de cada evento confirmado (spec 002).
 *
 * <p>O aviso só acorda a instância; o lote é reservado por {@link PublicarOutbox}. Por isso todas as
 * instâncias podem receber todos os avisos e ainda assim dividir o trabalho.
 *
 * <p>Cada conexão tem um slot temporário próprio: o PostgreSQL o apaga quando ela cai e não acumula histórico
 * com o serviço parado. Quem garante a retomada é a situação PENDING, coberta por uma busca a cada 10 s.
 */
public class OutboxCdc implements EstrategiaOutbox {

    private static final String PREFIXO_SLOT = "outbox_cdc_";
    private static final String PUBLICACAO = "outbox_cdc";
    /** Sem resposta neste prazo, o PostgreSQL encerra a conexão e o slot. */
    private static final String TEMPO_LIMITE_SERVIDOR = "-c wal_sender_timeout=30s";
    private static final Duration VERIFICACAO = Duration.ofSeconds(5);
    private static final Duration BUSCA_DE_SEGURANCA = Duration.ofSeconds(10);
    private static final long PAUSA_MS = 20;
    private static final int TENTATIVAS_VISIBILIDADE = 50; // com a pausa, cerca de 1 s
    private static final long ESPERA_MAXIMA_MS = 30_000;
    private static final Logger LOG = LoggerFactory.getLogger(OutboxCdc.class);

    private enum Estado { PARADA, FALHA, LENDO }

    private final PublicarOutbox publicar;
    private final TaskScheduler agendador;
    private final CdcProperties propriedades;
    private final JdbcClient jdbc;
    private final AtomicBoolean buscando = new AtomicBoolean();
    private volatile Estado estado = Estado.PARADA;
    private volatile Thread leitura;
    private volatile String slot = "";
    private ScheduledFuture<?> busca;

    public OutboxCdc(PublicarOutbox publicar, TaskScheduler agendador, CdcProperties propriedades, JdbcClient jdbc) {
        this.publicar = publicar;
        this.agendador = agendador;
        this.propriedades = propriedades;
        this.jdbc = jdbc;
    }

    @Override
    public TipoOutbox tipo() {
        return TipoOutbox.CDC;
    }

    @Override
    public boolean pronta() {
        return estado == Estado.LENDO;
    }

    /** @return o slot da conexão atual, para métricas */
    public String slot() {
        return slot;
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
                criarSlot(pg);
                espera = 1_000;
                ler(conexao, pg);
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
        PGProperty.OPTIONS.set(p, TEMPO_LIMITE_SERVIDOR);
        return DriverManager.getConnection(propriedades.url(), p);
    }

    private static void verificarPreRequisitos(Connection conexao) throws SQLException {
        try (Statement s = conexao.createStatement();
                ResultSet r = s.executeQuery("SELECT current_setting('wal_level'), EXISTS ("
                        + "SELECT 1 FROM pg_publication WHERE pubname = '" + PUBLICACAO + "')")) {
            r.next();
            if (!"logical".equals(r.getString(1))) {
                throw new InterrupcaoException("o PostgreSQL precisa de wal_level=logical");
            }
            if (!r.getBoolean(2)) {
                throw new InterrupcaoException("falta a publicação outbox_cdc, criada pela migration V5");
            }
        }
    }

    private void criarSlot(PGConnection pg) throws SQLException {
        // Nome novo a cada conexão: o slot anterior pode levar alguns segundos para sumir.
        slot = PREFIXO_SLOT + UUID.randomUUID().toString().replace("-", "");
        pg.getReplicationAPI().createReplicationSlot().logical().withSlotName(slot)
                .withTemporaryOption().withOutputPlugin("pgoutput").make();
    }

    private void ler(Connection conexao, PGConnection pg) throws SQLException, InterruptedException {
        try (PGReplicationStream fluxo = pg.getReplicationAPI().replicationStream().logical().withSlotName(slot)
                .withSlotOption("proto_version", "1").withSlotOption("publication_names", PUBLICACAO)
                .withStatusInterval(10, TimeUnit.SECONDS).start()) {
            mudarPara(Estado.LENDO);
            // O que foi confirmado antes do slot não é avisado.
            agendador.schedule(this::buscarPendentes, Instant.now());

            Set<UUID> ids = new LinkedHashSet<>();
            int tentativas = 0;
            boolean haPendentes = false;
            long proximaVerificacao = System.nanoTime() + VERIFICACAO.toNanos();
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
                    int avisados = ids.size();
                    ids.retainAll(publicar.aindaNaoVisiveis(ids));
                    haPendentes |= ids.size() < avisados;
                    tentativas = ids.isEmpty() ? 0 : tentativas + 1;
                    if (tentativas >= TENTATIVAS_VISIBILIDADE) {
                        ids.clear(); // fica para a busca de segurança
                        tentativas = 0;
                    }
                }
                if (haPendentes) {
                    // Um lote por volta, para continuar respondendo ao PostgreSQL.
                    haPendentes = publicar.executar();
                }
                // A pendência está na tabela, então o histórico lido já pode ser descartado.
                LogSequenceNumber lido = fluxo.getLastReceiveLSN();
                fluxo.setAppliedLSN(lido);
                fluxo.setFlushedLSN(lido);
                if (System.nanoTime() > proximaVerificacao) {
                    verificarConexao(conexao);
                    proximaVerificacao = System.nanoTime() + VERIFICACAO.toNanos();
                }
                if (!haPendentes && (mensagem == null || !ids.isEmpty())) {
                    dormir(PAUSA_MS);
                }
            }
        }
    }

    /**
     * Uma conexão rompida em silêncio parece apenas ociosa. O PostgreSQL percebe a falta de resposta e remove o
     * slot; aqui se confere, por outra conexão, se ele ainda existe.
     */
    private void verificarConexao(Connection conexao) throws SQLException {
        boolean existe = jdbc.sql("SELECT EXISTS (SELECT 1 FROM pg_replication_slots WHERE slot_name = ? AND active)")
                .param(slot).query(Boolean.class).single();
        if (!existe) {
            // Sem isto, o fechamento normal esperaria uma resposta que não virá.
            conexao.abort(Runnable::run);
            throw new InterrupcaoException("conexão de replicação perdida");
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
            case InterrupcaoException p -> p.getMessage();
            case SQLException s -> "SQLSTATE " + s.getSQLState();
            default -> e.getClass().getSimpleName();
        };
    }

    private static final class InterrupcaoException extends RuntimeException {
        InterrupcaoException(String mensagem) {
            super(mensagem);
        }
    }
}
