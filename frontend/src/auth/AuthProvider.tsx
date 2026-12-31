import type { User, UserManager } from 'oidc-client-ts'
import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { useNavigate } from 'react-router'
import { CAMINHO_RETORNO, concluirEntrada } from './oidc'
import { AuthContext, destinoSeguro, perfilDe, type Autenticacao } from './sessao'

interface Props {
  oidc: UserManager
  children: ReactNode
}

export function AuthProvider({ oidc, children }: Props) {
  const navegar = useNavigate()
  const [usuario, setUsuario] = useState<User>()
  const [carregando, setCarregando] = useState(() => window.location.pathname === CAMINHO_RETORNO)
  const [aviso, setAviso] = useState<string>()
  // As requisições leem o token mais recente sem recriar o cliente HTTP a cada renovação.
  const atual = useRef<User>(undefined)

  const definir = useCallback((novo: User | undefined) => {
    atual.current = novo
    setUsuario(novo)
  }, [])

  const sessaoExpirada = useCallback(() => {
    if (!atual.current) return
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
        try {
          await oidc.signinRedirect({ state: destinoSeguro(destino) })
        } catch {
          setAviso('O serviço de entrada está indisponível. Tente de novo em instantes.')
        }
      },
      async sair() {
        try {
          await oidc.signoutRedirect()
        } catch {
          // Sem o provedor, ao menos esta página esquece o token.
          await oidc.removeUser()
          definir(undefined)
          setAviso('Você saiu desta página, mas a sessão no serviço de entrada pode continuar aberta.')
        }
      },
      obterToken: () => atual.current?.access_token,
      sessaoExpirada,
    }),
    [aviso, carregando, definir, oidc, sessaoExpirada, usuario],
  )

  return <AuthContext value={auth}>{children}</AuthContext>
}
