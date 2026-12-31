import { cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, expect, test } from 'vitest'
import type { RelatorioSaldo } from '../../src/features/saldo/api'
import { GraficoFluxo } from '../../src/features/saldo/GraficoFluxo'
import { Indicadores } from '../../src/features/saldo/Indicadores'
import { somar } from '../../src/shared/formato'

afterEach(cleanup)

const item = (data: string, entradas: string, saidas: string, net: string, fechamento: string | null, count: number) => ({
  period_start: data, period_end: data, opening_balance: '0.00', total_credits: entradas, total_debits: saidas, net,
  closing_balance: fechamento, count, changed_after_close: false, late_transactions: [],
})
const relatorio = (items: unknown[], filtered = false) => ({
  filtered, items, freshness: { status: 'ATUALIZADO', updated_until: null, timezone: 'America/Sao_Paulo' },
}) as RelatorioSaldo
const texto = () => document.body.textContent?.replace(/\s/g, ' ')
const DIAS = [item('2026-01-01', '100.10', '130.30', '-30.20', '-30.20', 2), item('2026-01-02', '0.20', '0.00', '0.20', '-30.00', 1)]

test.each([
  [[], '0.00'],
  [['0.10', '0.20'], '0.30'],
  [['-0.50', '0.20'], '-0.30'],
  [['9999999999999.99', '0.01'], '10000000000000.00'],
])('soma %j sem erro de arredondamento', (valores, total) => {
  expect(somar(valores)).toBe(total)
})

test('mostra o último saldo e os totais do período', () => {
  render(<Indicadores relatorio={relatorio(DIAS)} />)
  expect(texto()).toBe('Saldo em 02/01/2026-R$ 30,00Total de entradasR$ 100,30Total de saídasR$ 130,30Total de lançamentosR$ 230,603 lançamentos, entradas + saídas')
})

test('com filtro mostra o resultado, e não um saldo', () => {
  render(<Indicadores relatorio={relatorio(DIAS.map((i) => ({ ...i, closing_balance: null })), true)} />)
  expect(texto()).toContain('Resultado do filtro-R$ 30,00')
  expect(texto()).not.toContain('Saldo')
})

test('saldo ausente não vira zero', () => {
  render(<Indicadores relatorio={relatorio([item('2026-01-01', '1.00', '0.00', '1.00', null, 1)])} />)
  expect(texto()).toContain('Saldo em 01/01/2026Indisponível')
})

test('o gráfico mostra os valores do dia apontado e indica a tabela como alternativa', () => {
  const { container } = render(<GraficoFluxo relatorio={relatorio(DIAS)} />)
  expect(screen.getByRole('img').getAttribute('aria-label')).toContain('tabela')
  expect(texto()).not.toContain('R$ 100,10')
  fireEvent.pointerEnter(container.querySelectorAll('.coluna')[0]!)
  expect(texto()).toContain('01/01/2026Entradas R$ 100,10Saídas R$ 130,30')
})

test('sem movimento não há gráfico', () => {
  const { container } = render(<GraficoFluxo relatorio={relatorio([1, 2].map((d) => item(`2026-01-0${d}`, '0.00', '0.00', '0.00', '0.00', 0)))} />)
  expect(container.textContent).toBe('')
})
