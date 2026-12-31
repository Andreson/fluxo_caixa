import { act, cleanup, fireEvent, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import type { ConsultaSaldo } from '../../src/features/saldo/api'
import { ExportacaoPanel } from '../../src/features/saldo/ExportacaoPanel'
import { ApiContext } from '../../src/shared/api/contexto'
import { ProblemaApi, ServicoIndisponivel } from '../../src/shared/api/httpClient'

const ROTA = '/api/reports/v1/reports/export'
const consulta: ConsultaSaldo = { de: '2026-01-01', ate: '2026-01-08', agrupar: 'WEEK', tipo: 'SAIDA', categoria: '', meio: '' }
const job = (status: string, format = 'CSV') => ({ job_id: 'j1', status, format, expires_at: status === 'CONCLUIDA' ? '2026-01-08T15:15:00Z' : null })
const obter = vi.fn()
const executar = vi.fn()
const baixar = vi.fn()
const clique = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => {})

beforeEach(() => {
  vi.useFakeTimers({ now: new Date('2026-01-08T15:00:00Z') })
  obter.mockReset()
  executar.mockReset().mockResolvedValue(job('PENDENTE'))
  baixar.mockReset().mockResolvedValue(new Blob(['x']))
  clique.mockClear()
  URL.createObjectURL = vi.fn(() => 'blob:x')
  URL.revokeObjectURL = vi.fn()
})
afterEach(() => {
  cleanup()
  vi.useRealTimers()
})

const tela = (c: ConsultaSaldo) => (
  <ApiContext value={{ obter, executar, baixar, gravar: vi.fn(), remover: vi.fn() }}><ExportacaoPanel consulta={c} /></ApiContext>)
const clicar = (nome: string) => act(async () => { fireEvent.click(screen.getByRole('button', { name: nome })) })
const avancar = () => act(() => vi.advanceTimersByTimeAsync(2_000))
const situacao = () => screen.getByRole('status').textContent
async function concluir() {
  obter.mockResolvedValue(job('CONCLUIDA'))
  render(tela(consulta))
  await clicar('Gerar arquivo')
  await avancar()
}

test('acompanha até concluir, para de consultar e baixa', async () => {
  obter.mockResolvedValueOnce(job('PROCESSANDO')).mockResolvedValueOnce(job('CONCLUIDA'))
  const { rerender } = render(tela(consulta))
  await clicar('Gerar arquivo')
  expect(executar).toHaveBeenCalledExactlyOnceWith(ROTA, {
    start_date: '2026-01-01', end_date: '2026-01-08', type: 'SAIDA', category_id: null, payment_method_code: null, format: 'CSV',
  })
  expect(situacao()).toBe('Extrato em CSV de 01/01/2026 a 08/01/2026, com filtros: na fila.')
  // Um segundo clique durante a geração não cria outro pedido.
  await clicar('Gerando…')
  await avancar()
  expect(situacao()).toContain('em processamento')
  await avancar()
  expect(situacao()).toContain('pronto, disponível até 12:15.')
  await avancar()
  expect(obter).toHaveBeenCalledTimes(2)
  expect(executar).toHaveBeenCalledOnce()

  // Mudar os filtros da tela não muda o arquivo já gerado.
  rerender(tela({ ...consulta, de: '2026-01-05' }))
  expect(situacao()).toContain('Extrato em CSV de 01/01/2026')
  await clicar('Baixar arquivo')
  expect(baixar).toHaveBeenCalledExactlyOnceWith(`${ROTA}/j1/download`)
  expect(clique.mock.contexts[0]).toMatchObject({ download: 'extrato-2026-01-01-a-2026-01-08.csv' })
  await act(() => vi.advanceTimersByTimeAsync(10_000))
  expect(URL.revokeObjectURL).toHaveBeenCalledWith('blob:x')
})

test('gera em PDF e baixa pelo link temporário, em outra aba', async () => {
  executar.mockResolvedValueOnce(job('PENDENTE', 'PDF'))
  obter.mockResolvedValue(job('CONCLUIDA', 'PDF'))
  render(tela(consulta))
  expect(screen.getByRole<HTMLInputElement>('radio', { name: 'CSV (planilha)' }).checked).toBe(true)
  fireEvent.click(screen.getByRole('radio', { name: 'PDF' }))
  await clicar('Gerar arquivo')
  expect(executar).toHaveBeenCalledWith(ROTA, expect.objectContaining({ format: 'PDF' }))
  await avancar()
  expect(situacao()).toContain('disponível até 12:15. Quem tiver o link do arquivo pode abri-lo')

  // Trocar a opção depois não muda como o arquivo pronto é baixado.
  fireEvent.click(screen.getByRole('radio', { name: 'CSV (planilha)' }))
  executar.mockResolvedValueOnce({ url: 'https://armazenamento.exemplo/x.pdf?assinatura' })
  await clicar('Baixar arquivo')
  expect(executar).toHaveBeenLastCalledWith(`${ROTA}/j1/download-link`, {})
  expect(clique.mock.contexts[0]).toMatchObject({
    href: 'https://armazenamento.exemplo/x.pdf?assinatura', target: '_blank', rel: 'noopener noreferrer',
  })
  expect(baixar).not.toHaveBeenCalled()

  executar.mockRejectedValueOnce(new ProblemaApi(410, 'Expirada', 'Prazo vencido.'))
  await clicar('Baixar arquivo')
  expect(situacao()).toContain('o prazo de 15 minutos terminou')
})

test('falha na geração orienta a gerar de novo', async () => {
  obter.mockResolvedValue(job('FALHOU'))
  render(tela(consulta))
  await clicar('Gerar arquivo')
  await avancar()
  expect(situacao()).toContain('não foi possível gerar')
  expect(screen.queryByRole('button', { name: 'Baixar arquivo' })).toBeNull()
  expect(screen.getByRole('button', { name: 'Gerar arquivo' })).toBeTruthy()
})

test('prazo vencido no download tira o botão', async () => {
  await concluir()
  baixar.mockRejectedValueOnce(new ProblemaApi(410, 'Expirada', 'Prazo vencido.'))
  await clicar('Baixar arquivo')
  expect(situacao()).toContain('o prazo de 15 minutos terminou')
  expect(screen.queryByRole('button', { name: 'Baixar arquivo' })).toBeNull()
})

test('download que falha pode ser repetido', async () => {
  await concluir()
  baixar.mockRejectedValueOnce(new ServicoIndisponivel())
  await clicar('Baixar arquivo')
  expect(screen.getByRole('alert').textContent).toContain('Serviço indisponível')
  await clicar('Baixar arquivo')
  expect(clique).toHaveBeenCalledOnce()
  expect(screen.queryByRole('alert')).toBeNull()
})

test('perda do acompanhamento retoma o mesmo pedido', async () => {
  obter.mockRejectedValueOnce(new ServicoIndisponivel())
  render(tela(consulta))
  await clicar('Gerar arquivo')
  await avancar()
  obter.mockResolvedValue(job('CONCLUIDA'))
  await clicar('Verificar de novo')
  expect(situacao()).toContain('pronto')
  expect(executar).toHaveBeenCalledOnce()
})

test('pedido recusado mostra o motivo', async () => {
  executar.mockRejectedValueOnce(new ProblemaApi(400, 'Inválido', 'Período inválido.'))
  render(tela(consulta))
  await clicar('Gerar arquivo')
  expect(screen.getByRole('alert').textContent).toBe('Período inválido.')
  expect(screen.getByRole('button', { name: 'Gerar arquivo' })).toBeTruthy()
})
