package br.com.fluxocaixa.core.application;

import br.com.fluxocaixa.core.domain.Lancamento;
import br.com.fluxocaixa.core.domain.RegraNegocioException;
import br.com.fluxocaixa.core.domain.TipoLancamento;
import br.com.fluxocaixa.core.infrastructure.audit.AuditoriaWriter;
import br.com.fluxocaixa.core.infrastructure.outbox.OutboxWriter;
import br.com.fluxocaixa.core.infrastructure.persistence.CategoriaEntity;
import br.com.fluxocaixa.core.infrastructure.persistence.CategoriaRepository;
import br.com.fluxocaixa.core.infrastructure.persistence.EmpresaEntity;
import br.com.fluxocaixa.core.infrastructure.persistence.EmpresaRepository;
import br.com.fluxocaixa.core.infrastructure.persistence.LancamentoEntity;
import br.com.fluxocaixa.core.infrastructure.persistence.LancamentoRepository;
import br.com.fluxocaixa.core.infrastructure.persistence.MeioPagamentoEntity;
import br.com.fluxocaixa.core.infrastructure.persistence.MeioPagamentoRepository;
import br.com.fluxocaixa.core.infrastructure.persistence.SequenciaRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Registra um lançamento e seu evento na mesma transação, com idempotência (D7). */
@Service
public class RegistrarLancamento {

    public record Comando(
            String chaveIdempotencia, TipoLancamento tipo, BigDecimal valor, LocalDate data,
            UUID categoriaId, UUID meioPagamentoId, String descricao) {}

    /** @param novo falso quando a solicitação é repetição de um registro já confirmado */
    public record Resultado(LancamentoEntity lancamento, boolean novo) {}

    private final EmpresaRepository empresas;
    private final CategoriaRepository categorias;
    private final MeioPagamentoRepository meios;
    private final LancamentoRepository lancamentos;
    private final SequenciaRepository sequencias;
    private final OutboxWriter outbox;
    private final AuditoriaWriter auditoria;
    private final Clock relogio;

    public RegistrarLancamento(
            EmpresaRepository empresas, CategoriaRepository categorias, MeioPagamentoRepository meios,
            LancamentoRepository lancamentos, SequenciaRepository sequencias, OutboxWriter outbox,
            AuditoriaWriter auditoria, Clock relogio) {
        this.empresas = empresas;
        this.categorias = categorias;
        this.meios = meios;
        this.lancamentos = lancamentos;
        this.sequencias = sequencias;
        this.outbox = outbox;
        this.auditoria = auditoria;
        this.relogio = relogio;
    }

    @Transactional
    public Resultado executar(UsuarioAutenticado usuario, Comando comando) {
        Instant agora = relogio.instant().truncatedTo(ChronoUnit.MICROS);
        EmpresaEntity empresa = empresas.findByIdAndAtivoTrue(usuario.empresaId())
                .orElseThrow(EmpresaIndisponivelException::new);
        String hash = hash(comando);

        // Antes das demais regras: um reenvio após a meia-noite devolve o original.
        Optional<Resultado> repetido = buscarRepetido(empresa.getId(), comando, hash);
        if (repetido.isPresent()) {
            return repetido.get();
        }

        Lancamento dados = Lancamento.registrar(
                comando.tipo(), comando.valor(), comando.data(), comando.descricao(),
                LocalDate.ofInstant(agora, empresa.getFuso()));
        CategoriaEntity categoria = categorias.findByIdAndEmpresaId(comando.categoriaId(), empresa.getId())
                .filter(CategoriaEntity::isAtivo)
                .orElseThrow(() -> new RegraNegocioException(
                        "categoria-invalida", "A categoria não existe ou está inativa."));
        MeioPagamentoEntity meio = meios.findById(comando.meioPagamentoId())
                .orElseThrow(() -> new RegraNegocioException(
                        "meio-pagamento-invalido", "O meio de pagamento não existe."));

        // Envios simultâneos com a mesma chave esperam aqui; o segundo encontra o registro do primeiro.
        sequencias.bloquear(empresa.getId());
        repetido = buscarRepetido(empresa.getId(), comando, hash);
        if (repetido.isPresent()) {
            return repetido.get();
        }

        LancamentoEntity lancamento = lancamentos.save(new LancamentoEntity(
                UUID.randomUUID(), empresa.getId(), sequencias.proxima(empresa.getId()), dados, categoria, meio,
                comando.chaveIdempotencia(), hash, agora, usuario.nome()));
        outbox.gravar(lancamento, empresa.getFuso());
        auditoria.lancamentoRegistrado(empresa.getId(), lancamento.getId(), usuario.nome());
        return new Resultado(lancamento, true);
    }

    private Optional<Resultado> buscarRepetido(UUID empresaId, Comando comando, String hash) {
        return lancamentos.findByEmpresaIdAndChaveIdempotencia(empresaId, comando.chaveIdempotencia())
                .map(existente -> {
                    if (!existente.getHashRequisicao().equals(hash)) {
                        throw new ChaveReutilizadaException();
                    }
                    return new Resultado(existente, false);
                });
    }

    /** Representação canônica: "100.0" e "100.00" são a mesma solicitação. */
    private static String hash(Comando c) {
        String descricao = c.descricao() == null ? "" : c.descricao().strip();
        String canonico = String.join("|", "registro", c.tipo().name(),
                c.valor().stripTrailingZeros().toPlainString(), c.data().toString(),
                c.categoriaId().toString(), c.meioPagamentoId().toString(), descricao);
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(canonico.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
