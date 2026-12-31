import type { User, UserManager } from 'oidc-client-ts'
import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { useNavigate } from 'react-router'
import { esquecerLancamento } from '../features/lancamentos/pendencia'
import { AvisoInatividade } from './AvisoInatividade'
import { useInatividade } from './inatividade'
import { CAMINHO_RETORNO, concluirEntrada } from './oidc'
import { AuthContext, destinoSeguro, perfilDe, type Autenticacao } from './sessao'

/** Só o motivo da saída, para a tela de entrada mostrar depois do redirecionamento. */
const MOTIVO = 'motivo-da-saida'
const SEM_USO = 'Sua sessão foi encerrada após 30 minutos sem uso.'

interface Props {
  oidc: UserManager
  children: ReactNode
}

export function AuthProvider({ oidc, children }: Props) {
  const navegar = useNavigate()
  const [usuario, setUsuario] = useState<User>()
  const [carregando, setCarregando] = useState(() => window.location.pathname === CAMINHO_RETORNO)
  const [aviso, setAviso] = useState<string | undefined>(() => (sessionStorage.getItem(MOTIVO) ? SEM_USO : undefined))
  // As requisições leem o token mais recente sem recriar o cliente HTTP a cada renovação.
  const atual = useRef<User>(undefined)

  const definir = useCallback((novo: User | undefined) => {
    atual.current = novo
    setUsuario(novo)
  }, [])

  const sessaoExpirada = useCallback(() => {
    if (!atual.current) return
    esquecerLancamento()
    definir(undefined)
    setAviso('Sua sessão expirou. Entre de novo para continuar.')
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
    if (window.location.pathname !== CAMINHO_RETORNO) return
    let ativo = true
    concluirEntrada(oidc)
      .then((novo) => {
        if (!ativo) return
        definir(novo)
        setCarregando(false)
        void navegar(destinoSeguro(novo.state), { replace: true })
      })
      .catch(() => {
        if (!ativo) return
        setAviso('Não foi possível concluir a entrada. Tente de novo.')
        setCarregando(false)
        void navegar('/entrar', { replace: true })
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
          await oidc.signinRedirect({ state: destinoSeguro(destino) })
        } catch {
          setAviso('O serviço de entrada está indisponível. Tente de novo em instantes.')
        }
      },
      async sair() {
        avisarSaida.current()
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
