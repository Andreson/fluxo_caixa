import { describe, expect, test, vi } from 'vitest'
import {
  criarHttpClient, ProblemaApi, ServicoIndisponivel, SituacaoNaoConfirmada,
} from '../../src/shared/api/httpClient'

function cliente(responder: () => Promise<Response>, tempoLimiteMs?: number) {
  const buscar = vi.fn<typeof fetch>(responder)
  const aoPerderSessao = vi.fn()
  return {
    buscar,
    aoPerderSessao,
    http: criarHttpClient({ obterToken: () => 'token-1', aoPerderSessao, buscar, tempoLimiteMs }),
  }
}
const json = (corpo: unknown, status = 200) => async () => new Response(JSON.stringify(corpo), { status })
const erroDe = (p: Promise<unknown>) => p.then(() => { throw new Error('deveria falhar') }, (e: unknown) => e)

test('envia o token, ignora parâmetros vazios e não usa cache', async () => {
  const { http, buscar } = cliente(json({ ok: true }))
  expect(await http.obter('/api/x', { a: '1 2', b: '', c: undefined })).toEqual({ ok: true })
  const [url, opcoes] = buscar.mock.calls[0]!
  expect(url).toBe('/api/x?a=1+2')
  expect(new Headers(opcoes?.headers).get('Authorization')).toBe('Bearer token-1')
  expect(opcoes?.cache).toBe('no-store')
})

test('a gravação leva a chave de idempotência recebida', async () => {
  const { http, buscar } = cliente(json({ id: '1' }, 201))
  await http.gravar('/api/x', { valor: '10.00' }, 'chave-1')
  const opcoes = buscar.mock.calls[0]![1]
  expect(new Headers(opcoes?.headers).get('Idempotency-Key')).toBe('chave-1')
  expect(opcoes?.body).toBe('{"valor":"10.00"}')
})

test('executar aceita resposta vazia e, sem resposta, fica indisponível', async () => {
  const { http, buscar } = cliente(async () => new Response(null, { status: 204 }))
  expect(await http.executar('/api/x')).toBeUndefined()
  expect(buscar.mock.calls[0]![1]).toMatchObject({ method: 'POST' })
  expect(await erroDe(cliente(json({}, 503)).http.executar('/api/x', {}))).toBeInstanceOf(ServicoIndisponivel)
})

test('baixa o arquivo com o token e lê o erro em JSON', async () => {
  const { http, buscar } = cliente(async () => new Response('a;b'))
  expect(await (await http.baixar('/api/x')).text()).toBe('a;b')
  const cabecalhos = new Headers(buscar.mock.calls[0]![1]?.headers)
  expect(cabecalhos.get('Accept')).toContain('text/csv')
  expect(cabecalhos.get('Authorization')).toBe('Bearer token-1')
  expect(await erroDe(cliente(json({ detail: 'Vencido.' }, 410)).http.baixar('/api/x')))
    .toMatchObject({ status: 410, detalhe: 'Vencido.' })
})

test('converte o erro RFC 7807', async () => {
  const { http } = cliente(json({ type: 't', title: 'Regra violada', detail: 'Data futura.' }, 422))
  expect(await erroDe(http.gravar('/api/x', {}, 'c'))).toMatchObject({
    name: 'ProblemaApi', status: 422, titulo: 'Regra violada', detalhe: 'Data futura.', tipo: 't',
  })
})

test('o conflito informa o campo recusado', async () => {
  const { http } = cliente(json({ title: 'Conflito', detail: 'Já em uso.', field: 'email' }, 409))
  expect(await erroDe(http.executar('/api/x', {}))).toMatchObject({ status: 409, campo: 'email' })
})

test('remover usa DELETE e aceita resposta vazia', async () => {
  const buscar = vi.fn<typeof fetch>(async () => new Response(null, { status: 204 }))
  const http = criarHttpClient({ obterToken: () => 't', aoPerderSessao: () => {}, buscar })
  await expect(http.remover('/api/x')).resolves.toBeUndefined()
  expect(buscar.mock.calls[0]?.[1]?.method).toBe('DELETE')
})

test('erro sem corpo RFC 7807 ainda tem mensagem', async () => {
  const { http } = cliente(async () => new Response('<html>', { status: 404 }))
  const erro = await erroDe(http.obter('/api/x'))
  expect(erro).toBeInstanceOf(ProblemaApi)
  expect((erro as ProblemaApi).detalhe).not.toBe('')
})

test('401 encerra a sessão; 403 não', async () => {
  const recusado = cliente(json({}, 401))
  await erroDe(recusado.http.obter('/api/x'))
  expect(recusado.aoPerderSessao).toHaveBeenCalledOnce()
  const negado = cliente(json({}, 403))
  await erroDe(negado.http.obter('/api/x'))
  expect(negado.aoPerderSessao).not.toHaveBeenCalled()
})

describe('sem resposta conclusiva', () => {
  const falhas: [string, () => Promise<Response>][] = [
    ['rede fora', () => Promise.reject(new TypeError('Failed to fetch'))],
    ['erro do servidor', json({}, 500)],
    ['erro do proxy', async () => new Response('<html>', { status: 502 })],
    ['resposta cortada', async () => new Response('{"id":', { status: 201 })],
  ]

  test.each(falhas)('%s: gravação fica não confirmada, com a mesma chave', async (_nome, falha) => {
    const erro = await erroDe(cliente(falha).http.gravar('/api/x', {}, 'chave-1'))
    expect(erro).toBeInstanceOf(SituacaoNaoConfirmada)
    expect((erro as SituacaoNaoConfirmada).chaveIdempotencia).toBe('chave-1')
  })

  test.each(falhas)('%s: consulta fica indisponível', async (_nome, falha) => {
    expect(await erroDe(cliente(falha).http.obter('/api/x'))).toBeInstanceOf(ServicoIndisponivel)
  })

  test('tempo esgotado', async () => {
    const buscar: typeof fetch = (_url, opcoes) =>
      new Promise((_ok, falhar) => opcoes?.signal?.addEventListener('abort', () => falhar(new Error('abort'))))
    const http = criarHttpClient({ obterToken: () => undefined, aoPerderSessao: () => {}, buscar, tempoLimiteMs: 10 })
    expect(await erroDe(http.gravar('/api/x', {}, 'c'))).toBeInstanceOf(SituacaoNaoConfirmada)
  })
})
