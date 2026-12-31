package br.com.fluxocaixa.core.application.exceptions;

import org.springframework.security.access.AccessDeniedException;

/** Token válido, mas de empresa inexistente ou inativa. */
public class EmpresaIndisponivelException extends AccessDeniedException {

    public EmpresaIndisponivelException() {
        super("Empresa inexistente ou inativa");
    }
}
