import { cleanup, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { SaldoDiarioPage } from '../../src/features/saldo/SaldoDiarioPage'
import { ApiContext } from '../../src/shared/api/contexto'
import { ServicoIndisponivel, type HttpClient } from '../../src/shared/api/httpClient'

const item = (inicio: string, fim = inicio, extra = {}) => ({
  period_start: inicio, period_end: fim, opening_balance: '10.00', total_credits: '100.00', total_debits: '130.00',
  net: '-30.00', closing_balance: '-20.00', count: 2, changed_after_close: false, late_transactions: [], ...extra,
})
const tardio = (id: string, data: string) => ({
  id, type: 'ENTRADA', amount: '50.00', transaction_date: data, created_at: '2026-01-04T15:00:00Z',
})
const relatorio = (items: unknown[], filtered = false) => ({
  filtered, items,
  freshness: { status: 'ATUALIZADO', updated_until: '2026-01-04T15:30:00Z', timezone: 'America/Sao_Paulo' },
})
const diario = vi.fn()
const cadastros = vi.fn()
const obter = async (caminho: string, parametros?: unknown) =>
  caminho.startsWith('/api/reports') ? diario(parametros) : cadastros(caminho)

beforeEach(() => {
  diario.mockReset().mockResolvedValue(relatorio([item('2026-01-01')]))
  cadastros.mockReset().mockImplementation(async (caminho: string) => caminho.endsWith('/categories')
    ? [{ id: 'c1', name: 'Vendas', active: true }, { id: 'c2', name: 'Fretes', active: false }]
    : [{ id: 'm1', code: 'PIX', description: 'Pix' }])
})
afterEach(cleanup)

const abrir = () => render(
  <ApiContext value={{ obter: obter as HttpClient['obter'], gravar: vi.fn(), executar: vi.fn(), baixar: vi.fn(), remover: vi.fn() }}><SaldoDiarioPage /></ApiContext>)
const escolher = (campo: string, opcao: string) => userEvent.selectOptions(screen.getByLabelText(campo), opcao)
const consultar = () => userEvent.click(screen.getByRole('button', { name: 'Consultar' }))
const colunas = async () => within(await screen.findByRole('table')).getAllByRole('columnheader').map((c) => c.textContent)

test('combina os filtros e mostra só os totais do recorte', async () => {
  abrir()
  await screen.findByRole('option', { name: 'Vendas' })
  diario.mockResolvedValue(relatorio([item('2026-01-01', '2026-01-01', { opening_balance: null, closing_balance: null })], true))
  await escolher('Tipo', 'Saídas')
  await escolher('Categoria', 'Fretes (inativa)')
  await escolher('Meio de pagamento', 'Pix')
  // Mudar o filtro não consulta; só o botão.
  expect(diario).toHaveBeenCalledOnce()
  await consultar()
  expect(await colunas()).toEqual(['Dia', 'Entradas', 'Saídas', 'Resultado', 'Lançamentos'])
  expect(diario).toHaveBeenLastCalledWith(expect.objectContaining({
    type: 'SAIDA', category_id: 'c2', payment_method_code: 'PIX', group_by: 'DAY',
  }))
  expect(within(screen.getByRole('table')).getByText(/-R\$\s30,00/)).toBeTruthy()
  expect(screen.getByText(/sem saldo/)).toBeTruthy()
  expect(screen.queryByText('Indisponível')).toBeNull()
})

test('agrupa por mês e mostra o intervalo de cada grupo', async () => {
  abrir()
  await colunas()
  diario.mockResolvedValue(relatorio([item('2025-12-28', '2025-12-31'), item('2026-01-01', '2026-01-04')]))
  await escolher('Agrupar por', 'Mês')
  await consultar()
  await screen.findByText('Período')
  expect(diario).toHaveBeenLastCalledWith(expect.objectContaining({ group_by: 'MONTH' }))
  expect(await colunas()).toEqual(['Período', 'Abertura', 'Entradas', 'Saídas', 'Fechamento', 'Lançamentos'])
  expect(screen.getAllByRole('rowheader').map((l) => l.textContent))
    .toEqual(['01/01/2026 a 04/01/2026', '28/12/2025 a 31/12/2025'])
})

test('sem os cadastros, o saldo aparece e os filtros podem ser carregados depois', async () => {
  cadastros.mockRejectedValueOnce(new ServicoIndisponivel())
  abrir()
  await colunas()
  const categoria = screen.getByLabelText<HTMLSelectElement>('Categoria')
  expect(categoria.disabled).toBe(true)
  await userEvent.click(await screen.findByRole('button', { name: 'Carregar filtros' }))
  await waitFor(() => expect(categoria.disabled).toBe(false))
  expect(diario).toHaveBeenCalledOnce()
})

test('avisa os dias alterados e lista cada causa uma só vez', async () => {
  const a = tardio('a', '2026-01-01')
  diario.mockResolvedValue(relatorio([
    item('2026-01-01', '2026-01-01', { changed_after_close: true, late_transactions: [a] }),
    item('2026-01-02', '2026-01-02', { changed_after_close: true, late_transactions: [a, tardio('b', '2026-01-02')] }),
    item('2026-01-04'),
  ]))
  abrir()
  const aviso = await screen.findByRole('region', { name: 'Saldo alterado depois do encerramento' })
  expect(aviso.textContent).toContain('mudaram: 01/01/2026, 02/01/2026.')
  expect(within(aviso).getByText('Ver os 2 lançamentos')).toBeTruthy()
  const causas = within(aviso).getAllByRole('listitem', { hidden: true }).map((c) => c.textContent)
  expect(causas).toHaveLength(2)
  expect(causas[0]).toMatch(/^Entrada de R\$\s50,00 com data de 01\/01\/2026, registrada em 04\/01\/2026,? 12:00$/)
  expect(screen.getAllByText('Alterado')).toHaveLength(2)
})

test('sem dia alterado, não há aviso', async () => {
  abrir()
  await colunas()
  expect(screen.queryByText(/depois do encerramento/)).toBeNull()
})
