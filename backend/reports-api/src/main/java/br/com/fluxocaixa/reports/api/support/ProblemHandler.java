package br.com.fluxocaixa.reports.api.support;

import br.com.fluxocaixa.reports.application.dto.UsuarioAutenticado;
import br.com.fluxocaixa.reports.application.exceptions.ExportacaoIndisponivelException;
import br.com.fluxocaixa.reports.application.exceptions.NaoEncontradoException;
import br.com.fluxocaixa.reports.domain.exceptions.ConsultaInvalidaException;
import br.com.fluxocaixa.reports.infrastructure.audit.AuditoriaLeituraWriter;
import br.com.fluxocaixa.reports.infrastructure.security.TokenClaims;
import br.com.fluxocaixa.reports.infrastructure.web.model.Rastreamento;
import com.mongodb.MongoException;
import java.net.URI;
import java.util.Comparator;
import java.util.Locale;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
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
import org.springframework.transaction.TransactionException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import software.amazon.awssdk.core.exception.SdkException;

/** Converte todo erro em RFC 7807, sem repetir os dados enviados. */
@RestControllerAdvice
class ProblemHandler extends ResponseEntityExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(ProblemHandler.class);

    private final AuditoriaLeituraWriter auditoria;

    ProblemHandler(AuditoriaLeituraWriter auditoria) {
        this.auditoria = auditoria;
    }

    @ExceptionHandler
    ResponseEntity<Object> consultaInvalida(ConsultaInvalidaException e) {
        return problema(HttpStatus.BAD_REQUEST, "consulta-invalida", "Consulta inválida", e.getMessage());
    }

    @ExceptionHandler
    ResponseEntity<Object> naoEncontrado(NaoEncontradoException e) {
        return problema(HttpStatus.NOT_FOUND, "nao-encontrado", "Não encontrado", e.getMessage());
    }

    @ExceptionHandler
    ResponseEntity<Object> exportacaoIndisponivel(ExportacaoIndisponivelException e) {
        return e.expirada()
                ? problema(HttpStatus.GONE, "exportacao-expirada", "Exportação expirada", e.getMessage())
                : problema(HttpStatus.CONFLICT, "exportacao-nao-concluida", "Exportação não concluída", e.getMessage());
    }

    /** Nunca responde saldo zero no lugar de um erro. */
    @ExceptionHandler({DataAccessException.class, MongoException.class, TransactionException.class, SdkException.class})
    ResponseEntity<Object> indisponivel(Exception e) {
        LOG.warn("Relatório indisponível: {}", e.getClass().getSimpleName());
        return problema(HttpStatus.SERVICE_UNAVAILABLE, "relatorio-indisponivel", "Relatório indisponível",
                "Não foi possível consultar os relatórios agora. O registro de lançamentos não é afetado.");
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
                "Não foi possível concluir a operação. Tente novamente.");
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
