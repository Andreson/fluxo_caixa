import { cleanup, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { AvisoSenhaRedefinida } from '../../src/auth/AvisoSenhaRedefinida'
import { ApiContext } from '../../src/shared/api/contexto'
import { ServicoIndisponivel } from '../../src/shared/api/httpClient'
import { abrir, clicar, EU, executar, listar, obter, ROTA, SENHA, usuario } from './usuarios.apoio'

beforeEach(() => {
  obter.mockReset()
  executar.mockReset()
})
afterEach(cleanup)

test('reabilita depois de confirmar', async () => {
  listar(EU, usuario({ status: 'DESABILITADO' }))
  executar.mockResolvedValue(usuario({}))
  await abrir()
  await clicar('Reabilitar Maria Silva')
  expect(executar).not.toHaveBeenCalled()
  await clicar('Reabilitar')
  expect(await screen.findByText('Maria Silva foi reabilitado.')).toBeTruthy()
  expect(executar).toHaveBeenCalledExactlyOnceWith(`${ROTA}/u1/enable`)
})

test('gera nova senha depois de confirmar e a mostra uma vez', async () => {
  listar(EU, usuario({}))
  executar.mockResolvedValue(SENHA)
  await abrir()
  await clicar('Gerar nova senha para Maria Silva')
  expect(executar).not.toHaveBeenCalled()
  await clicar('Gerar senha')
  expect(await screen.findByText(SENHA.temporary_password)).toBeTruthy()
  expect(executar).toHaveBeenCalledExactlyOnceWith(`${ROTA}/u1/temporary-password`)
  await clicar('Já anotei, fechar')
  expect(await screen.findByText('Nova senha gerada para Maria Silva.')).toBeTruthy()
  expect(screen.queryByText(SENHA.temporary_password)).toBeNull()
})

test('sem resposta ao gerar a senha, orienta a gerar outra', async () => {
  listar(EU, usuario({}))
  executar.mockRejectedValue(new ServicoIndisponivel())
  await abrir()
  await clicar('Gerar nova senha para Maria Silva')
  await clicar('Gerar senha')
  expect(await screen.findByText(/Gere outra para continuar/)).toBeTruthy()
})

const remover = vi.fn(async () => {})
const abrirAviso = () => render(
  <ApiContext value={{ obter, executar, gravar: vi.fn(), baixar: vi.fn(), remover }}><AvisoSenhaRedefinida /></ApiContext>,
)

test('o aviso diz quem redefiniu a senha e quando, até a confirmação', async () => {
  obter.mockResolvedValue({ reset_by: 'gerente.a', reset_at: '2026-01-02T15:30:00Z' })
  abrirAviso()
  const aviso = await screen.findByRole('dialog', { name: 'Sua senha foi redefinida' })
  expect(aviso.textContent).toMatch(/gerente\.a gerou uma nova senha para você em 02\/01\/2026,? 12:30/)
  await clicar('Entendi')
  expect(remover).toHaveBeenCalledExactlyOnceWith('/api/core/v1/me/password-notice')
  expect(screen.queryByRole('dialog')).toBeNull()
})

test.each([
  ['sem aviso', () => obter.mockResolvedValue(undefined)],
  ['consulta em falha', () => obter.mockRejectedValue(new ServicoIndisponivel())],
])('%s: nada aparece', async (_nome, preparar) => {
  preparar()
  const { container } = abrirAviso()
  await vi.waitFor(() => expect(obter).toHaveBeenCalled())
  await Promise.resolve()
  expect(container.innerHTML).toBe('')
})
