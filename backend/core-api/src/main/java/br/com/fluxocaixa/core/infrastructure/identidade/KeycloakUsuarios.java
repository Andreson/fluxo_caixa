package br.com.fluxocaixa.core.infrastructure.identidade;

import br.com.fluxocaixa.core.application.dto.ComandoCadastro;
import br.com.fluxocaixa.core.application.dto.Usuario;
import br.com.fluxocaixa.core.application.exceptions.ProvedorIndisponivelException;
import br.com.fluxocaixa.core.application.exceptions.UsuarioDuplicadoException;
import br.com.fluxocaixa.core.application.usecases.ProvedorUsuarios;
import br.com.fluxocaixa.core.domain.model.PerfilAcesso;
import br.com.fluxocaixa.core.infrastructure.identidade.model.CredencialKeycloak;
import br.com.fluxocaixa.core.infrastructure.identidade.model.GrupoKeycloak;
import br.com.fluxocaixa.core.infrastructure.identidade.model.IdentidadeProperties;
import br.com.fluxocaixa.core.infrastructure.identidade.model.TokenKeycloak;
import br.com.fluxocaixa.core.infrastructure.identidade.model.UsuarioKeycloak;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/** API administrativa do Keycloak, com um cliente que só gerencia usuários do próprio realm. */
@Component
class KeycloakUsuarios implements ProvedorUsuarios {

    private static final Logger LOG = LoggerFactory.getLogger(KeycloakUsuarios.class);
    private static final Duration LIMITE = Duration.ofSeconds(2);
    private static final Duration FOLGA_TOKEN = Duration.ofSeconds(30);
    private static final String EMPRESA = "empresa_id";
    private static final int LOTE_GERENTES = 100;
    private static final ParameterizedTypeReference<List<UsuarioKeycloak>> USUARIOS = new ParameterizedTypeReference<>() {};
    private static final ParameterizedTypeReference<List<GrupoKeycloak>> GRUPOS = new ParameterizedTypeReference<>() {};

    private final RestClient http;
    private final IdentidadeProperties props;
    /** Sem trava: com o provedor lento, uma operação não pode esperar o tempo da outra. Buscar dois não faz mal. */
    private volatile Token token = Token.VENCIDO;

    private record Token(String valor, Instant valeAte) {
        static final Token VENCIDO = new Token("", Instant.EPOCH);
    }

