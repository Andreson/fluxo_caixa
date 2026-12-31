package br.com.fluxocaixa.core.infrastructure.persistence.repositories;

import br.com.fluxocaixa.core.domain.model.MotivoSenha;
import br.com.fluxocaixa.core.infrastructure.persistence.entities.SenhaProvisoriaEntity;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class SenhaProvisoriaRepository {

    private static final Duration VALIDADE = Duration.ofHours(72);
    private static final String CAMPOS = "SELECT id, usuario_id, empresa_id, gerada_por, gerada_em FROM senha_provisoria ";

    private final JdbcClient jdbc;

    public SenhaProvisoriaRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Põe em fila as desabilitações da empresa, inclusive entre instâncias, até o fim da transação. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void bloquearGestao(UUID empresaId) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended('gestao-usuarios:' || ?, 0))")
                .param(empresaId.toString()).query((linha, i) -> i).single();
    }

    /** Substitui a pendente, se houver. @return quando a nova deixa de valer */
    @Transactional(propagation = Propagation.MANDATORY)
    public Instant registrar(UUID usuarioId, UUID empresaId, MotivoSenha motivo, String geradaPor, Instant agora) {
        jdbc.sql("UPDATE senha_provisoria SET situacao = 'SUBSTITUIDA' WHERE usuario_id = ? AND situacao = 'PENDENTE'")
                .param(usuarioId).update();
        Instant expiraEm = agora.plus(VALIDADE);
        jdbc.sql("""
                        INSERT INTO senha_provisoria
                            (id, usuario_id, empresa_id, motivo, gerada_por, gerada_em, expira_em)
                        VALUES (?, ?, ?, ?, ?, ?, ?)""")
                .params(UUID.randomUUID(), usuarioId, empresaId, motivo.name(), geradaPor, utc(agora), utc(expiraEm))
                .update();
        return expiraEm;
    }

    /** A linha fica reservada até o fim da transação; outra instância passa para a próxima. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<SenhaProvisoriaEntity> reservarVencida(Instant limite) {
        return jdbc.sql(CAMPOS + """
                        WHERE situacao = 'PENDENTE' AND expira_em <= ?
                        ORDER BY expira_em LIMIT 1 FOR UPDATE SKIP LOCKED""")
                .param(utc(limite)).query(SenhaProvisoriaRepository::ler).optional();
    }

    public void marcarUsada(UUID id) {
        encerrar(id, "USADA");
    }

    public void marcarExpirada(UUID id) {
        encerrar(id, "EXPIRADA");
    }

    public Optional<SenhaProvisoriaEntity> avisoNaoLido(UUID usuarioId) {
        return jdbc.sql(CAMPOS + """
                        WHERE usuario_id = ? AND motivo = 'REDEFINICAO' AND aviso_lido_em IS NULL
                        ORDER BY gerada_em DESC LIMIT 1""")
                .param(usuarioId).query(SenhaProvisoriaRepository::ler).optional();
    }

    public void confirmarAvisos(UUID usuarioId, Instant agora) {
        jdbc.sql("""
                        UPDATE senha_provisoria SET aviso_lido_em = ?
                        WHERE usuario_id = ? AND motivo = 'REDEFINICAO' AND aviso_lido_em IS NULL""")
                .params(utc(agora), usuarioId).update();
    }

    private void encerrar(UUID id, String situacao) {
        jdbc.sql("UPDATE senha_provisoria SET situacao = ? WHERE id = ?").params(situacao, id).update();
    }

    private static SenhaProvisoriaEntity ler(ResultSet linha, int numero) throws SQLException {
        return new SenhaProvisoriaEntity(
                linha.getObject("id", UUID.class), linha.getObject("usuario_id", UUID.class),
                linha.getObject("empresa_id", UUID.class), linha.getString("gerada_por"),
                linha.getObject("gerada_em", OffsetDateTime.class).toInstant());
    }

    private static OffsetDateTime utc(Instant instante) {
        return instante.atOffset(ZoneOffset.UTC);
    }
}
