package br.com.fluxocaixa.core.application.usecases;

import br.com.fluxocaixa.core.application.dto.Usuario;
import br.com.fluxocaixa.core.application.dto.UsuarioAutenticado;
import java.util.List;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.data.domain.SliceImpl;
import org.springframework.stereotype.Service;

/** Usuários da empresa do Gerente, em ordem de nome de usuário. */
@Service
public class ListarUsuarios {

    private static final int TAMANHO = 20;

    private final AutorizacaoGestao autorizacao;
    private final ProvedorUsuarios provedor;

    public ListarUsuarios(AutorizacaoGestao autorizacao, ProvedorUsuarios provedor) {
        this.autorizacao = autorizacao;
        this.provedor = provedor;
    }

    /** @param ativos nulo traz todos */
    public Slice<Usuario> executar(UsuarioAutenticado autor, Boolean ativos, int pagina) {
        List<Usuario> encontrados = autorizacao.executar(autor,
                () -> provedor.listar(autor.empresaId(), ativos, pagina * TAMANHO, TAMANHO + 1));
        boolean temMais = encontrados.size() > TAMANHO;
        return new SliceImpl<>(temMais ? encontrados.subList(0, TAMANHO) : encontrados,
                PageRequest.of(pagina, TAMANHO), temMais);
    }
}
