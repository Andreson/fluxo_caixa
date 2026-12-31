package br.com.fluxocaixa.reports.application.usecases;

import br.com.fluxocaixa.reports.application.dto.RelatorioCategorias;
import br.com.fluxocaixa.reports.application.dto.RelatorioCategorias.Categoria;
import br.com.fluxocaixa.reports.application.dto.RelatorioSaldo;
import br.com.fluxocaixa.reports.application.dto.RelatorioSaldo.Item;
import br.com.fluxocaixa.reports.application.dto.RelatorioSaldo.LancamentoTardio;
import br.com.fluxocaixa.reports.domain.model.AgrupadorPeriodo;
import br.com.fluxocaixa.reports.domain.model.Filtro;
import br.com.fluxocaixa.reports.domain.model.Periodo;
import br.com.fluxocaixa.reports.infrastructure.cache.RelatorioCache;
import br.com.fluxocaixa.reports.infrastructure.mongo.entities.Controle;
import br.com.fluxocaixa.reports.infrastructure.mongo.entities.Total;
import br.com.fluxocaixa.reports.infrastructure.mongo.repositories.ProjecoesLeituraRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Totais de um recorte. Não há saldo: ele só existe para o conjunto completo de lançamentos (FR-019). */
@Service
public class ConsultarTotaisFiltrados {

    private final ProjecoesLeituraRepository projecoes;
    private final RelatorioCache cache;
    private final TransactionTemplate foto;

    public ConsultarTotaisFiltrados(
            ProjecoesLeituraRepository projecoes, RelatorioCache cache, MongoTransactionManager transacoes) {
        this.projecoes = projecoes;
        this.cache = cache;
        this.foto = new TransactionTemplate(transacoes);
    }

    public RelatorioSaldo porDia(UUID empresaId, Periodo periodo, Filtro filtro) {
        return cache.obter(chave("totais", empresaId, periodo, filtro), RelatorioSaldo.class,
                () -> foto.execute(status -> consultarPorDia(empresaId, periodo, filtro)));
    }

    public RelatorioCategorias porCategoria(UUID empresaId, Periodo periodo, Filtro filtro) {
        return cache.obter(chave("categorias", empresaId, periodo, filtro), RelatorioCategorias.class,
                () -> foto.execute(status -> consultarPorCategoria(empresaId, periodo, filtro)));
    }

    private RelatorioSaldo consultarPorDia(UUID empresaId, Periodo periodo, Filtro filtro) {
        Controle controle = projecoes.controle(empresaId);
        Map<String, List<Total>> porDia = projecoes.totaisPorDia(empresaId, periodo, filtro).stream()
                .collect(Collectors.groupingBy(Total::chave));
        List<LancamentoTardio> tardios = projecoes.tardios(empresaId, periodo, filtro);
        List<Item> itens = AgrupadorPeriodo.DAY.dividir(periodo).stream().map(grupo -> {
            LocalDate dia = grupo.inicio();
            List<Total> totais = porDia.getOrDefault(dia.toString(), List.of());
            // Sem saldo acumulado, um retroativo só altera os totais do próprio dia.
            return new Item(dia, dia, null, somar(totais, true), somar(totais, false), null, contar(totais),
                    tardios.stream().filter(t -> t.data().equals(dia)).toList());
        }).toList();
        return new RelatorioSaldo(controle.atualizadoAte(), controle.fuso(), true, itens);
    }

    private RelatorioCategorias consultarPorCategoria(UUID empresaId, Periodo periodo, Filtro filtro) {
        Controle controle = projecoes.controle(empresaId);
        List<Categoria> categorias = projecoes.totaisPorCategoria(empresaId, periodo, filtro).stream()
                .collect(Collectors.groupingBy(Total::chave)).entrySet().stream()
                .map(e -> new Categoria(UUID.fromString(e.getKey()), e.getValue().getFirst().nomeCategoria(),
                        somar(e.getValue(), true), somar(e.getValue(), false), contar(e.getValue())))
                .sorted(Comparator.comparing(Categoria::nome, String.CASE_INSENSITIVE_ORDER)
                        .thenComparing(Categoria::id))
                .toList();
        return new RelatorioCategorias(controle.atualizadoAte(), controle.fuso(), categorias);
    }

    private static BigDecimal somar(List<Total> totais, boolean entrada) {
        return totais.stream().filter(t -> t.entrada() == entrada).map(Total::valor)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static long contar(List<Total> totais) {
        return totais.stream().mapToLong(Total::quantidade).sum();
    }

    private static String chave(String consulta, UUID empresaId, Periodo p, Filtro f) {
        return String.join(":", consulta, empresaId.toString(), p.inicio().toString(), p.fim().toString(),
                String.valueOf(f.tipo()), String.valueOf(f.categoriaId()), String.valueOf(f.meioPagamento()));
    }
}
