package br.com.fluxocaixa.core.application.usecases;

import br.com.fluxocaixa.core.application.dto.ComandoEstorno;
import br.com.fluxocaixa.core.application.dto.ResultadoRegistro;
import br.com.fluxocaixa.core.application.dto.UsuarioAutenticado;
import br.com.fluxocaixa.core.application.exceptions.EmpresaIndisponivelException;
import br.com.fluxocaixa.core.application.exceptions.NaoEncontradoException;
import br.com.fluxocaixa.core.domain.model.Estorno;
import br.com.fluxocaixa.core.infrastructure.audit.AuditoriaWriter;
import br.com.fluxocaixa.core.infrastructure.outbox.OutboxWriter;
import br.com.fluxocaixa.core.infrastructure.persistence.entities.EmpresaEntity;
import br.com.fluxocaixa.core.infrastructure.persistence.entities.LancamentoEntity;
import br.com.fluxocaixa.core.infrastructure.persistence.repositories.EmpresaRepository;
import br.com.fluxocaixa.core.infrastructure.persistence.repositories.LancamentoRepository;
import br.com.fluxocaixa.core.infrastructure.persistence.repositories.SequenciaRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Corrige um lançamento com outro inverso; o original só muda de situação (Princípio I). */
@Service
public class EstornarLancamento {

    private final EmpresaRepository empresas;
    private final LancamentoRepository lancamentos;
    private final SequenciaRepository sequencias;
    private final Idempotencia idempotencia;
    private final OutboxWriter outbox;
    private final AuditoriaWriter auditoria;
    private final Clock relogio;
    private final Counter estornosNovos;
    private final Counter estornosRepetidos;

    public EstornarLancamento(
            EmpresaRepository empresas, LancamentoRepository lancamentos, SequenciaRepository sequencias,
            Idempotencia idempotencia, OutboxWriter outbox, AuditoriaWriter auditoria, Clock relogio,
            MeterRegistry metricas) {
        this.empresas = empresas;
        this.lancamentos = lancamentos;
        this.sequencias = sequencias;
        this.idempotencia = idempotencia;
        this.outbox = outbox;
        this.auditoria = auditoria;
        this.relogio = relogio;
        this.estornosNovos = Counter.builder("lancamentos.estornados")
                .description("Lançamentos estornados por idempotência")
                .tag("idempotente", "false")
                .register(metricas);
        this.estornosRepetidos = Counter.builder("lancamentos.estornados")
                .description("Lançamentos estornados por idempotência")
                .tag("idempotente", "true")
                .register(metricas);
    }

    @Transactional
    public ResultadoRegistro executar(UsuarioAutenticado usuario, ComandoEstorno comando) {
        Instant agora = relogio.instant().truncatedTo(ChronoUnit.MICROS);
        EmpresaEntity empresa = empresas.findByIdAndAtivoTrue(usuario.empresaId())
                .orElseThrow(EmpresaIndisponivelException::new);
        String hash = Idempotencia.hash("estorno", comando.lancamentoId().toString(), comando.motivo().strip());

        // O bloqueio serializa gerentes simultâneos: o segundo já lê o original estornado.
        sequencias.bloquear(empresa.getId());
        Optional<ResultadoRegistro> repetido =
                idempotencia.buscarRepetido(empresa.getId(), comando.chaveIdempotencia(), hash);
        if (repetido.isPresent()) {
            estornosRepetidos.increment();
            return repetido.get();
        }

        LancamentoEntity original = lancamentos.findByIdAndEmpresaId(comando.lancamentoId(), empresa.getId())
                .orElseThrow(() -> new NaoEncontradoException("Lançamento não encontrado."));
        Estorno estorno = Estorno.de(
                original.dados(), original.getEstornoDeId() != null, comando.motivo(),
                LocalDate.ofInstant(agora, empresa.getFuso()));

        // A categoria do original é mantida, mesmo que tenha sido inativada.
        LancamentoEntity lancamento = lancamentos.save(new LancamentoEntity(
                UUID.randomUUID(), empresa.getId(), sequencias.proxima(empresa.getId()), estorno.lancamento(),
                original.getCategoria(), original.getMeioPagamento(), original.getId(), estorno.motivo(),
                comando.chaveIdempotencia(), hash, agora, usuario.nome()));
        original.marcarEstornado();
        outbox.gravar(lancamento, empresa.getFuso());
        auditoria.lancamentoEstornado(empresa.getId(), lancamento.getId(), usuario.nome());
        estornosNovos.increment();
        return new ResultadoRegistro(lancamento, true);
    }
}
