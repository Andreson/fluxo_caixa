import { cleanup, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, test } from 'vitest'
import { ServicoIndisponivel } from '../../src/shared/api/httpClient'
import { abrir, clicar, EU, executar, listar, obter, ROTA, usuario } from './usuarios.apoio'

beforeEach(() => {
  obter.mockReset()
  executar.mockReset()
})
afterEach(cleanup)

test('mostra os dados, a situação e nenhuma ação para o próprio usuário', async () => {
  listar(EU, usuario({}), usuario({ id: 'u2', name: 'José', username: 'jose', status: 'DESABILITADO' }),
    usuario({ id: 'u3', name: 'Ana', username: 'ana', password_change_pending: true }))
  await abrir()
  const [eu, maria, jose, ana] = await screen.findAllByRole('listitem')
  expect(eu?.textContent).toContain('Você')
  expect(within(eu!).queryAllByRole('button')).toEqual([])
  expect(maria?.textContent).toContain('Operador · maria.silva')
  expect(maria?.textContent).toContain('maria@x.com')
  expect(within(maria!).getAllByRole('button').map((b) => b.textContent)).toEqual(['Gerar nova senha', 'Desabilitar'])
  expect(jose?.textContent).toContain('Desabilitado')
  expect(within(jose!).getAllByRole('button').map((b) => b.textContent)).toEqual(['Reabilitar'])
  expect(ana?.textContent).toContain('Falta criar a senha')
})

test('lista vazia', async () => {
  listar()
  await abrir()
  expect(await screen.findByText('Nenhum usuário nesta situação.')).toBeTruthy()
})

test('falha mostra o erro e permite tentar de novo', async () => {
  obter.mockRejectedValueOnce(new ServicoIndisponivel())
  await abrir()
  expect(await screen.findByText(/Serviço indisponível/)).toBeTruthy()
  listar(usuario({}))
  await clicar('Tentar de novo')
  expect(await screen.findByText('Maria Silva')).toBeTruthy()
})

test('avança de página, e o filtro volta à primeira', async () => {
  obter.mockResolvedValue({ items: [usuario({})], has_next: true })
  await abrir()
  await clicar('Próxima')
  expect(await screen.findByText('Página 2')).toBeTruthy()
  expect(obter).toHaveBeenLastCalledWith(ROTA, { page: '1', status: '' })
  await userEvent.selectOptions(screen.getByLabelText('Situação'), 'Desabilitados')
  expect(await screen.findByText('Página 1')).toBeTruthy()
  expect(obter).toHaveBeenLastCalledWith(ROTA, { page: '0', status: 'DESABILITADO' })
})
