import type { HttpClient } from '../../shared/api/httpClient'
import { formatarData } from '../../shared/formato'
import type { Tipo } from '../lancamentos/api'

export type Agrupamento = 'DAY' | 'WEEK' | 'MONTH'

/** Filtro vazio não restringe. */
export interface ConsultaSaldo {
  de: string
  ate: string
  agrupar: Agrupamento
  tipo: Tipo | ''
  categoria: string
  meio: string
}

export interface LancamentoTardio {
  id: string
  type: Tipo
  amount: string
  transaction_date: string
  created_at: string
}

export interface ItemSaldo {
  period_start: string
  period_end: string
  opening_balance: string | null
  total_credits: string
  total_debits: string
  net: string
  closing_balance: string | null
  count: number
  changed_after_close: boolean
  late_transactions: LancamentoTardio[]
}

export interface Atualidade {
  status: 'ATUALIZADO' | 'INCOMPLETO'
  updated_until: string | null
  timezone: string
}

export interface RelatorioSaldo {
  /** Com filtro só há totais do recorte: abertura e fechamento vêm nulos (FR-019). */
  filtered: boolean
  freshness: Atualidade
  items: ItemSaldo[]
}

export type Formato = 'CSV' | 'PDF'

export interface Exportacao {
  job_id: string
  status: 'PENDENTE' | 'PROCESSANDO' | 'CONCLUIDA' | 'FALHOU' | 'EXPIRADA'
  format: Formato
  expires_at?: string | null
}

const BASE = '/api/reports/v1/reports'

export const exportacaoApi = (http: HttpClient) => ({
  solicitar: ({ de, ate, tipo, categoria, meio }: ConsultaSaldo, format: Formato) =>
    http.executar<Exportacao>(`${BASE}/export`, {
      start_date: de, end_date: ate, type: tipo || null, category_id: categoria || null,
      payment_method_code: meio || null, format,
    }),
  situacao: (id: string) => http.obter<Exportacao>(`${BASE}/export/${id}`),
  baixar: (id: string) => http.baixar(`${BASE}/export/${id}/download`),
  link: (id: string) => http.executar<{ url: string }>(`${BASE}/export/${id}/download-link`, {}),
})

export const saldoApi = (http: HttpClient) => ({
  diario: ({ de, ate, agrupar, tipo, categoria, meio }: ConsultaSaldo) =>
    http.obter<RelatorioSaldo>(`${BASE}/daily-balance`, {
      start_date: de, end_date: ate, group_by: agrupar, type: tipo, category_id: categoria, payment_method_code: meio,
    }),
})

export const formatarPeriodo = ({ period_start: inicio, period_end: fim }: ItemSaldo) =>
  inicio === fim ? formatarData(inicio) : `${formatarData(inicio)} a ${formatarData(fim)}`
