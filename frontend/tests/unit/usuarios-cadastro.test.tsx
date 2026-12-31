import { cleanup, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { ProblemaApi, ServicoIndisponivel } from '../../src/shared/api/httpClient'
import { abrir, botao, clicar, EU, executar, listar, obter, ROTA, SENHA, usuario } from './usuarios.apoio'

const NOVO = { name: 'Maria Silva', username: 'maria.silva', email: 'maria@x.com' }

beforeEach(async () => {
  obter.mockReset()
  executar.mockReset().mockImplementation(async (_rota: string, corpo: object) => ({ user: usuario(corpo), ...SENHA }))
  listar(EU)
  await abrir()
  await clicar('Novo usuário')
})
afterEach(cleanup)

async function preencher(perfil?: 'Operador' | 'Gerente') {
  await userEvent.type(screen.getByLabelText('Nome'), ` ${NOVO.name} `)
  await userEvent.type(screen.getByLabelText('Nome de usuário'), NOVO.username)
  await userEvent.type(screen.getByLabelText('E-mail'), NOVO.email)
  if (perfil) await userEvent.click(screen.getByLabelText(perfil))
}
const cadastrar = () => clicar('Cadastrar')

test('nenhum perfil vem escolhido, e os campos inválidos são explicados', async () => {
  expect(screen.getAllByRole<HTMLInputElement>('radio').map((r) => r.checked)).toEqual([false, false])
  await userEvent.type(screen.getByLabelText('Nome de usuário'), 'Maria Silva')
  await cadastrar()
  expect(screen.getAllByRole('alert').map((a) => a.textContent)).toEqual([
    'Informe o nome, com 2 caracteres ou mais.', expect.stringContaining('letras minúsculas'),
    'Informe um e-mail válido.', 'Escolha o perfil de acesso.',
  ])
  expect(executar).not.toHaveBeenCalled()
})

test('cadastra o Operador e mostra a senha uma única vez', async () => {
  await preencher('Operador')
  await cadastrar()
  expect(await screen.findByText(SENHA.temporary_password)).toBeTruthy()
  expect(screen.getByText(/Vale até 05\/01\/2026/)).toBeTruthy()
  expect(executar).toHaveBeenCalledExactlyOnceWith(ROTA, { ...NOVO, role: 'OPERADOR' })

  const writeText = vi.fn(async () => {})
  vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText } })
  await clicar('Copiar senha')
  expect(await screen.findByText('Senha copiada.')).toBeTruthy()
  expect(writeText).toHaveBeenCalledWith(SENHA.temporary_password)
  vi.unstubAllGlobals()

  await clicar('Já anotei, fechar')
  const mensagem = await screen.findByText('Maria Silva foi cadastrado como Operador.')
  expect(document.body.innerHTML).not.toContain(SENHA.temporary_password)
  expect(JSON.stringify({ ...sessionStorage, ...localStorage })).not.toContain(SENHA.temporary_password)
  expect(obter).toHaveBeenCalledTimes(2)
  await waitFor(() => expect(document.activeElement).toBe(mensagem))
})

test('criar um Gerente pede confirmação', async () => {
  await preencher('Gerente')
  await cadastrar()
  expect(screen.getByRole('heading', { name: 'Criar um Gerente?' })).toBe(document.activeElement)
  expect(executar).not.toHaveBeenCalled()
  await clicar('Voltar')
  expect(screen.getByLabelText<HTMLInputElement>('E-mail').value).toBe(NOVO.email)
  await cadastrar()
  await clicar('Confirmar cadastro')
  expect(await screen.findByText(SENHA.temporary_password)).toBeTruthy()
  expect(executar).toHaveBeenCalledExactlyOnceWith(ROTA, { ...NOVO, role: 'GERENTE' })
})

test('nome repetido aparece no próprio campo, e o resto é mantido', async () => {
  executar.mockRejectedValueOnce(new ProblemaApi(409, 'x', 'Este nome de usuário já está em uso.', 't', 'username'))
  await preencher('Operador')
  await cadastrar()
  expect(await screen.findByText('Este nome de usuário já está em uso.')).toBeTruthy()
  expect(screen.getByLabelText('Nome de usuário').getAttribute('aria-invalid')).toBe('true')
  expect(screen.getByLabelText<HTMLInputElement>('Nome').value.trim()).toBe(NOVO.name)
})

test('sem resposta, orienta a conferir a lista, que é recarregada', async () => {
  executar.mockRejectedValueOnce(new ServicoIndisponivel())
  await preencher('Operador')
  await cadastrar()
  expect(await screen.findByText(/Confira na lista se o usuário foi criado/)).toBeTruthy()
  listar(EU, usuario({}))
  await userEvent.click(botao('Conferir na lista'))
  expect(await screen.findByText('Maria Silva')).toBeTruthy()
})
