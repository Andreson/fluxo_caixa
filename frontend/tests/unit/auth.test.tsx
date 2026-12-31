import { act, cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { ErrorResponse, type User, type UserManager } from 'oidc-client-ts'
import { StrictMode } from 'react'
import { BrowserRouter } from 'react-router'
import { afterEach, expect, test, vi } from 'vitest'
import { App } from '../../src/app/App'
import { AuthProvider } from '../../src/auth/AuthProvider'
import { ApiContext } from '../../src/shared/api/contexto'

afterEach(() => {
  cleanup()
  sessionStorage.clear()
})
const pendente = () => new Promise<never>(() => {})

function abrir(caminho: string, parcial: Partial<UserManager> = {}) {
  window.history.replaceState(null, '', caminho)
  let expirar = () => {}
  const oidc = {
    events: {
      addUserLoaded: vi.fn(), removeUserLoaded: vi.fn(), removeAccessTokenExpired: vi.fn(),
      addAccessTokenExpired: (f: () => void) => { expirar = f },
    },
    signinRedirect: vi.fn(async () => {}),
    signinRedirectCallback: vi.fn(async () => ({
      access_token: 'token-1', state: '/saldo', profile: { sub: '1', preferred_username: 'maria', roles: ['GERENTE'] },
    }) as unknown as User),
    removeUser: vi.fn(async () => {}),
    ...parcial,
  } as unknown as UserManager
  render(
    <StrictMode>
      <BrowserRouter>
        <AuthProvider oidc={oidc}>
          {/* Estes testes tratam só da sessão: as consultas das telas ficam pendentes. */}
          <ApiContext value={{ obter: pendente, gravar: pendente, executar: pendente, baixar: pendente, remover: pendente }}>
            <App />
          </ApiContext>
        </AuthProvider>
      </BrowserRouter>
    </StrictMode>,
  )
  return { oidc, expirar: () => act(() => expirar()) }
}

test('conclui a entrada uma só vez e abre a tela pedida', async () => {
  const { oidc } = abrir('/entrar/retorno?code=c&state=s')
  expect(await screen.findByRole('heading', { name: 'Relatórios' })).toBeTruthy()
  expect(oidc.signinRedirectCallback).toHaveBeenCalledOnce()
  await userEvent.click(screen.getByRole('link', { name: 'Lançamentos recentes' }))
  expect(oidc.signinRedirect).not.toHaveBeenCalled()
  expect(window.location.search).toBe('')
})

test('sessão expirada volta à entrada com aviso', async () => {
  const { oidc, expirar } = abrir('/entrar/retorno?code=c&state=s')
  await screen.findByRole('heading', { name: 'Relatórios' })
  expirar()
  expect((await screen.findByRole('alert')).textContent).toContain('expirou')
  expect(oidc.removeUser).toHaveBeenCalled()
})

test('falha no retorno permite tentar de novo', async () => {
  abrir('/entrar/retorno?error=x', { signinRedirectCallback: () => Promise.reject(new Error('x')) })
  expect((await screen.findByRole('alert')).textContent).toContain('Não foi possível concluir')
  expect(screen.getByRole('button', { name: 'Entrar de novo' })).toBeTruthy()
})

test('provedor fora do ar é informado', async () => {
  const { oidc } = abrir('/entrar', { signinRedirect: vi.fn(() => Promise.reject(new Error('x'))) })
  expect((await screen.findByRole('alert')).textContent).toContain('indisponível')
  // Sem laço: só tenta de novo quando a pessoa pede.
  expect(oidc.signinRedirect).toHaveBeenCalledOnce()
  await userEvent.click(screen.getByRole('button', { name: 'Entrar de novo' }))
  expect((await screen.findByRole('alert')).textContent).toContain('indisponível')
  expect(oidc.signinRedirect).toHaveBeenCalledTimes(2)
})

test('recarregar retoma a sessão na mesma tela, sem mostrar a entrada nem guardar o token', async () => {
  abrir('/entrar/retorno?code=c&state=s')
  await screen.findByRole('heading', { name: 'Relatórios' })
  expect({ ...sessionStorage }).toEqual({ 'sessao-aberta': '1' })
  cleanup()

  const { oidc } = abrir('/saldo?from=2026-01-01', { signinRedirect: vi.fn(pendente) })
  expect(screen.getByRole('status').textContent).toBe('Carregando…')
  expect(screen.queryByRole('heading', { name: 'Acesse sua empresa' })).toBeNull()
  expect(oidc.signinRedirect).toHaveBeenCalledExactlyOnceWith(
    { prompt: 'none', redirectMethod: 'replace', state: '/saldo?from=2026-01-01' })
})

test('ao recarregar com a sessão do provedor encerrada, pede a entrada e lembra a tela', async () => {
  sessionStorage.setItem('sessao-aberta', '1')
  const erro = new ErrorResponse({ error: 'login_required', userState: '/saldo' })
  const { oidc } = abrir('/entrar/retorno?error=login_required&state=s', { signinRedirectCallback: () => Promise.reject(erro) })
  expect((await screen.findByRole('alert')).textContent).toContain('expirou')
  expect(sessionStorage.length).toBe(0)
  expect(oidc.signinRedirect).not.toHaveBeenCalled()
  await userEvent.click(screen.getByRole('button', { name: 'Entrar de novo' }))
  expect(oidc.signinRedirect).toHaveBeenCalledExactlyOnceWith({ redirectMethod: 'replace', state: '/saldo' })
})

test('ao recarregar com o provedor fora do ar, volta à entrada com aviso', async () => {
  sessionStorage.setItem('sessao-aberta', '1')
  abrir('/saldo', { signinRedirect: () => Promise.reject(new Error('x')) })
  expect((await screen.findByRole('alert')).textContent).toContain('indisponível')
  expect(screen.getByRole('button', { name: 'Entrar de novo' })).toBeTruthy()
})

test('sem sessão anterior, abre o formulário do provedor uma só vez', () => {
  const { oidc } = abrir('/saldo')
  expect(oidc.signinRedirect).toHaveBeenCalledExactlyOnceWith({ redirectMethod: 'replace', state: '/saldo' })
})

test('ao sair, não entra de novo enquanto o provedor encerra a sessão', async () => {
  const { oidc } = abrir('/entrar/retorno?code=c&state=s', { signoutRedirect: vi.fn(pendente) })
  await userEvent.click(await screen.findByRole('button', { name: 'Sair' }))
  expect(oidc.signoutRedirect).toHaveBeenCalledOnce()
  expect(screen.queryByRole('heading', { name: 'Relatórios' })).toBeNull()
  expect(oidc.signinRedirect).not.toHaveBeenCalled()
})

test('se o provedor não encerra a sessão, avisa e não entra de novo', async () => {
  const { oidc } = abrir('/entrar/retorno?code=c&state=s', { signoutRedirect: () => Promise.reject(new Error('x')) })
  await userEvent.click(await screen.findByRole('button', { name: 'Sair' }))
  expect((await screen.findByRole('alert')).textContent).toContain('pode continuar aberta')
  expect(oidc.signinRedirect).not.toHaveBeenCalled()
})
