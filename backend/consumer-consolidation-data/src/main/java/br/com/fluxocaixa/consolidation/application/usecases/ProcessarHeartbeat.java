package br.com.fluxocaixa.consolidation.application.usecases;

import br.com.fluxocaixa.consolidation.domain.model.ControleConsolidacao;
import br.com.fluxocaixa.consolidation.infrastructure.mongo.config.TransacaoMongo;
import br.com.fluxocaixa.consolidation.infrastructure.mongo.repositories.ProjecoesRepository;
import br.com.fluxocaixa.events.ConsolidationHeartbeat;
import org.springframework.stereotype.Service;

/** Avança o "atualizado até" quando nada está pendente. Nunca altera saldo. */
@Service
public class ProcessarHeartbeat {

    private final TransacaoMongo transacao;
    private final ProjecoesRepository projecoes;

    public ProcessarHeartbeat(TransacaoMongo transacao, ProjecoesRepository projecoes) {
        this.transacao = transacao;
        this.projecoes = projecoes;
    }

    public void executar(ConsolidationHeartbeat h) {
        transacao.executar(() -> {
            ControleConsolidacao controle = projecoes.bloquearControle(h.empresaId());
            projecoes.gravarControle(h.empresaId(), controle.receber(
                    new ControleConsolidacao.Heartbeat(h.ultimaSequencia(), h.capturadoEm())), null);
            if (h.razaoSocial() != null) {
                projecoes.gravarRazaoSocial(h.empresaId(), h.razaoSocial());
            }
        });
    }
}
