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

// O jsdom não implementa o diálogo.
HTMLDialogElement.prototype.showModal = function () { this.open = true }
HTMLDialogElement.prototype.close = function () { this.open = false }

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
    caminho.endsWith('/categories') ? [categoria] : caminho.endsWith('/payment-methods') ? [meio]
      : caminho.endsWith('/password-notice') ? undefined : recentes)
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
        <ApiContext value={{ obter, gravar, executar, baixar: vi.fn(), remover: vi.fn() }}><App /></ApiContext>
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
  const popup = await screen.findByRole('dialog', { name: 'Lançamento registrado' })
  expect(popup.textContent).toMatch(/R\$\s150,00Entrada registrada em 02\/01\/2026Vendas · Pix/)
  expect(gravar).toHaveBeenCalledExactlyOnceWith('/api/core/v1/transactions', {
    type: 'ENTRADA', amount: '150.00', transaction_date: diasAtras(0), category_id: 'c1', payment_method_id: 'm1',
  }, expect.stringMatching(/^[0-9a-f-]{36}$/))
  const valor = screen.getByLabelText<HTMLInputElement>('Valor (R$)')
  expect(valor.value).toBe('')
  expect(document.activeElement).not.toBe(valor)
  await userEvent.click(screen.getByRole('button', { name: 'OK' }))
  expect(screen.queryByRole('dialog')).toBeNull()
  expect(bloqueiaSaida()).toBe(false)
})

test('dados inválidos não são enviados, e o foco não muda', async () => {
  abrir()
  await userEvent.type(await screen.findByLabelText('Valor (R$)'), '0')
  await userEvent.click(screen.getByRole('button', { name: 'Registrar' }))
  const valor = screen.getByLabelText('Valor (R$)')
  expect(document.activeElement).toBe(screen.getByRole('button', { name: 'Registrar' }))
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
  expect((await screen.findByRole('dialog', { name: 'Lançamento não registrado' })).textContent).toContain('Categoria inativa.')
  await userEvent.click(screen.getByRole('button', { name: 'OK' }))
  expect(screen.getByLabelText<HTMLInputElement>('Valor (R$)').value).toBe('150,00')
  expect(bloqueiaSaida()).toBe(false)
})

test('sem confirmação, avisa ao sair e reenvia os mesmos dados com a mesma chave', async () => {
  falhar()
  abrir()
  await preencherEEnviar()
  await screen.findByRole('button', { name: 'Reenviar' })
  // Fechar o popup não perde a pendência, e registrar de novo volta a mostrá-la.
  await userEvent.click(screen.getByRole('button', { name: 'Fechar' }))
  expect(screen.queryByRole('dialog')).toBeNull()
  expect(screen.getByLabelText<HTMLInputElement>('Valor (R$)').matches(':disabled')).toBe(false)
  await userEvent.click(screen.getByRole('button', { name: 'Registrar' }))
  expect(screen.getByRole('dialog', { name: 'Situação não confirmada' })).toBeTruthy()
  expect(gravar).toHaveBeenCalledTimes(1)
  expect(bloqueiaSaida()).toBe(true)
  await userEvent.click(screen.getByRole('button', { name: 'Reenviar' }))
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
      { ...gravado, id: 'l2', created_at: '2026-01-05T12:00:00Z', type: 'SAIDA', reversal_of_id: 'l1', reversal_reason: 'Valor errado' },
    ],
    has_next: false,
  }
  abrir('/lancamentos', 'GERENTE')
  const itens = (await screen.findAllByRole('listitem')).map((i) => i.textContent)
  expect(itens[0]).toMatch(/Estornado.*Balcão.*maria.*Entrada R\$\s150,00/)
  expect(itens[1]).toMatch(/Estorno.*Motivo: Valor errado.*Saída/)
  expect(itens[0]).toContain('registrado às 09:00')
  expect(itens[1]).toContain('02/01/2026 maria registrado em 05/01, 09:00')
  cleanup()
  abrir('/lancamentos', 'OPERADOR')
  expect((await screen.findAllByRole('listitem'))[0]!.textContent).not.toContain('maria')
})

test('recentes: lista vazia, falha e páginas', async () => {
  abrir('/lancamentos')
  expect(await screen.findByText('Nenhum lançamento neste período.')).toBeTruthy()
  cleanup()

  recentes = { items: [gravado], has_next: true }
  const responder = obter.getMockImplementation()!
  obter.mockImplementation(async (caminho: string) => {
    if (caminho.endsWith('/transactions')) throw new ServicoIndisponivel()
    return responder(caminho)
  })
  abrir('/lancamentos')
  const repetir = await screen.findByRole('button', { name: 'Tentar de novo' })
  obter.mockImplementation(responder)
  await userEvent.click(repetir)
  await userEvent.click(await screen.findByRole('button', { name: 'Mais antigos' }))
  expect(await screen.findByText('Página 2')).toBeTruthy()
  // Tela de 768 px: cabem 10 cartões de 60 px, com 6 px entre eles e 80 px para a paginação.
  expect(obter).toHaveBeenLastCalledWith('/api/core/v1/transactions', { page: '1', size: '10' })
})

test('recentes buscam só o que cabe, sem perder o trecho ao mudar o tamanho da tela', async () => {
  const altura = window.innerHeight
  const buscas = () => obter.mock.calls.filter(([c]) => c.endsWith('/transactions')).map(([, q]) => q)
  const redimensionar = (px: number) => act(() => {
    window.innerHeight = px
    window.dispatchEvent(new Event('resize'))
  })
  try {
    recentes = { items: [gravado], has_next: true }
    abrir('/lancamentos', 'GERENTE')
    await userEvent.click(await screen.findByRole('button', { name: 'Mais antigos' }))
    await screen.findByText('Página 2')
    redimensionar(410)
    expect(await screen.findByText('Página 3')).toBeTruthy()
    expect(buscas().at(-1)).toEqual({ page: '2', size: '5' })

    // Tela muito baixa: nunca menos de 3, e a página rola.
    redimensionar(100)
    await waitFor(() => expect(buscas().at(-1)).toEqual({ page: '3', size: '3' }))

    // O teclado do celular encolhe a tela com o diálogo aberto; a lista não pode ser refeita.
    await userEvent.click(await screen.findByRole('button', { name: /^Estornar/ }))
    const antes = buscas().length
    redimensionar(410)
    await new Promise((r) => setTimeout(r, 300))
    expect(buscas()).toHaveLength(antes)
  } finally {
    window.innerHeight = altura
  }
})

test('texto que não cabe no cartão pode ser aberto', async () => {
  const largura = vi.spyOn(Element.prototype, 'scrollWidth', 'get').mockReturnValue(500)
  recentes = { items: [{ ...gravado, description: 'Texto longo' }], has_next: false }
  abrir('/lancamentos')
  const botao = await screen.findByRole('button', { name: /^Mais detalhes de Vendas/ })
  expect(botao.getAttribute('aria-expanded')).toBe('false')
  await userEvent.click(botao)
  expect(screen.getByRole('button', { name: /^Menos detalhes/ }).getAttribute('aria-expanded')).toBe('true')
  largura.mockRestore()
})
