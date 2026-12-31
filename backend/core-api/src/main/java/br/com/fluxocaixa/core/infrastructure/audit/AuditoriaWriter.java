package br.com.fluxocaixa.core.infrastructure.audit;

import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Trilha somente de inserção. Participa da transação corrente, quando houver. */
@Component
public class AuditoriaWriter {

    private final JdbcClient jdbc;

    public AuditoriaWriter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void lancamentoRegistrado(UUID empresaId, UUID lancamentoId, String usuario) {
        gravar(empresaId, "lancamento_caixa", lancamentoId, "REGISTRO", usuario);
    }

    public void lancamentoEstornado(UUID empresaId, UUID estornoId, String usuario) {
        gravar(empresaId, "lancamento_caixa", estornoId, "ESTORNO", usuario);
    }

    public void categoriaCriada(UUID empresaId, UUID categoriaId, String usuario) {
        gravar(empresaId, "categoria", categoriaId, "CRIACAO", usuario);
    }

    public void categoriaInativada(UUID empresaId, UUID categoriaId, String usuario) {
        gravar(empresaId, "categoria", categoriaId, "INATIVACAO", usuario);
    }

    /** @param usuarioId afetado; nulo no pedido de cadastro. Nome e e-mail nunca entram na trilha. */
    public void usuario(UUID empresaId, UUID usuarioId, String acao, String autor) {
        gravar(empresaId, "usuario", usuarioId, acao, autor);
    }

    public void acessoNegado(UUID empresaId, String usuario) {
        gravar(empresaId, "core-api", null, "ACESSO_NEGADO", usuario);
    }

    private void gravar(UUID empresaId, String entidade, UUID entidadeId, String acao, String usuario) {
        jdbc.sql("""
                        INSERT INTO log_auditoria (id, empresa_id, nome_entidade, entidade_id, acao, executado_por)
                        VALUES (?, ?, ?, ?, ?, ?)""")
                .params(UUID.randomUUID(), empresaId, entidade, entidadeId, acao, usuario)
                .update();
    }
}
