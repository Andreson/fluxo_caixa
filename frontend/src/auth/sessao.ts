import { createContext, use } from 'react'

export type Perfil = 'OPERADOR' | 'GERENTE'

export interface Sessao {
  nome: string
  /** Ausente quando o usuário não tem nenhum dos dois perfis. */
  perfil: Perfil | undefined
}

export interface Autenticacao {
  estado: 'carregando' | 'anonimo' | 'autenticado'
  sessao?: Sessao
  /** Explica por que o usuário voltou à tela de entrada. */
  aviso?: string
  entrar(destino?: string): Promise<void>
  sair(): Promise<void>
  obterToken(): string | undefined
  /** Chamado quando uma API recusa o token. */
  sessaoExpirada(): void
}

export const AuthContext = createContext<Autenticacao | undefined>(undefined)

export function useAuth(): Autenticacao {
  const auth = use(AuthContext)
  if (!auth) throw new Error('useAuth precisa estar dentro de AuthProvider')
  return auth
}

/** O perfil só organiza a tela; quem autoriza é sempre a API. */
export function perfilDe(roles: unknown): Perfil | undefined {
  if (!Array.isArray(roles)) return undefined
  if (roles.includes('GERENTE')) return 'GERENTE'
  return roles.includes('OPERADOR') ? 'OPERADOR' : undefined
}

/** Só aceita caminhos desta aplicação, para o login não levar a outro site. */
export function destinoSeguro(destino: unknown): string {
  return typeof destino === 'string' && /^\/(?![/\\])/.test(destino) ? destino : '/'
}
