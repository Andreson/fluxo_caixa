package br.com.fluxocaixa.reports.infrastructure.security.model;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** @param sslBundle CA usada para falar com o provedor de identidade; vazio usa a da JVM */
@ConfigurationProperties("app.seguranca")
public record SegurancaProperties(String emissor, String jwksUri, String audiencia, String sslBundle) {}
