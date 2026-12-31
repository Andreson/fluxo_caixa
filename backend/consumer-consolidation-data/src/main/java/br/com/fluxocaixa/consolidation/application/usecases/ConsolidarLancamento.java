package br.com.fluxocaixa.consolidation.application.usecases;

import br.com.fluxocaixa.consolidation.domain.model.ControleConsolidacao;
import br.com.fluxocaixa.consolidation.domain.model.SaldoDiario;
import br.com.fluxocaixa.consolidation.domain.model.SaldoDiario.Movimento;
import br.com.fluxocaixa.consolidation.infrastructure.mongo.config.TransacaoMongo;
import br.com.fluxocaixa.consolidation.infrastructure.mongo.repositories.ProjecoesRepository;
import br.com.fluxocaixa.events.TransactionEvent;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.stereotype.Service;

/** Aplica um lançamento a todas as projeções em uma transação, na ordem definida em D2. */
@Service
public class ConsolidarLancamento {

    private final TransacaoMongo transacao;
    private final ProjecoesRepository projecoes;
    private final Clock relogio;
    private final Counter aplicados;
    private final Counter duplicados;

    public ConsolidarLancamento(
            TransacaoMongo transacao, ProjecoesRepository projecoes, Clock relogio, MeterRegistry metricas) {
        this.transacao = transacao;
        this.projecoes = projecoes;
        this.relogio = relogio;
        this.aplicados = Counter.builder("consolidacao.processados")
                .description("Eventos processados pela consolidação")
                .tag("resultado", "aplicado")
                .register(metricas);
        this.duplicados = Counter.builder("consolidacao.processados")
                .description("Eventos processados pela consolidação")
                .tag("resultado", "duplicado")
                .register(metricas);
    }

    public void executar(TransactionEvent evento) {
        AtomicBoolean duplicado = new AtomicBoolean();
        transacao.executar(() -> duplicado.set(!aplicar(evento)));
        (duplicado.get() ? duplicados : aplicados).increment();
    }

    private boolean aplicar(TransactionEvent e) {
        ControleConsolidacao controle = projecoes.bloquearControle(e.empresaId());
        if (projecoes.jaProcessado(e.eventId())) {
            return false;
        }
        BigDecimal valor = new BigDecimal(e.valor());
        Movimento movimento = new Movimento("ENTRADA".equals(e.tipo()), valor);
        LocalDate dia = e.dataLancamento();

        projecoes.marcarProcessado(e, relogio.instant());
        projecoes.gravarExtrato(e, valor, LocalDate.ofInstant(e.criadoEm(), ZoneId.of(e.fusoHorario())));
        projecoes.somarTotais(e, valor);
        SaldoDiario saldo = projecoes.saldoDoDia(e.empresaId(), dia).aplicar(movimento);
        projecoes.gravarSaldo(e.empresaId(), dia, saldo);
        projecoes.deslocarDiasPosteriores(e.empresaId(), dia, movimento.efeito());
        projecoes.gravarControle(e.empresaId(), controle.aplicar(e.sequencia()), e.fusoHorario());
        return true;
    }
}
