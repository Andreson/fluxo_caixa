import { cleanup, fireEvent, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { SaldoDiarioPage } from '../../src/features/saldo/SaldoDiarioPage'
import { ApiContext } from '../../src/shared/api/contexto'
import { ServicoIndisponivel, type HttpClient } from '../../src/shared/api/httpClient'
import { diasAtras } from '../../src/shared/formato'

const ROTA = '/api/reports/v1/reports/daily-balance'
const SEM_FILTRO = { group_by: 'DAY', type: '', category_id: '', payment_method_code: '' }
const dia = (data: string, abertura: string | null, entradas: string, saidas: string, fechamento: string | null, count = 0) => ({
  period_start: data, period_end: data, opening_balance: abertura, total_credits: entradas, total_debits: saidas,
  net: '0.00', closing_balance: fechamento, count, changed_after_close: false, late_transactions: [],
})
const relatorio = (freshness = {}) => ({
  filtered: false,
  freshness: { status: 'ATUALIZADO', updated_until: '2026-01-02T15:30:00Z', timezone: 'America/Sao_Paulo', ...freshness },
  items: [dia('2026-01-01', '0.00', '100.00', '130.00', '-30.00', 2), dia('2026-01-02', '-30.00', '0.00', '0.00', '-30.00')],
})
const diario = vi.fn()
// Os cadastros dos filtros vêm de outra API.
const obter = async (caminho: string, parametros?: unknown) => (caminho === ROTA ? diario(parametros) : [])

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['Date'], now: new Date('2026-01-02T16:00:00Z') })
  diario.mockReset().mockResolvedValue(relatorio())
})
afterEach(() => {
  cleanup()
  vi.useRealTimers()
})

const abrir = () => render(<ApiContext value={{ obter: obter as HttpClient['obter'], gravar: vi.fn(), executar: vi.fn(), baixar: vi.fn(), remover: vi.fn() }}><SaldoDiarioPage /></ApiContext>)
const linhas = async () => within(await screen.findByRole('table')).getAllByRole('row').slice(1)
  .map((l) => [...l.children].map((c) => c.textContent?.replace(/\s/g, ' ')))
async function consultar(de: string, ate: string) {
  fireEvent.change(screen.getByLabelText('De'), { target: { value: de } })
  fireEvent.change(screen.getByLabelText('Até'), { target: { value: ate } })
  await userEvent.click(screen.getByRole('button', { name: 'Consultar' }))
}

test('abre com hoje e os 7 dias anteriores, do mais novo ao mais antigo', async () => {
  abrir()
  expect(await linhas()).toEqual([
    ['02/01/2026', '-R$ 30,00', 'R$ 0,00', 'R$ 0,00', '-R$ 30,00', '0'],
    ['01/01/2026', 'R$ 0,00', 'R$ 100,00', 'R$ 130,00', '-R$ 30,00', '2'],
  ])
  expect(diario).toHaveBeenCalledExactlyOnceWith({ start_date: '2025-12-26', end_date: '2026-01-02', ...SEM_FILTRO })
  expect(diasAtras(7)).toBe('2025-12-26')
  expect(screen.getByText('Atualizado até 12:30')).toBeTruthy()
  expect(screen.queryByRole('alert')).toBeNull()
})

test('pendência mostra saldo incompleto e o último horário completo, com a data', async () => {
  diario.mockResolvedValue(relatorio({ status: 'INCOMPLETO', updated_until: '2026-01-01T15:30:00Z' }))
  abrir()
  const aviso = await screen.findByRole('alert')
  expect(aviso.textContent).toContain('Saldo incompleto.')
  expect(aviso.textContent).toMatch(/Atualizado até 12:30 de 01\/01\/(20)?26/)
})

test('sem horário de consolidação, não inventa um', async () => {
  diario.mockResolvedValue(relatorio({ status: 'INCOMPLETO', updated_until: null }))
  abrir()
  expect((await screen.findByRole('alert')).textContent).toContain('Horário de atualização ainda não disponível')
})

test('saldo ausente não vira zero', async () => {
  diario.mockResolvedValue({ ...relatorio(), items: [dia('2026-01-02', null, '1.00', '0.00', null, 1)] })
  abrir()
  expect(await linhas()).toEqual([['02/01/2026', 'Indisponível', 'R$ 1,00', 'R$ 0,00', 'Indisponível', '1']])
})

test('relatório fora do ar não mostra saldo nenhum e permite repetir', async () => {
  diario.mockRejectedValueOnce(new ServicoIndisponivel())
  abrir()
  expect((await screen.findByRole('alert')).textContent).toContain(new ServicoIndisponivel().message)
  expect(screen.queryByRole('table')).toBeNull()
  expect(document.body.textContent).not.toContain('R$')
  await userEvent.click(screen.getByRole('button', { name: 'Tentar de novo' }))
  expect(await linhas()).toHaveLength(2)
})

test('falha em nova consulta tira da tela o saldo anterior', async () => {
  abrir()
  await linhas()
  diario.mockRejectedValueOnce(new ServicoIndisponivel())
  await userEvent.click(screen.getByRole('button', { name: 'Consultar' }))
  await screen.findByRole('alert')
  expect(document.body.textContent).not.toContain('R$')
})

test('consulta outro período de até 90 dias', async () => {
  abrir()
  await linhas()
  await consultar('2025-10-05', '2026-01-02')
  expect(diario).toHaveBeenLastCalledWith({ start_date: '2025-10-05', end_date: '2026-01-02', ...SEM_FILTRO })
})

test.each([
  ['', '2026-01-02', 'Informe as duas datas.'],
  ['2026-01-02', '2026-01-01', 'A data inicial não pode ser depois da final.'],
  ['2025-10-04', '2026-01-02', 'Escolha um período de até 90 dias.'],
])('período de "%s" a "%s" é recusado sem consultar', async (de, ate, mensagem) => {
  abrir()
  await linhas()
  await consultar(de, ate)
  expect(screen.getByRole('alert').textContent).toBe(mensagem)
  expect(document.activeElement).toBe(screen.getByLabelText('De'))
  expect(diario).toHaveBeenCalledOnce()
})
