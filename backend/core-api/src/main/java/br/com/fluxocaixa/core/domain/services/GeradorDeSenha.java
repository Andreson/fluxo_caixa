package br.com.fluxocaixa.core.domain.services;

import java.security.SecureRandom;

/** Senha provisória aleatória, sem caracteres fáceis de confundir, como O e 0 ou l e 1. */
public final class GeradorDeSenha {

    private static final String SIMBOLOS = "ABCDEFGHJKMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789";
    private static final int TAMANHO = 16;
    private static final SecureRandom SORTEIO = new SecureRandom();

    private GeradorDeSenha() {}

    public static String gerar() {
        return SORTEIO.ints(TAMANHO, 0, SIMBOLOS.length())
                .collect(StringBuilder::new, (texto, i) -> texto.append(SIMBOLOS.charAt(i)), StringBuilder::append)
                .toString();
    }
}
