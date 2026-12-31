package br.com.fluxocaixa.reports.infrastructure.storage;

import br.com.fluxocaixa.reports.infrastructure.storage.model.ArmazenamentoProperties;
import jakarta.annotation.PreDestroy;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.BucketAlreadyOwnedByYouException;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/** Arquivos exportados, em S3 ou MinIO. O bucket é privado: o CSV sai pela API e o PDF, por link temporário (D8). */
@Component
public class ArquivoStorage {

    private final S3Client s3;
    private final S3Presigner assinador;
    private final ArmazenamentoProperties config;
    private volatile boolean bucketPronto;

    ArquivoStorage(ArmazenamentoProperties config) {
        this.config = config;
        this.bucketPronto = !config.criarBucket();
        S3ClientBuilder builder = S3Client.builder()
                .region(Region.of(config.regiao()))
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .httpClientBuilder(UrlConnectionHttpClient.builder()
                        .connectionTimeout(Duration.ofSeconds(2)).socketTimeout(config.tempoLimite()));
        S3Presigner.Builder assinatura = S3Presigner.builder().region(Region.of(config.regiao()));
        if (informado(config.endpoint())) {
            builder.endpointOverride(config.endpoint()).forcePathStyle(true);
        }
        if (informado(config.endpointPublico())) {
            assinatura.endpointOverride(config.endpointPublico())
                    .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build());
        }
        if (StringUtils.hasText(config.usuario())) {
            StaticCredentialsProvider credencial = StaticCredentialsProvider.create(
                    AwsBasicCredentials.create(config.usuario(), config.senha()));
            builder.credentialsProvider(credencial);
            assinatura.credentialsProvider(credencial);
        }
        this.s3 = builder.build();
        this.assinador = assinatura.build();
    }

    public void gravar(String chave, String tipoDeConteudo, Path arquivo) {
        garantirBucket();
        s3.putObject(r -> r.bucket(config.bucket()).key(chave).contentType(tipoDeConteudo), arquivo);
    }

    public InputStream abrir(String chave) {
        return s3.getObject(r -> r.bucket(config.bucket()).key(chave));
    }

    /** Só leitura e só deste arquivo. Não acessa a rede. */
    public URI assinarLeitura(String chave, String nome, Duration validade) {
        return URI.create(assinador.presignGetObject(p -> p.signatureDuration(validade).getObjectRequest(r -> r
                        .bucket(config.bucket()).key(chave).responseCacheControl("no-store")
                        .responseContentDisposition("attachment; filename=\"" + nome + "\"")))
                .url().toString());
    }

    /** Apagar um arquivo que não existe não é erro. */
    public void apagar(String chave) {
        s3.deleteObject(r -> r.bucket(config.bucket()).key(chave));
    }

    @PreDestroy
    void fechar() {
        s3.close();
        assinador.close();
    }

    private static boolean informado(URI endereco) {
        return endereco != null && StringUtils.hasText(endereco.toString());
    }

    private void garantirBucket() {
        if (!bucketPronto) {
            try {
                s3.createBucket(r -> r.bucket(config.bucket()));
            } catch (BucketAlreadyOwnedByYouException e) {
                // Criado antes; é o que se quer.
            }
            bucketPronto = true;
        }
    }
}
