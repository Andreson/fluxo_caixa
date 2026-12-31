import { act, cleanup, fireEvent, render, screen } from '@testing-library/react'
import type { User, UserManager } from 'oidc-client-ts'
import { BrowserRouter } from 'react-router'
import { afterEach, beforeEach, expect, test, vi } from 'vitest'
import { AuthProvider } from '../../src/auth/AuthProvider'
import { useAuth } from '../../src/auth/sessao'

const MINUTO = 60_000
let canais: CanalFalso[] = []

/** Entrega na hora e, como o real, a todos os canais menos o que enviou. */
class CanalFalso {
  onmessage: ((e: MessageEvent) => void) | null = null
  constructor() {
    canais.push(this)
  }
  postMessage(data: unknown) {
    for (const c of canais) if (c !== this) c.onmessage?.({ data } as MessageEvent)
  }
  close() {
    canais = canais.filter((c) => c !== this)
  }
}

beforeEach(() => {
  vi.useFakeTimers()
  vi.stubGlobal('BroadcastChannel', CanalFalso)
  HTMLDialogElement.prototype.showModal = function () { this.open = true }
  HTMLDialogElement.prototype.close = function () { this.open = false }
})
afterEach(() => {
  cleanup()
  vi.useRealTimers()
  vi.unstubAllGlobals()
  sessionStorage.clear()
  canais = []
})

function Tela() {
  const { estado, aviso, sair } = useAuth()
  return <><p data-testid="tela">{estado}|{aviso}</p><button onClick={() => void sair()}>Sair</button></>
}

async function abrir() {
  window.history.replaceState(null, '', '/entrar/retorno?code=c&state=s')
  const oidc = {
    events: {
      addUserLoaded: vi.fn(), removeUserLoaded: vi.fn(),
      addAccessTokenExpired: vi.fn(), removeAccessTokenExpired: vi.fn(),
    },
    signinRedirectCallback: async () =>
      ({ access_token: 't', state: '/', profile: { sub: '1', roles: ['GERENTE'] } }) as unknown as User,
    signoutRedirect: vi.fn(async () => {}),
    removeUser: vi.fn(async () => {}),
  } as unknown as UserManager
  render(<BrowserRouter><AuthProvider oidc={oidc}><Tela /></AuthProvider></BrowserRouter>)
  await act(async () => {})
  expect(tela()).toBe('autenticado|')
  return oidc
}

const tela = () => screen.getByTestId('tela').textContent
const passar = (ms: number) => act(() => vi.advanceTimersByTimeAsync(ms))
const aviso = () => screen.queryByRole('alertdialog')

test('avisa no minuto final e encerra a sessão no provedor aos 30 minutos', async () => {
  const oidc = await abrir()
  await passar(29 * MINUTO - 1_000)
  expect(aviso()).toBeNull()
  await passar(1_000)
  expect(aviso()).toBeTruthy()
  expect(oidc.signoutRedirect).not.toHaveBeenCalled()
  await passar(MINUTO)
  expect(tela()).toBe('anonimo|Sua sessão foi encerrada após 30 minutos sem uso.')
  expect(aviso()).toBeNull()
  expect(oidc.signoutRedirect).toHaveBeenCalledOnce()
  // Sem o indicador, recarregar não retoma a sessão encerrada.
  expect(sessionStorage.getItem('sessao-aberta')).toBeNull()
})

test('usar a página adia o encerramento', async () => {
  await abrir()
  await passar(20 * MINUTO)
  fireEvent.keyDown(document.body, { key: 'a' })
  await passar(20 * MINUTO)
  expect(tela()).toBe('autenticado|')
  expect(aviso()).toBeNull()
})

test('durante o aviso, só o botão continua a sessão', async () => {
  await abrir()
  await passar(29 * MINUTO + 5_000)
  fireEvent.pointerDown(document.body)
  await passar(1_000)
  expect(aviso()).toBeTruthy()
  fireEvent.click(screen.getByRole('button', { name: 'Continuar' }))
  expect(aviso()).toBeNull()
  await passar(20 * MINUTO)
  expect(tela()).toBe('autenticado|')
})

test('encerra ao voltar da suspensão, mesmo que o primeiro sinal seja um clique', async () => {
  await abrir()
  vi.setSystemTime(Date.now() + 60 * MINUTO)
  fireEvent.pointerDown(document.body)
  expect(tela()).toContain('anonimo|')
})

test('o uso em outra aba mantém esta', async () => {
  await abrir()
  await passar(29 * MINUTO + 10_000)
  act(() => new CanalFalso().postMessage({ tipo: 'uso', em: Date.now() }))
  expect(aviso()).toBeNull()
  await passar(20 * MINUTO)
  expect(tela()).toBe('autenticado|')
})

test.each([
  ['sem-uso', 'Sua sessão foi encerrada após 30 minutos sem uso.'],
  ['saida', 'Você saiu em outra aba.'],
])('o fim em outra aba (%s) encerra esta', async (motivo, texto) => {
  const oidc = await abrir()
  act(() => new CanalFalso().postMessage({ tipo: 'fim', motivo }))
  expect(tela()).toBe(`anonimo|${texto}`)
  expect(oidc.removeUser).toHaveBeenCalled()
  expect(oidc.signoutRedirect).not.toHaveBeenCalled()
})

test('sair avisa as outras abas e não conta como falta de uso', async () => {
  const oidc = await abrir()
  const outra = new CanalFalso()
  outra.onmessage = vi.fn()
  fireEvent.click(screen.getByRole('button', { name: 'Sair' }))
  await act(async () => {})
  expect(outra.onmessage).toHaveBeenCalledWith({ data: { tipo: 'fim', motivo: 'saida' } })
  // Continua carregando até o provedor levar a outra página: a entrada automática não pode competir com a saída.
  expect(tela()).toBe('carregando|')
  expect(oidc.signoutRedirect).toHaveBeenCalledOnce()
})
