import type { HttpClient } from '../../shared/api/httpClient'

export interface Periodo {
  de: string
  ate: string
}

export interface ItemSaldo {
  period_start: string
  period_end: string
  opening_balance: string | null
  total_credits: string
  total_debits: string
  closing_balance: string | null
  count: number
}

export interface Atualidade {
  status: 'ATUALIZADO' | 'INCOMPLETO'
  updated_until: string | null
  timezone: string
}

export interface RelatorioSaldo {
  freshness: Atualidade
  items: ItemSaldo[]
}

export const saldoApi = (http: HttpClient) => ({
  diario: ({ de, ate }: Periodo) =>
    http.obter<RelatorioSaldo>('/api/reports/v1/reports/daily-balance', { start_date: de, end_date: ate }),
})
