package br.com.fluxocaixa.core.application.usecases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import br.com.fluxocaixa.core.application.dto.ComandoEstorno;
import br.com.fluxocaixa.core.application.dto.ComandoRegistro;
import br.com.fluxocaixa.core.application.dto.ResultadoRegistro;
import br.com.fluxocaixa.core.application.dto.UsuarioAutenticado;
import br.com.fluxocaixa.core.domain.model.Lancamento;
import br.com.fluxocaixa.core.domain.model.StatusLancamento;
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
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class LancamentoMetricasTest {

    private static final Instant AGORA = Instant.parse("2026-12-31T12:00:00Z");
    private static final UUID EMPRESA_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID CATEGORIA_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID MEIO_ID = UUID.fromString("33333333-3333-4333-8333-333333333333");

    @Test
    void contabilizaLancamentosNovosERepetidos() {
        EmpresaRepository empresas = mock();
        CategoriaRepository categorias = mock();
        MeioPagamentoRepository meios = mock();
        LancamentoRepository lancamentos = mock();
        SequenciaRepository sequencias = mock();
        Idempotencia idempotencia = mock();
        OutboxWriter outbox = mock();
        AuditoriaWriter auditoria = mock();
        SimpleMeterRegistry metricas = new SimpleMeterRegistry();

        EmpresaEntity empresa = empresaAtiva();
        CategoriaEntity categoria = mock();
        MeioPagamentoEntity meio = mock();
        LancamentoEntity salvo = mock();
        when(empresa.getId()).thenReturn(EMPRESA_ID);
        when(categoria.isAtivo()).thenReturn(true);
        when(empresas.findByIdAndAtivoTrue(EMPRESA_ID)).thenReturn(Optional.of(empresa));
        when(categorias.findByIdAndEmpresaId(CATEGORIA_ID, EMPRESA_ID)).thenReturn(Optional.of(categoria));
        when(meios.findById(MEIO_ID)).thenReturn(Optional.of(meio));
        when(sequencias.proxima(EMPRESA_ID)).thenReturn(1L);
        when(lancamentos.save(any(LancamentoEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(idempotencia.buscarRepetido(any(), any(), any()))
                .thenReturn(Optional.empty(), Optional.empty(), Optional.of(new ResultadoRegistro(salvo, false)));

        RegistrarLancamento caso = new RegistrarLancamento(
                empresas, categorias, meios, lancamentos, sequencias, idempotencia, outbox, auditoria,
                Clock.fixed(AGORA, ZoneOffset.UTC), metricas);
        UsuarioAutenticado usuario = new UsuarioAutenticado(EMPRESA_ID, "operador.a", false, null);
        ComandoRegistro comando = new ComandoRegistro(
                "chave-1", TipoLancamento.ENTRADA, new BigDecimal("100.00"), LocalDate.of(2026, 12, 31),
                CATEGORIA_ID, MEIO_ID, "Venda");

        caso.executar(usuario, comando);
        caso.executar(usuario, comando);

        assertThat(metricas.get("lancamentos.registrados")
                .tag("tipo", "ENTRADA").tag("idempotente", "false").counter().count()).isEqualTo(1);
        assertThat(metricas.get("lancamentos.registrados")
                .tag("tipo", "ENTRADA").tag("idempotente", "true").counter().count()).isEqualTo(1);
    }

    @Test
    void contabilizaEstornosNovosERepetidos() {
        EmpresaRepository empresas = mock();
        LancamentoRepository lancamentos = mock();
        SequenciaRepository sequencias = mock();
        Idempotencia idempotencia = mock();
        OutboxWriter outbox = mock();
        AuditoriaWriter auditoria = mock();
        SimpleMeterRegistry metricas = new SimpleMeterRegistry();

        UUID lancamentoId = UUID.randomUUID();
        EmpresaEntity empresa = empresaAtiva();
        LancamentoEntity original = mock();
        LancamentoEntity repetido = mock();
        when(empresas.findByIdAndAtivoTrue(EMPRESA_ID)).thenReturn(Optional.of(empresa));
        when(lancamentos.findByIdAndEmpresaId(lancamentoId, EMPRESA_ID)).thenReturn(Optional.of(original));
        when(original.dados()).thenReturn(new Lancamento(
                TipoLancamento.ENTRADA, StatusLancamento.LIQUIDADO, new BigDecimal("50.00"),
                LocalDate.of(2026, 12, 30), "Venda"));
        when(original.getEstornoDeId()).thenReturn(null);
        when(original.getId()).thenReturn(lancamentoId);
        when(original.getCategoria()).thenReturn(mock());
        when(original.getMeioPagamento()).thenReturn(mock());
        when(sequencias.proxima(EMPRESA_ID)).thenReturn(2L);
        when(lancamentos.save(any(LancamentoEntity.class))).thenAnswer(inv -> inv.getArgument(0));
        when(idempotencia.buscarRepetido(any(), any(), any()))
                .thenReturn(Optional.empty(), Optional.of(new ResultadoRegistro(repetido, false)));

        EstornarLancamento caso = new EstornarLancamento(
                empresas, lancamentos, sequencias, idempotencia, outbox, auditoria,
                Clock.fixed(AGORA, ZoneOffset.UTC), metricas);
        UsuarioAutenticado gerente = new UsuarioAutenticado(EMPRESA_ID, "gerente.a", true, null);
        ComandoEstorno comando = new ComandoEstorno("estorno-1", lancamentoId, "Erro");

        caso.executar(gerente, comando);
        caso.executar(gerente, comando);

        assertThat(metricas.get("lancamentos.estornados").tag("idempotente", "false").counter().count()).isEqualTo(1);
        assertThat(metricas.get("lancamentos.estornados").tag("idempotente", "true").counter().count()).isEqualTo(1);
    }

    private static EmpresaEntity empresaAtiva() {
        EmpresaEntity empresa = mock();
        when(empresa.getId()).thenReturn(EMPRESA_ID);
        when(empresa.getFuso()).thenReturn(ZoneId.of("America/Sao_Paulo"));
        return empresa;
    }
}
