package br.com.fluxocaixa.reports.application;

import br.com.fluxocaixa.reports.application.RelatorioSaldo.Dia;
import br.com.fluxocaixa.reports.application.RelatorioSaldo.LancamentoTardio;
import br.com.fluxocaixa.reports.infrastructure.cache.RelatorioCache;
import br.com.fluxocaixa.reports.infrastructure.mongo.ProjecoesLeituraRepository;
import br.com.fluxocaixa.reports.infrastructure.mongo.ProjecoesLeituraRepository.Controle;
import br.com.fluxocaixa.reports.infrastructure.mongo.ProjecoesLeituraRepository.Saldo;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Saldo por dia, com os dias sem movimento repetindo o último fechamento. */
@Service
public class ConsultarSaldoDiario {

    static final int PERIODO_MAXIMO = 90;

    private final ProjecoesLeituraRepository projecoes;
    private final RelatorioCache cache;
    private final TransactionTemplate foto;

    public ConsultarSaldoDiario(
            ProjecoesLeituraRepository projecoes, RelatorioCache cache, MongoTransactionManager transacoes) {
        this.projecoes = projecoes;
        this.cache = cache;
        this.foto = new TransactionTemplate(transacoes);
    }

    public RelatorioSaldo executar(UUID empresaId, LocalDate inicio, LocalDate fim) {
        if (fim.isBefore(inicio)) {
            throw new ConsultaInvalidaException("A data final deve ser igual ou posterior à inicial.");
        }
        if (ChronoUnit.DAYS.between(inicio, fim) >= PERIODO_MAXIMO) {
            throw new ConsultaInvalidaException("O período máximo é de 90 dias.");
        }
        // Leitura em snapshot: nenhum evento aparece aplicado em um dia e ausente em outro.
        return cache.obter("saldo:%s:%s:%s".formatted(empresaId, inicio, fim),
                () -> foto.execute(status -> consultar(empresaId, inicio, fim)));
    }

    private RelatorioSaldo consultar(UUID empresaId, LocalDate inicio, LocalDate fim) {
        Controle controle = projecoes.controle(empresaId);
        Map<LocalDate, Saldo> saldos = projecoes.saldos(empresaId, inicio, fim);
        List<LancamentoTardio> tardios = projecoes.tardios(empresaId, inicio, fim);
        BigDecimal[] corrente = {projecoes.fechamentoAnterior(empresaId, inicio)};

        List<Dia> dias = inicio.datesUntil(fim.plusDays(1)).map(data -> {
            Saldo s = saldos.getOrDefault(data,
                    new Saldo(corrente[0], BigDecimal.ZERO, BigDecimal.ZERO, corrente[0], 0));
            corrente[0] = s.fechamento();
            return new Dia(data, s.abertura(), s.entradas(), s.saidas(), s.fechamento(), s.quantidade(),
                    tardios.stream().filter(t -> t.alterou(data)).toList());
        }).toList();
        return new RelatorioSaldo(controle.atualizadoAte(), controle.fuso(), dias);
    }
}
