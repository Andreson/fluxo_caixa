import { cleanup, screen, waitFor } from '@testing-library/react'
import { afterEach, beforeEach, expect, test } from 'vitest'
import { ProblemaApi, ServicoIndisponivel } from '../../src/shared/api/httpClient'
import { abrir, botao, clicar, EU, executar, listar, obter, ROTA, usuario } from './usuarios.apoio'

beforeEach(async () => {
  obter.mockReset()
  executar.mockReset().mockResolvedValue(usuario({ status: 'DESABILITADO' }))
  listar(EU, usuario({}))
  await abrir()
  await clicar('Desabilitar Maria Silva')
})
afterEach(cleanup)

test('a confirmação traz o nome; cancelar não muda nada e devolve o foco', async () => {
  expect(screen.getByRole('dialog', { name: 'Desabilitar Maria Silva?' }).textContent).toContain('maria.silva')
  await clicar('Cancelar')
  expect(executar).not.toHaveBeenCalled()
  expect(document.activeElement).toBe(botao('Desabilitar Maria Silva'))
})

test('desabilita e atualiza a lista', async () => {
  listar(EU, usuario({ status: 'DESABILITADO' }))
  await clicar('Desabilitar')
  const mensagem = await screen.findByText('Maria Silva foi desabilitado.')
  expect(executar).toHaveBeenCalledExactlyOnceWith(`${ROTA}/u1/disable`)
  expect(await screen.findByRole('button', { name: 'Reabilitar Maria Silva' })).toBeTruthy()
  await waitFor(() => expect(document.activeElement).toBe(mensagem))
})

test('a recusa é explicada no diálogo', async () => {
  executar.mockRejectedValueOnce(new ProblemaApi(409, 'x', 'A empresa precisa de ao menos um Gerente ativo.'))
  await clicar('Desabilitar')
  expect((await screen.findByRole('alert')).textContent).toBe('A empresa precisa de ao menos um Gerente ativo.')
  await clicar('Conferir na lista')
  expect(obter).toHaveBeenCalledTimes(2)
})

test('sem resposta, orienta a conferir', async () => {
  executar.mockRejectedValueOnce(new ServicoIndisponivel())
  await clicar('Desabilitar')
  expect(await screen.findByText(/Confira na lista se a mudança foi feita/)).toBeTruthy()
})
