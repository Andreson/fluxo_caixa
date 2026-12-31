import type { HttpClient } from '../../shared/api/httpClient'

export type Tipo = 'ENTRADA' | 'SAIDA'

export interface Categoria {
  id: string
  name: string
  active: boolean
}

export interface MeioPagamento {
  id: string
  code: string
  description: string
}

/** Valores chegam e saem como texto decimal, para não perder precisão. */
export interface NovoLancamento {
  type: Tipo
  amount: string
  transaction_date: string
  category_id: string
  payment_method_id: string
  description?: string
}

export interface Lancamento {
  id: string
  type: Tipo
  amount: string
  transaction_date: string
  category: Categoria
  payment_method: MeioPagamento
  description?: string | null
  status: 'LIQUIDADO' | 'ESTORNADO'
  reversal_of_id?: string | null
  reversal_reason?: string | null
  created_at: string
  created_by: string
}

export interface PaginaLancamentos {
  items: Lancamento[]
  has_next: boolean
}

const BASE = '/api/core/v1'

export const lancamentosApi = (http: HttpClient) => ({
  categoriasAtivas: () => http.obter<Categoria[]>(`${BASE}/categories`, { active: 'true' }),
  /** Inclui as inativas, que ainda aparecem em lançamentos antigos. */
  categorias: () => http.obter<Categoria[]>(`${BASE}/categories`),
  criarCategoria: (nome: string) => http.executar<Categoria>(`${BASE}/categories`, { name: nome }),
  inativarCategoria: (id: string) => http.executar<void>(`${BASE}/categories/${id}/deactivate`),
  meiosPagamento: () => http.obter<MeioPagamento[]>(`${BASE}/payment-methods`),
  registrar: (novo: NovoLancamento, chave: string) => http.gravar<Lancamento>(`${BASE}/transactions`, novo, chave),
  estornar: (id: string, motivo: string, chave: string) =>
    http.gravar<Lancamento>(`${BASE}/transactions/${id}/reverse`, { reason: motivo }, chave),
  recentes: (pagina: number, tamanho: number) =>
    http.obter<PaginaLancamentos>(`${BASE}/transactions`, { page: String(pagina), size: String(tamanho) }),
})
