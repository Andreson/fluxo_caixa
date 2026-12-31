package br.com.fluxocaixa.reports.application.usecases;

import br.com.fluxocaixa.reports.application.dto.RelatorioSaldo;
import br.com.fluxocaixa.reports.application.dto.RelatorioSaldo.Item;
import br.com.fluxocaixa.reports.application.dto.RelatorioSaldo.LancamentoTardio;
import br.com.fluxocaixa.reports.domain.model.AgrupadorPeriodo;
import br.com.fluxocaixa.reports.domain.model.Filtro;
import br.com.fluxocaixa.reports.domain.model.Periodo;
import br.com.fluxocaixa.reports.infrastructure.cache.RelatorioCache;
import br.com.fluxocaixa.reports.infrastructure.mongo.entities.Controle;
import br.com.fluxocaixa.reports.infrastructure.mongo.entities.Saldo;
import br.com.fluxocaixa.reports.infrastructure.mongo.repositories.ProjecoesLeituraRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Saldo por dia, com os dias sem movimento repetindo o último fechamento. */
@Service
public class ConsultarSaldoDiario {

    private final ProjecoesLeituraRepository projecoes;
    private final RelatorioCache cache;
    private final TransactionTemplate foto;

    public ConsultarSaldoDiario(
            ProjecoesLeituraRepository projecoes, RelatorioCache cache, MongoTransactionManager transacoes) {
        this.projecoes = projecoes;
        this.cache = cache;
        this.foto = new TransactionTemplate(transacoes);
    }

    public RelatorioSaldo executar(UUID empresaId, Periodo periodo) {
        // Leitura em snapshot: nenhum evento aparece aplicado em um dia e ausente em outro.
        return cache.obter("saldo:%s:%s:%s".formatted(empresaId, periodo.inicio(), periodo.fim()),
                RelatorioSaldo.class, () -> foto.execute(status -> consultar(empresaId, periodo)));
    }

    private RelatorioSaldo consultar(UUID empresaId, Periodo periodo) {
        Controle controle = projecoes.controle(empresaId);
        Map<LocalDate, Saldo> saldos = projecoes.saldos(empresaId, periodo);
        List<LancamentoTardio> tardios = projecoes.tardios(empresaId, periodo, Filtro.NENHUM);
        BigDecimal corrente = projecoes.fechamentoAnterior(empresaId, periodo.inicio());

        List<Item> dias = new ArrayList<>();
        for (Periodo grupo : AgrupadorPeriodo.DAY.dividir(periodo)) {
            LocalDate dia = grupo.inicio();
            Saldo s = saldos.getOrDefault(dia, new Saldo(corrente, BigDecimal.ZERO, BigDecimal.ZERO, corrente, 0));
            corrente = s.fechamento();
            dias.add(new Item(dia, dia, s.abertura(), s.entradas(), s.saidas(), s.fechamento(), s.quantidade(),
                    tardios.stream().filter(t -> t.alterouSaldo(dia)).toList()));
        }
        return new RelatorioSaldo(controle.atualizadoAte(), controle.fuso(), false, dias);
    }
}
