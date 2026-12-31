import { InMemoryWebStorage, UserManager, WebStorageStateStore, type User } from 'oidc-client-ts'

export const CAMINHO_RETORNO = '/entrar/retorno'

/**
 * Authorization Code com PKCE. Os tokens ficam só na memória: ao recarregar a página, `retomarSessao` obtém outros
 * enquanto a sessão do provedor durar. O sessionStorage guarda apenas o estado do redirecionamento.
 */
export function criarUserManager(): UserManager {
  return new UserManager({
    authority: import.meta.env.VITE_OIDC_AUTHORITY ?? 'https://localhost:9443/realms/fluxo-caixa',
    client_id: import.meta.env.VITE_OIDC_CLIENT_ID ?? 'fluxo-caixa-web',
    redirect_uri: window.location.origin + CAMINHO_RETORNO,
    post_logout_redirect_uri: window.location.origin + '/',
    scope: 'openid',
    userStore: new WebStorageStateStore({ store: new InMemoryWebStorage() }),
    stateStore: new WebStorageStateStore({ store: window.sessionStorage }),
    automaticSilentRenew: true,
  })
}

/** O redirecionamento acontece uma só vez por página, mesmo com o StrictMode. */
const retomadas = new WeakMap<UserManager, Promise<void>>()

/**
 * Vai ao provedor e volta à tela atual sem mostrar o formulário de senha. Se a sessão de lá acabou,
 * o retorno traz um erro, tratado por `concluirEntrada`. Só rejeita se o provedor não responder.
 */
export function retomarSessao(oidc: UserManager): Promise<void> {
  let retomada = retomadas.get(oidc)
  if (!retomada) {
    const { pathname, search } = window.location
    // "replace": o botão Voltar do navegador não pode passar pelo redirecionamento.
    retomada = oidc.signinRedirect({ prompt: 'none', redirectMethod: 'replace', state: pathname + search })
    retomadas.set(oidc, retomada)
  }
  return retomada
}

/** O código de retorno só vale uma vez, e o StrictMode executa os efeitos duas vezes. */
const retornos = new WeakMap<UserManager, Promise<User>>()

export function concluirEntrada(oidc: UserManager): Promise<User> {
  let retorno = retornos.get(oidc)
  if (!retorno) {
    retorno = oidc.signinRedirectCallback()
    retornos.set(oidc, retorno)
  }
  return retorno
}
