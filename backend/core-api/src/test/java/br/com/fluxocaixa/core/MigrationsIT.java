package br.com.fluxocaixa.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Proteções que valem mesmo se a aplicação falhar: imutabilidade e menor privilégio. */
class MigrationsIT extends IntegracaoBase {

    private static final String RESTRICT_VIOLATION = "23001";
    private static final String SEM_PERMISSAO = "42501";

    private String id;

    @BeforeEach
    void registrarLancamento() throws Exception {
        id = JsonPath.read(mvc.perform(registrar(operadorA(), novaChave(), corpo("10.00", CATEGORIA_A)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "DELETE FROM lancamento_caixa WHERE id = '%s'",
        "UPDATE lancamento_caixa SET valor = 1 WHERE id = '%s'",
        "UPDATE lancamento_caixa SET tipo = 'SAIDA' WHERE id = '%s'",
        "UPDATE lancamento_caixa SET data_lancamento = data_lancamento - 1 WHERE id = '%s'",
        "UPDATE lancamento_caixa SET status = 'ESTORNADO', valor = 1 WHERE id = '%s'",
        "TRUNCATE lancamento_caixa CASCADE"
    })
    void nemODonoDoEsquemaAlteraOuApagaLancamento(String sql) {
        recusa("core_migracao", sql.formatted(id), RESTRICT_VIOLATION);
    }

    @Test
    void statusSoVaiDeLiquidadoParaEstornado() throws SQLException {
        String estornar = "UPDATE lancamento_caixa SET status = 'ESTORNADO' WHERE id = '%s'".formatted(id);

        assertThat(executar("core_api", estornar)).isEqualTo(1);
        recusa("core_api", estornar, RESTRICT_VIOLATION);
        recusa("core_api", estornar.replace("ESTORNADO", "LIQUIDADO"), RESTRICT_VIOLATION);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
        "core_api     | DELETE FROM lancamento_caixa",
        "core_api     | UPDATE lancamento_caixa SET valor = 1",
        "core_api     | UPDATE categoria SET nome = 'x'",
        "core_api     | UPDATE outbox_event SET status = 'PUBLISHED'",
        "core_api     | SELECT 1 FROM log_auditoria",
        "core_api     | DELETE FROM log_auditoria",
        "core_api     | CREATE TABLE x (id INT)",
        "core_api     | UPDATE senha_provisoria SET expira_em = now()",
        "core_api     | DELETE FROM senha_provisoria",
        "outbox_relay | SELECT 1 FROM senha_provisoria",
        "outbox_relay | SELECT 1 FROM lancamento_caixa",
        "outbox_relay | SELECT documento FROM empresa",
        "outbox_relay | UPDATE outbox_event SET payload = '{}'",
        "outbox_relay | DELETE FROM outbox_event"
    })
    void cadaServicoTemSoOPrivilegioNecessario(String usuario, String sql) {
        recusa(usuario, sql, SEM_PERMISSAO);
    }

    @Test
    void relayLeEAtualizaASituacaoDoOutbox() throws SQLException {
        assertThat(executar("outbox_relay",
                "UPDATE outbox_event SET status = 'PUBLISHED', published_at = now() WHERE aggregate_id = '%s'"
                        .formatted(id))).isEqualTo(1);
    }

    @Test
    void relayLeONomeDaEmpresa() throws SQLException {
        assertThat(executar("outbox_relay", "SELECT id, ativo, razao_social FROM empresa")).isZero();
    }

    @Test
    void senhaProvisoriaTemUmaPendentePorUsuarioEAvisoSoNaRedefinicao() throws SQLException {
        String usuario = java.util.UUID.randomUUID().toString();
        String inserir = """
                INSERT INTO senha_provisoria (id, usuario_id, empresa_id, motivo, gerada_por, gerada_em, expira_em)
                VALUES (gen_random_uuid(), '%s', '%s', '%s', 'gerente.a', now(), now() + interval '72 hours')""";
        assertThat(executar("core_api", inserir.formatted(usuario, EMPRESA_A, "CADASTRO"))).isEqualTo(1);

        recusa("core_api", inserir.formatted(usuario, EMPRESA_A, "REDEFINICAO"), "23505");
        recusa("core_api", inserir.formatted(java.util.UUID.randomUUID(), EMPRESA_A, "OUTRO"), "23514");
        recusa("core_api", "UPDATE senha_provisoria SET aviso_lido_em = now() WHERE usuario_id = '%s'"
                .formatted(usuario), "23514");
        recusa("core_api", "UPDATE senha_provisoria SET situacao = 'OUTRA' WHERE usuario_id = '%s'"
                .formatted(usuario), "23514");
    }

    private static void recusa(String usuario, String sql, String estado) {
        assertThatThrownBy(() -> executar(usuario, sql))
                .isInstanceOfSatisfying(SQLException.class, e -> assertThat(e.getSQLState()).isEqualTo(estado));
    }

    private static int executar(String usuario, String sql) throws SQLException {
        try (Connection c = conexao(usuario); Statement s = c.createStatement()) {
            return s.execute(sql) ? 0 : s.getUpdateCount();
        }
    }
}
