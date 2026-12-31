package br.com.fluxocaixa.reports.infrastructure.storage.model;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param endpoint somente para o MinIO; vazio usa o Amazon S3
 * @param endpointPublico endereço visto pelo navegador, usado só para assinar links; vazio usa o Amazon S3
 * @param usuario vazio usa as credenciais do ambiente, como o papel do pod na AWS
 * @param criarBucket somente local; na AWS o bucket é provisionado à parte
 * @param tempoLimite espera máxima sem resposta, por tentativa
 */
@ConfigurationProperties("app.armazenamento")
public record ArmazenamentoProperties(
        URI endpoint, URI endpointPublico, String regiao, String bucket, String usuario, String senha, boolean criarBucket,
        Duration tempoLimite) {

    @Override
    public String toString() {
        return "ArmazenamentoProperties[bucket=" + bucket + "]";
    }
}
