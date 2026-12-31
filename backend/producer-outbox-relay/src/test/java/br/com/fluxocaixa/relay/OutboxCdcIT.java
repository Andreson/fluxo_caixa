package br.com.fluxocaixa.relay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.fluxocaixa.relay.application.dto.TipoOutbox;
import br.com.fluxocaixa.relay.infrastructure.cdc.OutboxCdc;
import br.com.fluxocaixa.relay.infrastructure.cdc.model.CdcProperties;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = {"OUTBOX_TYPE=cdc", "OUTBOX_CDC_DB_PASSWORD=teste"})
class OutboxCdcIT extends GarantiasOutbox {

    @Autowired
    private MeterRegistry metricas;

    @Override
    TipoOutbox tipoEsperado() {
        return TipoOutbox.CDC;
    }

    @Test
    void publicaEmAteMeioSegundo() {
        List<Long> atrasos = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            pendente(EMPRESA_A, "TransactionRecorded");
            long confirmado = System.nanoTime();
            proximoEvento();
            atrasos.add((System.nanoTime() - confirmado) / 1_000_000);
        }
        atrasos.sort(null);
        // A busca de segurança leva até 10 s: este tempo só é possível pelo CDC.
        assertThat(atrasos.get(94)).as("p95 em ms, de %s", atrasos).isLessThan(500);
    }

    @Test
    void transacaoDesfeitaNaoGeraEvento() throws SQLException {
        try (Connection c = DriverManager.getConnection(url(), "core_migracao", "teste")) {
            c.setAutoCommit(false);
            pendente(JdbcClient.create(new SingleConnectionDataSource(c, true)), EMPRESA_A, "TransactionRecorded");
            c.rollback();
        }
        UUID confirmado = pendente(EMPRESA_A, "TransactionRecorded");

        assertThat(recebidas()).containsExactly(confirmado.toString());
    }

    @Test
    void conexaoDerrubadaEReabertaSemPerda() {
        superusuario.sql("SELECT pg_terminate_backend(active_pid) FROM pg_replication_slots ")
                .query().listOfRows();
        List<String> ids = registrar(50);

        esperar("todos publicados", LIMITE, () -> pendentes() == 0);
        esperar("CDC lendo de novo", LIMITE, estrategia::pronta);
        assertThat(recebidas()).containsExactlyInAnyOrderElementsOf(ids);
    }

    @Test
    void duasInstanciasLeemAoMesmoTempoEUmaBastaSeAOutraParar() {
        OutboxCdc outra = new OutboxCdc(publicar, agendador, cdc(), jdbc);
        outra.start();
        try {
            esperar("as duas lendo", LIMITE, () -> outra.pronta() && slots() == 2);
            List<String> ids = new ArrayList<>(registrar(300));
            esperar("publicados pelas duas", LIMITE, () -> pendentes() == 0);

            estrategia.stop();
            ids.addAll(registrar(50));
            esperar("publicados pela que ficou", Duration.ofSeconds(5), () -> pendentes() == 0);

            assertThat(recebidas()).containsExactlyInAnyOrderElementsOf(ids);
        } finally {
            outra.stop();
        }
    }

    @Test
    void conexaoRompidaEmSilencioEPercebidaERefeita() throws Exception {
        estrategia.stop();
        try (ProxyMudo proxy = new ProxyMudo(url())) {
            OutboxCdc cdc = new OutboxCdc(publicar, agendador,
                    new CdcProperties(proxy.url(), "outbox_cdc", "teste"), jdbc);
            cdc.start();
            try {
                esperar("lendo pelo proxy", LIMITE, cdc::pronta);
                String slotAnterior = cdc.slot();

                proxy.emudecer();

                esperar("conexão refeita", Duration.ofSeconds(90),
                        () -> cdc.pronta() && !cdc.slot().equals(slotAnterior));
                pendente(EMPRESA_A, "TransactionRecorded");
                esperar("CDC publica de novo", Duration.ofSeconds(5), () -> pendentes() == 0);
            } finally {
                cdc.stop();
            }
        }
    }

    @Test
    void depoisDeParadoNaoRetemHistoricoNoBanco() {
        assertThat(slots()).isEqualTo(1);
        assertThat(metricas.get("outbox.cdc.retido").gauge().value()).isGreaterThanOrEqualTo(0);
        assertThat(metricas.get("outbox.cdc.atraso").gauge().value()).isGreaterThanOrEqualTo(0);

        estrategia.stop();

        esperar("slot removido", LIMITE, () -> slots() == 0);
    }

    @Test
    void semAPublicacaoFicaNaoProntoMasNaoPerdeEventos() {
        estrategia.stop();
        banco.sql("DROP PUBLICATION outbox_cdc").update();
        try {
            estrategia.start();
            UUID id = pendente(EMPRESA_A, "TransactionRecorded");
            esperar("publicado pela busca de segurança", LIMITE, () -> status(id).equals("PUBLISHED"));
            assertThat(estrategia.pronta()).isFalse();
        } finally {
            banco.sql("CREATE PUBLICATION outbox_cdc FOR TABLE outbox_event (id) WITH (publish = 'insert')").update();
        }
        esperar("recupera-se sozinho", LIMITE, estrategia::pronta);
    }

    @Test
    void oUsuarioDoCdcNaoLeAsTabelas() {
        JdbcClient cdc = JdbcClient.create(new DriverManagerDataSource(url(), "outbox_cdc", "teste"));
        for (String tabela : List.of("outbox_event", "lancamento_caixa", "empresa")) {
            assertThatThrownBy(() -> cdc.sql("SELECT 1 FROM public." + tabela).query().listOfRows())
                    .hasMessageContaining("permission denied");
        }
    }
}
