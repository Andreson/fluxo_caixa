package br.com.fluxocaixa.core.application.usecases;

import br.com.fluxocaixa.core.application.dto.ComandoRegistro;
import br.com.fluxocaixa.core.application.dto.ResultadoRegistro;
import br.com.fluxocaixa.core.application.dto.UsuarioAutenticado;
import br.com.fluxocaixa.core.application.exceptions.EmpresaIndisponivelException;
import br.com.fluxocaixa.core.domain.exceptions.RegraNegocioException;
import br.com.fluxocaixa.core.domain.model.Lancamento;
import br.com.fluxocaixa.core.domain.model.TipoLancamento;
import br.com.fluxocaixa.core.infrastructure.audit.AuditoriaWriter;
import br.com.fluxocaixa.core.infrastructure.outbox.OutboxWriter;
import br.com.fluxocaixa.core.infrastructure.persistence.entities.CategoriaEntity;
import br.com.fluxocaixa.core.infrastructure.persistence.entities.EmpresaEntity;
import br.com.fluxocaixa.core.infrastructure.persistence.entities.LancamentoEntity;
import br.com.fluxocaixa.core.infrastructure.persistence.entities.MeioPagamentoEntity;
import br.com.fluxocaixa.core.infrastructure.persistence.repositories.CategoriaRepository;
import br.com.fluxocaixa.core.infrastructure.persistence.repositories.EmpresaRepository;
import br.com.fluxocaixa.core.infrastructure.persistence.repositories.LancamentoRepository;
import br.com.fluxocaixa.core.infrastructure.persistence.repositories.MeioPagamentoRepository;
import br.com.fluxocaixa.core.infrastructure.persistence.repositories.SequenciaRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Registra um lançamento e seu evento na mesma transação, com idempotência (D7). */
@Service
public class RegistrarLancamento {

    private final EmpresaRepository empresas;
    private final CategoriaRepository categorias;
    private final MeioPagamentoRepository meios;
    private final LancamentoRepository lancamentos;
    private final SequenciaRepository sequencias;
    private final Idempotencia idempotencia;
    private final OutboxWriter outbox;
    private final AuditoriaWriter auditoria;
    private final Clock relogio;
    private final MeterRegistry metricas;

    public RegistrarLancamento(
            EmpresaRepository empresas, CategoriaRepository categorias, MeioPagamentoRepository meios,
            LancamentoRepository lancamentos, SequenciaRepository sequencias, Idempotencia idempotencia,
            OutboxWriter outbox, AuditoriaWriter auditoria, Clock relogio, MeterRegistry metricas) {
        this.empresas = empresas;
        this.categorias = categorias;
        this.meios = meios;
        this.lancamentos = lancamentos;
        this.sequencias = sequencias;
        this.idempotencia = idempotencia;
        this.outbox = outbox;
        this.auditoria = auditoria;
        this.relogio = relogio;
        this.metricas = metricas;
    }

    @Transactional
    public ResultadoRegistro executar(UsuarioAutenticado usuario, ComandoRegistro comando) {
        Instant agora = relogio.instant().truncatedTo(ChronoUnit.MICROS);
        EmpresaEntity empresa = empresas.findByIdAndAtivoTrue(usuario.empresaId())
                .orElseThrow(EmpresaIndisponivelException::new);
        String hash = hash(comando);

        // Antes das demais regras: um reenvio após a meia-noite devolve o original.
        Optional<ResultadoRegistro> repetido =
                idempotencia.buscarRepetido(empresa.getId(), comando.chaveIdempotencia(), hash);
        if (repetido.isPresent()) {
            contabilizar(comando.tipo(), true);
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
        repetido = idempotencia.buscarRepetido(empresa.getId(), comando.chaveIdempotencia(), hash);
        if (repetido.isPresent()) {
            contabilizar(comando.tipo(), true);
            return repetido.get();
        }

        LancamentoEntity lancamento = lancamentos.save(new LancamentoEntity(
                UUID.randomUUID(), empresa.getId(), sequencias.proxima(empresa.getId()), dados, categoria, meio,
                null, null, comando.chaveIdempotencia(), hash, agora, usuario.nome()));
        outbox.gravar(lancamento, empresa.getFuso());
        auditoria.lancamentoRegistrado(empresa.getId(), lancamento.getId(), usuario.nome());
        contabilizar(comando.tipo(), false);
        return new ResultadoRegistro(lancamento, true);
    }

    private void contabilizar(TipoLancamento tipo, boolean idempotente) {
        Counter.builder("lancamentos.registrados")
                .description("Lançamentos registrados por tipo e idempotência")
                .tag("tipo", tipo.name())
                .tag("idempotente", String.valueOf(idempotente))
                .register(metricas)
                .increment();
    }

    /** Representação canônica: "100.0" e "100.00" são a mesma solicitação. */
    private static String hash(ComandoRegistro c) {
        return Idempotencia.hash("registro", c.tipo().name(), c.valor().stripTrailingZeros().toPlainString(),
                c.data().toString(), c.categoriaId().toString(), c.meioPagamentoId().toString(),
                c.descricao() == null ? "" : c.descricao().strip());
    }
}
