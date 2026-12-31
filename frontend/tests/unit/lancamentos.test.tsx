import { act, cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { App } from '../../src/app/App'
import { AuthContext, type Perfil } from '../../src/auth/sessao'
import { esquecerLancamento, resolverPendencia } from '../../src/features/lancamentos/pendencia'
import { ApiContext } from '../../src/shared/api/contexto'
import { ProblemaApi, ServicoIndisponivel, SituacaoNaoConfirmada } from '../../src/shared/api/httpClient'
import { diasAtras } from '../../src/shared/formato'

const categoria = { id: 'c1', name: 'Vendas', active: true }
const meio = { id: 'm1', code: 'PIX', description: 'Pix' }
const gravado = {
  id: 'l1', type: 'ENTRADA', amount: '150.00', transaction_date: '2026-01-02', category: categoria,
  payment_method: meio, description: null, status: 'LIQUIDADO', reversal_of_id: null, reversal_reason: null,
  created_at: '2026-01-02T12:00:00Z', created_by: 'maria',
}
const obter = vi.fn()
const gravar = vi.fn()
const executar = vi.fn()
const sair = vi.fn(async () => {})
let recentes: unknown

beforeEach(() => {
  recentes = { items: [], has_next: false }
  obter.mockReset().mockImplementation(async (caminho: string) =>
    caminho.endsWith('/categories') ? [categoria] : caminho.endsWith('/payment-methods') ? [meio] : recentes)
  gravar.mockReset().mockResolvedValue(gravado)
  sair.mockClear()
})
afterEach(() => {
  cleanup()
  resolverPendencia()
  esquecerLancamento()
  vi.restoreAllMocks()
})

function abrir(caminho = '/lancamentos/novo', perfil: Perfil = 'OPERADOR') {
  render(
    <MemoryRouter initialEntries={[caminho]}>
      <AuthContext value={{
        estado: 'autenticado', sessao: { nome: 'maria', perfil }, entrar: async () => {}, sair,
        obterToken: () => 't', sessaoExpirada: () => {},
      }}>
        <ApiContext value={{ obter, gravar, executar, baixar: vi.fn() }}><App /></ApiContext>
      </AuthContext>
    </MemoryRouter>,
  )
}

async function preencherEEnviar(valor = '150,00') {
  await userEvent.type(await screen.findByLabelText('Valor (R$)'), valor)
  await userEvent.selectOptions(screen.getByLabelText('Categoria'), 'Vendas')
  await userEvent.selectOptions(screen.getByLabelText('Meio de pagamento'), 'Pix')
  await userEvent.click(screen.getByRole('button', { name: 'Registrar' }))
}
const bloqueiaSaida = () => !window.dispatchEvent(new Event('beforeunload', { cancelable: true }))
const falhar = () => gravar.mockRejectedValueOnce(new SituacaoNaoConfirmada('k'))

test('registra, confirma e deixa pronto para o próximo', async () => {
  abrir()
  await preencherEEnviar()
  expect(await screen.findByText(/Entrada de R\$\s150,00 registrada em 02\/01\/2026/)).toBeTruthy()
  expect(gravar).toHaveBeenCalledExactlyOnceWith('/api/core/v1/transactions', {
    type: 'ENTRADA', amount: '150.00', transaction_date: diasAtras(0), category_id: 'c1', payment_method_id: 'm1',
  }, expect.stringMatching(/^[0-9a-f-]{36}$/))
  const valor = screen.getByLabelText<HTMLInputElement>('Valor (R$)')
  expect(valor.value).toBe('')
  expect(document.activeElement).toBe(valor)
  expect(bloqueiaSaida()).toBe(false)
})

test('dados inválidos não são enviados, e o foco vai ao primeiro erro', async () => {
  abrir()
  await userEvent.type(await screen.findByLabelText('Valor (R$)'), '0')
  await userEvent.click(screen.getByRole('button', { name: 'Registrar' }))
  const valor = screen.getByLabelText('Valor (R$)')
  expect(document.activeElement).toBe(valor)
  expect(document.getElementById(valor.getAttribute('aria-describedby')!)!.textContent).toContain('maior que zero')
  expect(screen.getByText('Escolha uma categoria.')).toBeTruthy()
  expect(gravar).not.toHaveBeenCalled()
})

test('aceita data de até 7 dias atrás e recusa as demais', async () => {
  abrir()
  const mudarData = (data: string) => fireEvent.change(screen.getByLabelText('Data'), { target: { value: data } })
  await screen.findByLabelText('Data')
  mudarData(diasAtras(8))
  await preencherEEnviar()
  expect(screen.getByText('Escolha uma data de hoje até 7 dias atrás.')).toBeTruthy()
  mudarData(diasAtras(-1))
  await userEvent.click(screen.getByRole('button', { name: 'Registrar' }))
  expect(gravar).not.toHaveBeenCalled()
  mudarData(diasAtras(7))
  await userEvent.click(screen.getByRole('button', { name: 'Registrar' }))
  await screen.findByText(/registrada em/)
  expect(gravar.mock.calls[0]![1]).toMatchObject({ transaction_date: diasAtras(7) })
})

test('recusa da API mostra o motivo e mantém os dados', async () => {
  gravar.mockRejectedValueOnce(new ProblemaApi(422, 'Recusado', 'Categoria inativa.'))
  abrir()
  await preencherEEnviar()
  expect(await screen.findByText('Categoria inativa.')).toBeTruthy()
  expect(screen.getByLabelText<HTMLInputElement>('Valor (R$)').value).toBe('150,00')
  expect(bloqueiaSaida()).toBe(false)
})

test('sem confirmação, avisa ao sair e reenvia os mesmos dados com a mesma chave', async () => {
  falhar()
  abrir()
  await preencherEEnviar()
  const reenviar = await screen.findByRole('button', { name: 'Reenviar' })
  await waitFor(() => expect(document.activeElement).toBe(reenviar))
  expect(bloqueiaSaida()).toBe(true)
  await userEvent.click(reenviar)
  expect(await screen.findByText(/registrada em/)).toBeTruthy()
  expect(gravar.mock.calls[1]).toEqual(gravar.mock.calls[0])
  expect(bloqueiaSaida()).toBe(false)
})

test('a pendência continua ao trocar de tela', async () => {
  falhar()
  abrir()
  await preencherEEnviar()
  await userEvent.click(await screen.findByRole('link', { name: 'Conferir lançamentos recentes' }))
  await userEvent.click(screen.getByRole('link', { name: 'Novo lançamento' }))
  await userEvent.click(await screen.findByRole('button', { name: 'Reenviar' }))
  expect(gravar.mock.calls[1]).toEqual(gravar.mock.calls[0])
})

test('a confirmação aparece mesmo se o usuário trocou de tela durante o envio', async () => {
  let responder = (() => {}) as (valor: unknown) => void
  gravar.mockReturnValueOnce(new Promise((r) => { responder = r }))
  abrir()
  await preencherEEnviar()
  await userEvent.click(screen.getByRole('link', { name: 'Lançamentos recentes' }))
  await act(async () => responder(gravado))
  await userEvent.click(screen.getByRole('link', { name: 'Novo lançamento' }))
  expect(await screen.findByText(/registrada em/)).toBeTruthy()
})

test('recusa de acesso no reenvio não descarta a pendência', async () => {
  falhar()
  gravar.mockRejectedValueOnce(new ProblemaApi(403, 'Negado', 'Sem permissão.'))
  abrir()
  await preencherEEnviar()
  await userEvent.click(await screen.findByRole('button', { name: 'Reenviar' }))
  expect(await screen.findByText('Sem permissão.')).toBeTruthy()
  expect(screen.getByRole('button', { name: 'Reenviar' })).toBeTruthy()
})

test('sair com pendência pede confirmação', async () => {
  falhar()
  const confirmar = vi.spyOn(window, 'confirm').mockReturnValue(false)
  abrir()
  await preencherEEnviar()
  await screen.findByRole('button', { name: 'Reenviar' })
  await userEvent.click(screen.getByRole('button', { name: 'Sair' }))
  expect(sair).not.toHaveBeenCalled()
  confirmar.mockReturnValue(true)
  await userEvent.click(screen.getByRole('button', { name: 'Sair' }))
  expect(sair).toHaveBeenCalledOnce()
})

test('depois de perder a sessão, orienta a conferência e não guarda dado do lançamento', async () => {
  falhar()
  abrir()
  await preencherEEnviar()
  await screen.findByRole('button', { name: 'Reenviar' })
  act(esquecerLancamento)
  expect({ ...sessionStorage }).toEqual({ 'lancamento-nao-confirmado': '1' })
  expect(localStorage.length).toBe(0)
  cleanup()

  abrir()
  expect(await screen.findByText(/ficou sem confirmação/)).toBeTruthy()
  expect(screen.queryByRole('button', { name: 'Reenviar' })).toBeNull()
  await userEvent.click(screen.getByRole('button', { name: 'Já conferi' }))
  expect(screen.queryByText(/ficou sem confirmação/)).toBeNull()
  expect(sessionStorage.length).toBe(0)
})

test('resposta que chega depois do fim da sessão não traz os dados de volta', async () => {
  let recusar = (() => {}) as (valor: unknown) => void
  gravar.mockReturnValueOnce(new Promise((_, r) => { recusar = r }))
  abrir()
  await preencherEEnviar()
  act(esquecerLancamento)
  await act(async () => recusar(new SituacaoNaoConfirmada('k')))
  expect(screen.queryByRole('button', { name: 'Reenviar' })).toBeNull()
  expect(await screen.findByText(/ficou sem confirmação/)).toBeTruthy()
})

test('cadastros fora do ar podem ser buscados de novo', async () => {
  obter.mockRejectedValueOnce(new ServicoIndisponivel())
  abrir()
  await userEvent.click(await screen.findByRole('button', { name: 'Tentar de novo' }))
  expect(await screen.findByLabelText('Valor (R$)')).toBeTruthy()
})

test('recentes mostram tipo, situação e, só para o gerente, o autor', async () => {
  recentes = {
    items: [
      { ...gravado, status: 'ESTORNADO', description: 'Balcão' },
      { ...gravado, id: 'l2', type: 'SAIDA', reversal_of_id: 'l1', reversal_reason: 'Valor errado' },
    ],
    has_next: false,
  }
  abrir('/lancamentos', 'GERENTE')
  const itens = (await screen.findAllByRole('listitem')).map((i) => i.textContent)
  expect(itens[0]).toMatch(/Estornado.*Balcão.*maria.*Entrada R\$\s150,00/)
  expect(itens[1]).toMatch(/Estorno.*Motivo: Valor errado.*Saída/)
  cleanup()
  abrir('/lancamentos', 'OPERADOR')
  expect((await screen.findAllByRole('listitem'))[0]!.textContent).not.toContain('maria')
})

test('recentes: lista vazia, falha e páginas', async () => {
  abrir('/lancamentos')
  expect(await screen.findByText('Nenhum lançamento neste período.')).toBeTruthy()
  cleanup()

  recentes = { items: [gravado], has_next: true }
  obter.mockRejectedValueOnce(new ServicoIndisponivel())
  abrir('/lancamentos')
  await userEvent.click(await screen.findByRole('button', { name: 'Tentar de novo' }))
  await userEvent.click(await screen.findByRole('button', { name: 'Mais antigos' }))
  expect(await screen.findByText('Página 2')).toBeTruthy()
  expect(obter).toHaveBeenLastCalledWith('/api/core/v1/transactions', { page: '1', size: '20' })
})
