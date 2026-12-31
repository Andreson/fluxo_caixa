import { expect, test } from 'vitest'
import { diasAtras, formatarData, formatarMoeda, lerValor } from '../../src/shared/formato'

test.each([
  ['150', '150.00'], ['150,5', '150.50'], ['1.234,56', '1234.56'], ['1.234', '1234.00'],
  ['150.75', '150.75'], [' R$ 10,00 ', '10.00'], ['007', '7.00'], ['0,01', '0.01'],
  ['9999999999999,99', '9999999999999.99'],
])('lê %s como %s', (texto, esperado) => {
  expect(lerValor(texto)).toBe(esperado)
})

test.each(['', '0', '0,00', '-5', '1,234', '1.23.4', '12a', '1e3', '10000000000000'])('recusa "%s"', (texto) => {
  expect(lerValor(texto)).toBeUndefined()
})

test('formata valores grandes sem perder centavos', () => {
  expect(formatarMoeda('9999999999999.99').replace(/\s/g, ' ')).toBe('R$ 9.999.999.999.999,99')
})

test('hoje segue o fuso do comerciante, não o UTC', () => {
  const agora = new Date('2026-01-01T02:00:00Z')
  expect(diasAtras(0, agora)).toBe('2025-12-31')
  expect(diasAtras(7, agora)).toBe('2025-12-24')
  expect(formatarData('2025-12-31')).toBe('31/12/2025')
})
