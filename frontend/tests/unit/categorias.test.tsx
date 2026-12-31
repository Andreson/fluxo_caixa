import { cleanup, render, screen, waitFor, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { NovoLancamentoPage } from '../../src/features/lancamentos/NovoLancamentoPage'
import { ApiContext } from '../../src/shared/api/contexto'
import { ProblemaApi, ServicoIndisponivel, type HttpClient } from '../../src/shared/api/httpClient'

const ROTA = '/api/core/v1/categories'
let banco: { id: string; name: string; active: boolean }[]
const listar = vi.fn()
const executar = vi.fn()
const obter = async (caminho: string, parametros?: { active?: string }) =>
  caminho === ROTA ? listar(parametros) : [{ id: 'm1', code: 'PIX', description: 'Pix' }]
HTMLDialogElement.prototype.showModal = function () { this.open = true }
HTMLDialogElement.prototype.close = function () { this.open = false }

beforeEach(() => {
  banco = [{ id: 'c2', name: 'Fretes', active: false }, { id: 'c1', name: 'Vendas', active: true }]
  listar.mockReset().mockImplementation(async (p?: { active?: string }) => banco.filter((c) => c.active || !p?.active))
  executar.mockReset().mockImplementation(async (caminho: string, corpo?: { name: string }) => {
    if (corpo) banco = [...banco, { id: 'c3', name: corpo.name, active: true }]
    else banco = banco.map((c) => (caminho.includes(c.id) ? { ...c, active: false } : c))
  })
})
afterEach(cleanup)

async function abrir() {
  render(
    <MemoryRouter>
      <ApiContext value={{ obter: obter as HttpClient['obter'], executar, gravar: vi.fn(), baixar: vi.fn(), remover: vi.fn() }}>
        <NovoLancamentoPage />
      </ApiContext>
    </MemoryRouter>,
  )
  await userEvent.type(await screen.findByLabelText('Valor (R$)'), '10')
  await userEvent.click(screen.getByRole('button', { name: 'Gerenciar categorias' }))
  await screen.findByRole('list', { name: 'Categorias cadastradas' })
}
const botao = (nome: string) => screen.getByRole('button', { name: nome })
const opcoes = () => within(screen.getByLabelText('Categoria')).getAllByRole('option').map((o) => o.textContent)
async function criar(nome: string) {
  await userEvent.type(screen.getByLabelText('Nova categoria'), nome)
  await userEvent.click(botao('Criar'))
}

test('cria, oferece no formulário e mantém o que já foi digitado', async () => {
  await abrir()
  await criar(' Marketing ')
  expect(await screen.findByText('Categoria Marketing criada.')).toBeTruthy()
  expect(executar).toHaveBeenCalledExactlyOnceWith(ROTA, { name: 'Marketing' })
  expect(screen.getByLabelText<HTMLInputElement>('Nova categoria').value).toBe('')
  await userEvent.click(botao('Fechar'))
  expect(opcoes()).toEqual(['Escolha', 'Vendas', 'Marketing'])
  expect(screen.getByLabelText<HTMLInputElement>('Valor (R$)').value).toBe('10')
  expect(document.activeElement).toBe(botao('Gerenciar categorias'))
})

test('inativa só depois de confirmar e tira a opção do formulário', async () => {
  await abrir()
  // A inativa aparece depois das ativas e sem ação.
  expect(screen.getAllByRole('listitem').map((i) => i.querySelector('span')?.textContent)).toEqual(['Vendas', 'FretesInativa'])
  expect(screen.getByText('Fretes').textContent).toContain('Inativa')
  expect(screen.queryByRole('button', { name: 'Inativar Fretes' })).toBeNull()

  await userEvent.click(botao('Inativar Vendas'))
  expect(document.activeElement).toBe(botao('Confirmar inativação'))
  await userEvent.click(botao('Voltar'))
  expect(document.activeElement).toBe(botao('Inativar Vendas'))
  expect(executar).not.toHaveBeenCalled()

  await userEvent.click(botao('Inativar Vendas'))
  await userEvent.click(botao('Confirmar inativação'))
  expect(await screen.findByText('Categoria Vendas inativada.')).toBeTruthy()
  expect(executar).toHaveBeenCalledExactlyOnceWith(`${ROTA}/c1/deactivate`)
  await waitFor(() => expect(document.activeElement).toBe(screen.getByRole('heading', { name: 'Categorias' })))
  expect(opcoes()).toEqual(['Escolha'])
})

test('nome vazio não é enviado; nome repetido mostra a recusa e mantém o texto', async () => {
  await abrir()
  await userEvent.click(botao('Criar'))
  expect(screen.getByText('Informe o nome da categoria.')).toBeTruthy()
  expect(executar).not.toHaveBeenCalled()
  executar.mockRejectedValueOnce(new ProblemaApi(409, 'Nome em uso', 'Já existe uma categoria com esse nome.'))
  await criar('vendas')
  expect(await screen.findByText('Já existe uma categoria com esse nome.')).toBeTruthy()
  expect(screen.getByLabelText<HTMLInputElement>('Nova categoria').value).toBe('vendas')
})

test('resposta perdida orienta a conferir, com a lista atualizada', async () => {
  await abrir()
  executar.mockImplementationOnce(async () => {
    banco = [...banco, { id: 'c3', name: 'Marketing', active: true }]
    throw new ServicoIndisponivel()
  })
  await criar('Marketing')
  expect(await screen.findByText(/Confira na lista/)).toBeTruthy()
  expect(await screen.findByRole('button', { name: 'Inativar Marketing' })).toBeTruthy()
})