    KeycloakUsuarios(IdentidadeProperties props, SslBundles bundles) {
        this.props = props;
        HttpClient.Builder cliente = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1).connectTimeout(LIMITE);
        if (StringUtils.hasText(props.sslBundle())) {
            cliente.sslContext(bundles.getBundle(props.sslBundle()).createSslContext());
        }
        JdkClientHttpRequestFactory fabrica = new JdkClientHttpRequestFactory(cliente.build());
        fabrica.setReadTimeout(LIMITE);
        this.http = RestClient.builder().requestFactory(fabrica).build();
    }

    @Override
    public Optional<Usuario> buscar(UUID id) {
        try {
            UsuarioKeycloak usuario = chamar("buscar", auth -> http.get().uri(admin("/users/{id}"), id)
                    .headers(h -> h.setBearerAuth(auth)).retrieve().body(UsuarioKeycloak.class));
            List<GrupoKeycloak> grupos = chamar("grupos", auth -> http.get().uri(admin("/users/{id}/groups"), id)
                    .headers(h -> h.setBearerAuth(auth)).retrieve().body(GRUPOS));
            boolean gerente = grupos.stream().anyMatch(g -> PerfilAcesso.GERENTE.name().equals(g.name()));
            // Conta sem empresa, como a de serviço, não é um usuário do sistema.
            return Optional.of(usuario).filter(u -> empresa(u) != null).map(u -> converter(u, gerente));
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        }
    }

    @Override
    public List<Usuario> listar(UUID empresaId, Boolean ativos, int primeiro, int maximo) {
        String filtro = ativos == null ? "" : "&enabled=" + ativos;
        List<UsuarioKeycloak> encontrados = chamar("listar", auth -> http.get()
                .uri(admin("/users?q={q}&first={p}&max={m}&briefRepresentation=false" + filtro),
                        EMPRESA + ":" + empresaId, primeiro, maximo)
                .headers(h -> h.setBearerAuth(auth)).retrieve().body(USUARIOS));
        Set<UUID> gerentes = gerentes().stream().map(UsuarioKeycloak::id).collect(Collectors.toSet());
        return encontrados.stream()
                .filter(u -> empresaId.toString().equalsIgnoreCase(empresa(u)))
                .map(u -> converter(u, gerentes.contains(u.id())))
                .toList();
    }

    @Override
    public UUID criar(UUID empresaId, ComandoCadastro comando, String senhaProvisoria) {
        UsuarioKeycloak novo = new UsuarioKeycloak(null, comando.nomeDeUsuario(), comando.nome(), null,
                comando.email(), true, Map.of(EMPRESA, List.of(empresaId.toString())), null,
                List.of(comando.perfil().name()), List.of(CredencialKeycloak.provisoria(senhaProvisoria)));
        try {
            URI criado = chamar("criar", auth -> http.post().uri(admin("/users"))
                    .headers(h -> h.setBearerAuth(auth)).contentType(MediaType.APPLICATION_JSON).body(novo)
                    .retrieve().toBodilessEntity().getHeaders().getLocation());
            String caminho = criado.getPath();
            return UUID.fromString(caminho.substring(caminho.lastIndexOf('/') + 1));
        } catch (HttpClientErrorException.Conflict e) {
            throw e.getResponseBodyAsString().contains("email")
                    ? UsuarioDuplicadoException.email() : UsuarioDuplicadoException.nomeDeUsuario();
        }
    }

    @Override
    public void alterarSituacao(UUID id, boolean ativo) {
        enviar("alterar situação", "/users/{id}", id, UsuarioKeycloak.situacao(ativo));
    }

    @Override
    public void definirSenhaProvisoria(UUID id, String senha) {
        enviar("definir senha", "/users/{id}/reset-password", id, CredencialKeycloak.provisoria(senha));
    }

    @Override
    public void encerrarSessoes(UUID id) {
        concluir("encerrar sessões", auth -> http.post().uri(admin("/users/{id}/logout"), id)
                .headers(h -> h.setBearerAuth(auth)).retrieve().toBodilessEntity());
    }

    @Override
    public boolean existeOutroGerenteAtivo(UUID empresaId, UUID exceto) {
        return gerentes().stream().anyMatch(g -> Boolean.TRUE.equals(g.enabled())
                && !g.id().equals(exceto) && empresaId.toString().equalsIgnoreCase(empresa(g)));
    }

    /** De todas as empresas: o Keycloak não filtra os membros de um grupo por atributo. */
    private List<UsuarioKeycloak> gerentes() {
        GrupoKeycloak grupo = concluir("grupo", auth -> http.get()
                .uri(admin("/group-by-path/{nome}"), PerfilAcesso.GERENTE.name())
                .headers(h -> h.setBearerAuth(auth)).retrieve().body(GrupoKeycloak.class));
        List<UsuarioKeycloak> todos = new ArrayList<>();
        List<UsuarioKeycloak> lote;
        do {
            int primeiro = todos.size();
            lote = concluir("gerentes", auth -> http.get()
                    .uri(admin("/groups/{id}/members?first={p}&max={m}&briefRepresentation=false"),
                            grupo.id(), primeiro, LOTE_GERENTES)
                    .headers(h -> h.setBearerAuth(auth)).retrieve().body(USUARIOS));
            todos.addAll(lote);
        } while (lote.size() == LOTE_GERENTES);
        return todos;
    }

    private void enviar(String operacao, String caminho, UUID id, Object corpo) {
        concluir(operacao, auth -> http.put().uri(admin(caminho), id).headers(h -> h.setBearerAuth(auth))
                .contentType(MediaType.APPLICATION_JSON).body(corpo).retrieve().toBodilessEntity());
    }

    /** Para chamadas em que nenhuma recusa do provedor é esperada. */
    private <T> T concluir(String operacao, Function<String, T> chamada) {
        try {
            return chamar(operacao, chamada);
        } catch (HttpClientErrorException e) {
            throw indisponivel(operacao, e);
        }
    }

    /** Deixa passar só o "não encontrado" e o "conflito", que cada operação trata. */
    private <T> T chamar(String operacao, Function<String, T> chamada) {
        try {
            try {
                return chamada.apply(token());
            } catch (HttpClientErrorException.Unauthorized e) {
                // O provedor pode ter reiniciado ou trocado as chaves; um token novo resolve.
                token = Token.VENCIDO;
                return chamada.apply(token());
            }
        } catch (HttpClientErrorException.NotFound | HttpClientErrorException.Conflict e) {
            throw e;
        } catch (RestClientException e) {
            throw indisponivel(operacao, e);
        }
    }

    /** Só a operação e o tipo do erro: a resposta do provedor pode repetir dados pessoais. */
    private static ProvedorIndisponivelException indisponivel(String operacao, RestClientException e) {
        LOG.warn("Provedor de identidade falhou em \"{}\": {}", operacao,
                e instanceof RestClientResponseException r ? r.getStatusCode() : e.getClass().getSimpleName());
        return new ProvedorIndisponivelException();
    }

    private String token() {
        if (!StringUtils.hasText(props.adminUrl())) {
            throw new ProvedorIndisponivelException();
        }
        Instant agora = Instant.now();
        Token atual = token;
        if (agora.isAfter(atual.valeAte())) {
            MultiValueMap<String, String> pedido = new LinkedMultiValueMap<>();
            pedido.add("grant_type", "client_credentials");
            pedido.add("client_id", props.cliente());
            pedido.add("client_secret", props.segredo());
            TokenKeycloak novo = http.post()
                    .uri(props.adminUrl().replace("/admin/realms/", "/realms/") + "/protocol/openid-connect/token")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED).body(pedido)
                    .retrieve().body(TokenKeycloak.class);
            atual = new Token(Objects.requireNonNull(novo).valor(), agora.plusSeconds(novo.segundos()).minus(FOLGA_TOKEN));
            token = atual;
        }
        return atual.valor();
    }

    private String admin(String caminho) {
        return props.adminUrl() + caminho;
    }

    private static String empresa(UsuarioKeycloak usuario) {
        List<String> valores = usuario.attributes() == null ? null : usuario.attributes().get(EMPRESA);
        return valores == null || valores.isEmpty() ? null : valores.getFirst();
    }

    private static Usuario converter(UsuarioKeycloak u, boolean gerente) {
        String nome = Stream.of(u.firstName(), u.lastName()).filter(StringUtils::hasText).collect(Collectors.joining(" "));
        return new Usuario(u.id(), UUID.fromString(empresa(u)), nome, u.username(), u.email(),
                gerente ? PerfilAcesso.GERENTE : PerfilAcesso.OPERADOR, Boolean.TRUE.equals(u.enabled()),
                u.requiredActions() != null && u.requiredActions().contains("UPDATE_PASSWORD"));
    }
}
