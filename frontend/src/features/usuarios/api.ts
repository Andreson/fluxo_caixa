import type { Perfil } from '../../auth/sessao'
import type { HttpClient } from '../../shared/api/httpClient'

export type Situacao = 'ATIVO' | 'DESABILITADO'

export interface Usuario {
  id: string
  name: string
  username: string
  email: string
  role: Perfil
  status: Situacao
  /** Ainda não criou a própria senha. */
  password_change_pending: boolean
}

export interface NovoUsuario {
  name: string
  username: string
  email: string
  role: Perfil
}

/** A API só devolve a senha nesta resposta; ela não pode ser consultada depois. */
export interface SenhaProvisoria {
  temporary_password: string
  expires_at: string
}

export interface AvisoSenha {
  reset_by: string
  reset_at: string
}

const BASE = '/api/core/v1'

export const usuariosApi = (http: HttpClient) => ({
  listar: (pagina: number, situacao: Situacao | '') =>
    http.obter<{ items: Usuario[]; has_next: boolean }>(`${BASE}/users`, { page: String(pagina), status: situacao }),
  cadastrar: (novo: NovoUsuario) => http.executar<SenhaProvisoria & { user: Usuario }>(`${BASE}/users`, novo),
  desabilitar: (id: string) => http.executar<Usuario>(`${BASE}/users/${id}/disable`),
  reabilitar: (id: string) => http.executar<Usuario>(`${BASE}/users/${id}/enable`),
  gerarSenha: (id: string) => http.executar<SenhaProvisoria>(`${BASE}/users/${id}/temporary-password`),
  /** Sem resposta quando não há o que avisar. */
  avisoDeSenha: () => http.obter<AvisoSenha | undefined>(`${BASE}/me/password-notice`),
  confirmarAviso: () => http.remover(`${BASE}/me/password-notice`),
})
