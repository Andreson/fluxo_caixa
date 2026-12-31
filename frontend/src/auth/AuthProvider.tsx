import { ErrorResponse, type User, type UserManager } from 'oidc-client-ts'
import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { useNavigate } from 'react-router'
import { esquecerLancamento } from '../features/lancamentos/pendencia'
import { AvisoInatividade } from './AvisoInatividade'
import { useInatividade } from './inatividade'
import { CAMINHO_RETORNO, concluirEntrada, retomarSessao } from './oidc'
import { AuthContext, destinoSeguro, perfilDe, type Autenticacao } from './sessao'

/** Só o motivo da saída, para a tela de entrada mostrar depois do redirecionamento. */
const MOTIVO = 'motivo-da-saida'
const SEM_USO = 'Sua sessão foi encerrada após 30 minutos sem uso.'
const EXPIRADA = 'Sua sessão expirou. Entre de novo para continuar.'
const INDISPONIVEL = 'O serviço de entrada está indisponível. Tente de novo em instantes.'
/** Só indica que esta aba tinha uma sessão, para retomá-la ao recarregar. Não guarda token nem dado do usuário. */
const ABERTA = 'sessao-aberta'

interface Props {
  oidc: UserManager
  children: ReactNode
}

export function AuthProvider({ oidc, children }: Props) {
  const navegar = useNavigate()
  const [usuario, setUsuario] = useState<User>()
  const [carregando, setCarregando] = useState(
    () => window.location.pathname === CAMINHO_RETORNO || sessionStorage.getItem(ABERTA) !== null,
  )
  const [aviso, setAviso] = useState<string | undefined>(() => (sessionStorage.getItem(MOTIVO) ? SEM_USO : undefined))
  // As requisições leem o token mais recente sem recriar o cliente HTTP a cada renovação.
  const atual = useRef<User>(undefined)

  const definir = useCallback((novo: User | undefined) => {
    atual.current = novo
    if (novo) sessionStorage.setItem(ABERTA, '1')
    else sessionStorage.removeItem(ABERTA)
    setUsuario(novo)
  }, [])

  const sessaoExpirada = useCallback(() => {
    if (!atual.current) return
    esquecerLancamento()
    definir(undefined)
    setAviso(EXPIRADA)
    void oidc.removeUser()
  }, [definir, oidc])

  useEffect(() => {
    const aoCarregar = (novo: User) => definir(novo)
    oidc.events.addUserLoaded(aoCarregar)
    oidc.events.addAccessTokenExpired(sessaoExpirada)
    return () => {
      oidc.events.removeUserLoaded(aoCarregar)
      oidc.events.removeAccessTokenExpired(sessaoExpirada)
    }
  }, [definir, oidc, sessaoExpirada])

  useEffect(() => {
    let ativo = true
    if (window.location.pathname !== CAMINHO_RETORNO) {
      // Este efeito repete a cada troca de tela; com a sessão na memória, não há o que retomar.
      if (atual.current || sessionStorage.getItem(ABERTA) === null) return
      retomarSessao(oidc).catch(() => {
        if (!ativo) return
        definir(undefined)
        setAviso(INDISPONIVEL)
        setCarregando(false)
      })
      return () => {
        ativo = false
      }
    }
    concluirEntrada(oidc)
      .then((novo) => {
        if (!ativo) return
        definir(novo)
        setCarregando(false)
        void navegar(destinoSeguro(novo.state), { replace: true })
      })
      .catch((erro: unknown) => {
        if (!ativo) return
        definir(undefined)
        // O provedor só responde "required" à retomada, quando a sessão de lá acabou ou pede uma ação do usuário.
        const encerrada = erro instanceof ErrorResponse && erro.error?.endsWith('_required')
        setAviso(encerrada ? EXPIRADA : 'Não foi possível concluir a entrada. Tente de novo.')
        setCarregando(false)
        const destino = erro instanceof ErrorResponse ? destinoSeguro(erro.state) : '/'
        void navegar('/entrar', { replace: true, state: { destino } })
      })
    return () => {
      ativo = false
    }
  }, [definir, navegar, oidc])

  const terminar = useCallback(async () => {
    // Antes do redirecionamento: os dados não podem continuar na tela se o provedor demorar.
    esquecerLancamento()
    // O fim da sessão precisa do id_token, que o oidc-client-ts lê do próprio armazenamento.
    definir(undefined)
    try {
      await oidc.signoutRedirect()
    } catch {
      // Sem o provedor, ao menos esta página esquece o token.
      await oidc.removeUser()
      setAviso('Você saiu desta página, mas a sessão no serviço de entrada pode continuar aberta.')
      setCarregando(false)
    }
  }, [definir, oidc])

  const { restante, continuar, avisarSaida } = useInatividade(usuario !== undefined, {
    aoEsgotar() {
      sessionStorage.setItem(MOTIVO, 'sem-uso')
      setAviso(SEM_USO)
      void terminar()
    },
    aoEncerrarEmOutraAba(motivo) {
      esquecerLancamento()
      definir(undefined)
      setAviso(motivo === 'sem-uso' ? SEM_USO : 'Você saiu em outra aba.')
      void oidc.removeUser()
    },
  })

  const auth = useMemo<Autenticacao>(
    () => ({
      estado: carregando ? 'carregando' : usuario ? 'autenticado' : 'anonimo',
      sessao: usuario && {
        nome: usuario.profile.preferred_username ?? usuario.profile.sub,
        perfil: perfilDe(usuario.profile.roles),
      },
      aviso,
      async entrar(destino) {
        setAviso(undefined)
        sessionStorage.removeItem(MOTIVO)
        try {
          // "replace": o botão Voltar não pode cair na página que redireciona.
          await oidc.signinRedirect({ redirectMethod: 'replace', state: destinoSeguro(destino) })
        } catch {
          setAviso(INDISPONIVEL)
        }
      },
      async sair() {
        avisarSaida.current()
        // Até o provedor encerrar a sessão, a tela de entrada não pode abrir: ela entraria de novo com a sessão antiga.
        setCarregando(true)
        await terminar()
      },
      obterToken: () => atual.current?.access_token,
      sessaoExpirada,
    }),
    [avisarSaida, aviso, carregando, oidc, sessaoExpirada, terminar, usuario],
  )

  return (
    <AuthContext value={auth}>
      {children}
      {restante !== undefined && (
        <AvisoInatividade restante={restante} aoContinuar={continuar} aoSair={() => void auth.sair()} />
      )}
    </AuthContext>
  )
}
