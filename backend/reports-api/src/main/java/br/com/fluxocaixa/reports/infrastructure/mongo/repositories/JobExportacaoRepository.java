package br.com.fluxocaixa.reports.infrastructure.mongo.repositories;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

import br.com.fluxocaixa.reports.application.dto.JobExportacao;
import br.com.fluxocaixa.reports.application.dto.JobExportacao.Status;
import br.com.fluxocaixa.reports.domain.model.Filtro;
import br.com.fluxocaixa.reports.domain.model.FormatoExportacao;
import br.com.fluxocaixa.reports.domain.model.Periodo;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.bson.Document;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

@Repository
public class JobExportacaoRepository {

    public static final String COLECAO = "jobs_exportacao";

    private final MongoTemplate mongo;

    JobExportacaoRepository(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    public void criar(JobExportacao job, Instant agora) {
        Filtro f = job.filtro();
        mongo.insert(new Document("_id", job.id().toString())
                .append("empresaId", job.empresaId().toString())
                .append("solicitadoPor", job.solicitadoPor())
                .append("status", job.status().name())
                .append("filtros", new Document("inicio", job.periodo().inicio().toString())
                        .append("fim", job.periodo().fim().toString())
                        .append("tipo", f.tipo())
                        .append("categoriaId", f.categoriaId() == null ? null : f.categoriaId().toString())
                        .append("meioPagamento", f.meioPagamento()))
                .append("formato", job.formato().name())
                .append("chaveArquivo", job.chaveArquivo())
                .append("tentativas", 0)
                .append("criadoEm", Date.from(agora)), COLECAO);
    }

    public Optional<JobExportacao> buscar(UUID empresaId, UUID id) {
        return Optional.ofNullable(mongo.findOne(
                query(where("_id").is(id.toString()).and("empresaId").is(empresaId.toString())),
                Document.class, COLECAO)).map(JobExportacaoRepository::ler);
    }

    /** Reserva atômica do mais antigo entre os pendentes e os abandonados por uma instância que caiu. */
    public Optional<JobExportacao> reservar(Instant agora, Instant posseAte) {
        Query disponiveis = query(new Criteria().orOperator(
                where("status").is(Status.PENDENTE.name()),
                where("status").is(Status.PROCESSANDO.name()).and("posseAte").lt(Date.from(agora))))
                .with(Sort.by("criadoEm"));
        return Optional.ofNullable(mongo.findAndModify(disponiveis,
                Update.update("status", Status.PROCESSANDO.name()).set("posseAte", Date.from(posseAte))
                        .inc("tentativas", 1),
                FindAndModifyOptions.options().returnNew(true), Document.class, COLECAO))
                .map(JobExportacaoRepository::ler);
    }

    /** @return falso se o prazo de posse venceu e outra instância assumiu o job */
    public boolean concluir(JobExportacao job, Instant atualizadoAte, Instant concluidoEm, Instant expiraEm) {
        return mongo.updateFirst(comPosse(job), Update.update("status", Status.CONCLUIDA.name())
                .set("atualizadoAte", atualizadoAte == null ? null : Date.from(atualizadoAte))
                .set("concluidoEm", Date.from(concluidoEm))
                .set("expiraEm", Date.from(expiraEm)), COLECAO).getModifiedCount() == 1;
    }

    public void falhar(JobExportacao job) {
        mongo.updateFirst(comPosse(job), Update.update("status", Status.FALHOU.name()), COLECAO);
    }

    public List<JobExportacao> vencidas(Instant agora) {
        return mongo.find(query(where("status").is(Status.CONCLUIDA.name()).and("expiraEm").lte(Date.from(agora)))
                .limit(100), Document.class, COLECAO).stream().map(JobExportacaoRepository::ler).toList();
    }

    public void expirar(JobExportacao job) {
        mongo.updateFirst(query(where("_id").is(job.id().toString()).and("status").is(Status.CONCLUIDA.name())),
                Update.update("status", Status.EXPIRADA.name()), COLECAO);
    }

    private static Query comPosse(JobExportacao job) {
        return query(where("_id").is(job.id().toString()).and("status").is(Status.PROCESSANDO.name())
                .and("posseAte").is(Date.from(job.posseAte())));
    }

    private static JobExportacao ler(Document d) {
        Document f = d.get("filtros", Document.class);
        String categoria = f.getString("categoriaId");
        return new JobExportacao(UUID.fromString(d.getString("_id")), UUID.fromString(d.getString("empresaId")),
                d.getString("solicitadoPor"), Status.valueOf(d.getString("status")),
                new Periodo(LocalDate.parse(f.getString("inicio")), LocalDate.parse(f.getString("fim"))),
                new Filtro(f.getString("tipo"), categoria == null ? null : UUID.fromString(categoria),
                        f.getString("meioPagamento")),
                // Jobs anteriores ao PDF não têm o campo.
                FormatoExportacao.valueOf(d.get("formato", FormatoExportacao.CSV.name())),
                instante(d, "posseAte"), d.getInteger("tentativas"), instante(d, "expiraEm"));
    }

    private static Instant instante(Document d, String campo) {
        return d.getDate(campo) == null ? null : d.getDate(campo).toInstant();
    }
}
