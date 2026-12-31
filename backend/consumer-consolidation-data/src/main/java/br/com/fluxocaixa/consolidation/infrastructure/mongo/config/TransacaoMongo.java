package br.com.fluxocaixa.consolidation.infrastructure.mongo.config;

import com.mongodb.MongoException;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Repete a transação quando outra, da mesma empresa, vence a disputa. O Spring não faz isso sozinho. */
@Component
public class TransacaoMongo {

    private static final int TENTATIVAS = 30;
    /** WriteConflict, NoSuchTransaction e chave duplicada na criação simultânea do controle. */
    private static final Set<Integer> CONFLITOS = Set.of(112, 251, 11000);

    private final TransactionTemplate transacao;

    TransacaoMongo(MongoTransactionManager gerenciador) {
        this.transacao = new TransactionTemplate(gerenciador);
    }

    public void executar(Runnable trabalho) {
        for (int tentativa = 1; ; tentativa++) {
            try {
                transacao.executeWithoutResult(status -> trabalho.run());
                return;
            } catch (RuntimeException e) {
                if (tentativa == TENTATIVAS || !conflito(e)) {
                    throw e;
                }
                esperar(tentativa);
            }
        }
    }

    private static boolean conflito(Throwable e) {
        for (Throwable causa = e; causa != null; causa = causa.getCause()) {
            if (causa instanceof MongoException m && CONFLITOS.contains(m.getCode())) {
                return true;
            }
        }
        return false;
    }

    private static void esperar(int tentativa) {
        try {
            Thread.sleep(ThreadLocalRandom.current().nextLong(2, 5 + 5L * Math.min(tentativa, 20)));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrompido durante a consolidação", e);
        }
    }
}
