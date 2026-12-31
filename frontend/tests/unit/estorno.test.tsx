import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { AuthContext, type Perfil } from '../../src/auth/sessao'
import { LancamentosRecentesPage } from '../../src/features/lancamentos/LancamentosRecentesPage'
import { ApiContext } from '../../src/shared/api/contexto'
import { ProblemaApi, SituacaoNaoConfirmada } from '../../src/shared/api/httpClient'

const original = {
  id: 'l1', type: 'ENTRADA', amount: '150.00', transaction_date: '2026-01-01',
  category: { id: 'c1', name: 'Vendas', active: true }, payment_method: { id: 'm1', code: 'PIX', description: 'Pix' },
  status: 'LIQUIDADO', created_at: '2026-01-01T12:00:00Z', created_by: 'maria',
}
const estorno = {
  ...original, id: 'l2', type: 'SAIDA', transaction_date: '2026-01-02', reversal_of_id: 'l1', reversal_reason: 'Valor errado',
}
const obter = vi.fn()
const gravar = vi.fn()
const pagina = (...items: unknown[]) => ({ items, has_next: false })
HTMLDialogElement.prototype.showModal = function () { this.open = true }
HTMLDialogElement.prototype.close = function () { this.open = false }

beforeEach(() => {
  obter.mockReset().mockResolvedValue(pagina(original))
  gravar.mockReset().mockImplementation(async () => {
    obter.mockResolvedValue(pagina(estorno, { ...original, status: 'ESTORNADO' }))
    return estorno
  })
})
afterEach(cleanup)

function abrir(perfil: Perfil = 'GERENTE') {
  render(
    <AuthContext value={{
      estado: 'autenticado', sessao: { nome: 'maria', perfil }, entrar: async () => {}, sair: async () => {},
      obterToken: () => 't', sessaoExpirada: () => {},
    }}>
      <ApiContext value={{ obter, gravar, executar: vi.fn(), baixar: vi.fn(), remover: vi.fn() }}><LancamentosRecentesPage /></ApiContext>
    </AuthContext>,
  )
}
const acao = () => screen.findByRole('button', { name: /^Estornar entrada de R\$\s150,00, Vendas$/ })
const bloqueiaSaida = () => !window.dispatchEvent(new Event('beforeunload', { cancelable: true }))
async function confirmar(motivo = ' Valor errado ') {
  await userEvent.click(await acao())
  await userEvent.type(screen.getByLabelText('Motivo'), motivo)
  await userEvent.click(screen.getByRole('button', { name: 'Confirmar estorno' }))
}

test('estorna com o motivo, confirma e atualiza a lista', async () => {
  abrir()
  await confirmar()
  const mensagem = await screen.findByText(/Estorno de R\$\s150,00 registrado em 02\/01\/2026/)
  expect(gravar).toHaveBeenCalledExactlyOnceWith(
    '/api/core/v1/transactions/l1/reverse', { reason: 'Valor errado' }, expect.stringMatching(/^[0-9a-f-]{36}$/))
  expect(document.activeElement).toBe(mensagem)
  expect(screen.queryByRole('dialog')).toBeNull()
  expect(await screen.findByText('Estornado')).toBeTruthy()
  // Nem o original estornado nem o próprio estorno podem ser estornados.
  expect(screen.queryByRole('button', { name: /^Estornar/ })).toBeNull()
})

test('o operador não vê a ação', async () => {
  abrir('OPERADOR')
  expect(await screen.findByText('Vendas')).toBeTruthy()
  expect(screen.queryByRole('button', { name: /^Estornar/ })).toBeNull()
})

test('sem motivo não envia', async () => {
  abrir()
  await userEvent.click(await acao())
  await userEvent.type(screen.getByLabelText('Motivo'), '   ')
  await userEvent.click(screen.getByRole('button', { name: 'Confirmar estorno' }))
  expect(screen.getByText('Informe o motivo do estorno.')).toBeTruthy()
  expect(document.activeElement).toBe(screen.getByLabelText('Motivo'))
  expect(gravar).not.toHaveBeenCalled()
})

test('cancelar ou Esc fecha sem estornar e devolve o foco', async () => {
  abrir()
  await userEvent.click(await acao())
  await userEvent.click(screen.getByRole('button', { name: 'Cancelar' }))
  expect(document.activeElement).toBe(await acao())
  await userEvent.click(await acao())
  fireEvent(screen.getByRole('dialog'), new Event('cancel', { cancelable: true }))
  expect(screen.queryByRole('dialog')).toBeNull()
  expect(gravar).not.toHaveBeenCalled()
  expect(obter).toHaveBeenCalledOnce()
})

test('sem resposta, avisa ao sair e reenvia o mesmo motivo com a mesma chave', async () => {
  gravar.mockRejectedValueOnce(new SituacaoNaoConfirmada('k'))
  abrir()
  await confirmar()
  const reenviar = await screen.findByRole('button', { name: 'Reenviar' })
  await waitFor(() => expect(document.activeElement).toBe(reenviar))
  expect(screen.getByLabelText<HTMLInputElement>('Motivo').readOnly).toBe(true)
  expect(bloqueiaSaida()).toBe(true)
  await userEvent.click(reenviar)
  expect(await screen.findByText(/^Estorno de .* registrado em/)).toBeTruthy()
  expect(gravar.mock.calls[1]).toEqual(gravar.mock.calls[0])
  expect(bloqueiaSaida()).toBe(false)
})

test('sem resposta, conferir na lista busca a situação no servidor', async () => {
  gravar.mockRejectedValueOnce(new SituacaoNaoConfirmada('k'))
  abrir()
  await confirmar()
  obter.mockResolvedValue(pagina(estorno, { ...original, status: 'ESTORNADO' }))
  await userEvent.click(await screen.findByRole('button', { name: 'Conferir na lista' }))
  expect(await screen.findByText('Estornado')).toBeTruthy()
  expect(bloqueiaSaida()).toBe(false)
})

test('recusa de acesso no reenvio mantém a situação sem confirmação', async () => {
  gravar.mockRejectedValueOnce(new SituacaoNaoConfirmada('k'))
  gravar.mockRejectedValueOnce(new ProblemaApi(403, 'Negado', 'Sem permissão.'))
  abrir()
  await confirmar()
  await userEvent.click(await screen.findByRole('button', { name: 'Reenviar' }))
  expect(await screen.findByText('Sem permissão.')).toBeTruthy()
  expect(screen.getByRole('button', { name: 'Reenviar' })).toBeTruthy()
})

test('já estornado por outro gerente: mostra a recusa e atualiza a lista ao fechar', async () => {
  gravar.mockRejectedValueOnce(new ProblemaApi(409, 'Estorno recusado', 'O lançamento já foi estornado.'))
  abrir()
  await confirmar()
  expect(await screen.findByText('O lançamento já foi estornado.')).toBeTruthy()
  obter.mockResolvedValue(pagina({ ...original, status: 'ESTORNADO' }))
  await userEvent.click(screen.getByRole('button', { name: 'Cancelar' }))
  expect(await screen.findByText('Estornado')).toBeTruthy()
})
