package br.com.fluxocaixa.core.api.support;

import br.com.fluxocaixa.core.application.dto.UsuarioAutenticado;
import br.com.fluxocaixa.core.application.exceptions.CategoriaDuplicadaException;
import br.com.fluxocaixa.core.application.exceptions.ChaveReutilizadaException;
import br.com.fluxocaixa.core.application.exceptions.GestaoRecusadaException;
import br.com.fluxocaixa.core.application.exceptions.NaoEncontradoException;
import br.com.fluxocaixa.core.application.exceptions.ProvedorIndisponivelException;
import br.com.fluxocaixa.core.application.exceptions.UsuarioDuplicadoException;
import br.com.fluxocaixa.core.domain.exceptions.EstornoRecusadoException;
import br.com.fluxocaixa.core.domain.exceptions.RegraNegocioException;
import br.com.fluxocaixa.core.infrastructure.audit.AuditoriaWriter;
import br.com.fluxocaixa.core.infrastructure.security.TokenClaims;
import br.com.fluxocaixa.core.infrastructure.web.model.Rastreamento;
import java.net.URI;
import java.util.Comparator;
import java.util.Locale;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Converte todo erro em RFC 7807, sem repetir os dados enviados. */
@RestControllerAdvice
class ProblemHandler extends ResponseEntityExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(ProblemHandler.class);

    private final AuditoriaWriter auditoria;

    ProblemHandler(AuditoriaWriter auditoria) {
        this.auditoria = auditoria;
    }

    @ExceptionHandler
    ResponseEntity<Object> regraNegocio(RegraNegocioException e) {
        return problema(HttpStatus.UNPROCESSABLE_ENTITY, e.codigo(), "Regra de negócio violada", e.getMessage());
    }

    @ExceptionHandler
    ResponseEntity<Object> chaveReutilizada(ChaveReutilizadaException e) {
        return problema(HttpStatus.CONFLICT, "chave-reutilizada", "Conflito de idempotência", e.getMessage());
    }

    @ExceptionHandler
    ResponseEntity<Object> estornoRecusado(EstornoRecusadoException e) {
        return problema(HttpStatus.CONFLICT, "estorno-recusado", "Estorno recusado", e.getMessage());
    }

    @ExceptionHandler
    ResponseEntity<Object> categoriaDuplicada(CategoriaDuplicadaException e) {
        return problema(HttpStatus.CONFLICT, "categoria-duplicada", "Categoria duplicada", e.getMessage());
    }

    @ExceptionHandler
    ResponseEntity<Object> usuarioDuplicado(UsuarioDuplicadoException e) {
        ResponseEntity<Object> r = problema(
                HttpStatus.CONFLICT, "usuario-duplicado", "Usuário já cadastrado", e.getMessage());
        ((ProblemDetail) r.getBody()).setProperty("field", e.campo());
        return r;
    }

    @ExceptionHandler
    ResponseEntity<Object> gestaoRecusada(GestaoRecusadaException e) {
        return problema(HttpStatus.CONFLICT, e.codigo(), "Operação recusada", e.getMessage());
    }

    @ExceptionHandler
    ResponseEntity<Object> gestaoIndisponivel(ProvedorIndisponivelException e) {
        return problema(HttpStatus.SERVICE_UNAVAILABLE, "gestao-indisponivel", "Gestão de usuários indisponível",
                "Não foi possível concluir agora. Confira a lista de usuários antes de tentar de novo.");
    }

    @ExceptionHandler
    ResponseEntity<Object> naoEncontrado(NaoEncontradoException e) {
        return problema(HttpStatus.NOT_FOUND, "nao-encontrado", "Não encontrado", e.getMessage());
    }

    @ExceptionHandler
    ResponseEntity<Object> naoAutenticado(AuthenticationException e) {
        ResponseEntity<Object> r = problema(HttpStatus.UNAUTHORIZED, "nao-autenticado", "Não autenticado",
                "Token ausente, inválido ou expirado.");
        return ResponseEntity.status(r.getStatusCode()).headers(r.getHeaders())
                .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer").body(r.getBody());
    }

    @ExceptionHandler
    ResponseEntity<Object> acessoNegado(AccessDeniedException e) {
        Authentication autenticacao = SecurityContextHolder.getContext().getAuthentication();
        if (autenticacao instanceof JwtAuthenticationToken token) {
            UsuarioAutenticado usuario = TokenClaims.usuario(token.getToken());
            auditoria.acessoNegado(usuario.empresaId(), usuario.nome());
        }
        return problema(HttpStatus.FORBIDDEN, "acesso-negado", "Acesso negado",
                "O usuário não tem permissão para esta operação.");
    }

    @ExceptionHandler
    ResponseEntity<Object> inesperado(Exception e) {
        // Só o tipo e a origem: a mensagem de drivers e parsers pode conter dados do lançamento.
        LOG.error("Erro inesperado: {} em {}", e.getClass().getName(),
                e.getStackTrace().length > 0 ? e.getStackTrace()[0] : "origem desconhecida");
        return problema(HttpStatus.INTERNAL_SERVER_ERROR, "erro-interno", "Erro interno",
                "Não foi possível concluir a operação. Tente novamente com a mesma Idempotency-Key.");
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        String campos = e.getBindingResult().getFieldErrors().stream()
                .sorted(Comparator.comparing(FieldError::getField))
                .map(erro -> nomeJson(erro.getField()) + ": " + erro.getDefaultMessage())
                .collect(Collectors.joining("; "));
        return requisicaoInvalida(campos);
    }

    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        String parametros = e.getParameterValidationResults().stream()
                .flatMap(r -> r.getResolvableErrors().stream()
                        .map(erro -> (erro instanceof FieldError campo
                                ? nomeJson(campo.getField()) : r.getMethodParameter().getParameterName())
                                + ": " + erro.getDefaultMessage()))
                .sorted()
                .collect(Collectors.joining("; "));
        return requisicaoInvalida(parametros);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException e, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return requisicaoInvalida("O corpo não é um JSON válido ou tem campo com formato incorreto.");
    }

    /** Demais erros do Spring MVC, como rota inexistente ou header ausente. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception e, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ProblemDetail original = body instanceof ProblemDetail p ? p : ProblemDetail.forStatus(status);
        ResponseEntity<Object> r = problema(status, "http-" + status.value(), original.getTitle(), original.getDetail());
        return ResponseEntity.status(status).headers(headers).headers(r.getHeaders()).body(r.getBody());
    }

    private static ResponseEntity<Object> requisicaoInvalida(String detalhe) {
        return problema(HttpStatus.BAD_REQUEST, "requisicao-invalida", "Requisição inválida", detalhe);
    }

    private static ResponseEntity<Object> problema(HttpStatusCode status, String codigo, String titulo, String detalhe) {
        ProblemDetail p = ProblemDetail.forStatusAndDetail(status, detalhe);
        p.setType(URI.create("urn:fluxo-caixa:problema:" + codigo));
        p.setTitle(titulo);
        p.setProperty("correlation_id", Rastreamento.atual().correlationId());
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(p);
    }

    private static String nomeJson(String campo) {
        return campo.replaceAll("([A-Z])", "_$1").toLowerCase(Locale.ROOT);
    }
}
