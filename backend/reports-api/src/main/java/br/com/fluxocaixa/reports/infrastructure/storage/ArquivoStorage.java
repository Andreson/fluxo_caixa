package br.com.fluxocaixa.reports.infrastructure.storage;

import br.com.fluxocaixa.reports.infrastructure.storage.model.ArmazenamentoProperties;
import jakarta.annotation.PreDestroy;
import java.io.InputStream;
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
import software.amazon.awssdk.services.s3.model.BucketAlreadyOwnedByYouException;

/** Arquivos exportados, em S3 ou MinIO. O bucket é privado: o download passa sempre pela API (D8). */
@Component
public class ArquivoStorage {

    private final S3Client s3;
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
        if (config.endpoint() != null && StringUtils.hasText(config.endpoint().toString())) {
            builder.endpointOverride(config.endpoint()).forcePathStyle(true);
        }
        if (StringUtils.hasText(config.usuario())) {
            builder.credentialsProvider(StaticCredentialsProvider.create(
                    AwsBasicCredentials.create(config.usuario(), config.senha())));
        }
        this.s3 = builder.build();
    }

    public void gravar(String chave, Path arquivo) {
        garantirBucket();
        s3.putObject(r -> r.bucket(config.bucket()).key(chave).contentType("text/csv; charset=utf-8"), arquivo);
    }

    public InputStream abrir(String chave) {
        return s3.getObject(r -> r.bucket(config.bucket()).key(chave));
    }

    /** Apagar um arquivo que não existe não é erro. */
    public void apagar(String chave) {
        s3.deleteObject(r -> r.bucket(config.bucket()).key(chave));
    }

    @PreDestroy
    void fechar() {
        s3.close();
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
