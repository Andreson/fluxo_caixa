import { act, cleanup, render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import type { User, UserManager } from 'oidc-client-ts'
import { StrictMode } from 'react'
import { BrowserRouter } from 'react-router'
import { afterEach, expect, test, vi } from 'vitest'
import { App } from '../../src/app/App'
import { AuthProvider } from '../../src/auth/AuthProvider'
import { ApiContext } from '../../src/shared/api/contexto'

afterEach(cleanup)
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
          <ApiContext value={{ obter: pendente, gravar: pendente, executar: pendente, baixar: pendente }}>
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
  expect(await screen.findByRole('heading', { name: 'Saldo diário' })).toBeTruthy()
  expect(oidc.signinRedirectCallback).toHaveBeenCalledOnce()
  expect(window.location.search).toBe('')
})

test('sessão expirada volta à entrada com aviso', async () => {
  const { oidc, expirar } = abrir('/entrar/retorno?code=c&state=s')
  await screen.findByRole('heading', { name: 'Saldo diário' })
  expirar()
  expect((await screen.findByRole('alert')).textContent).toContain('expirou')
  expect(oidc.removeUser).toHaveBeenCalled()
})

test('falha no retorno permite tentar de novo', async () => {
  abrir('/entrar/retorno?error=x', { signinRedirectCallback: () => Promise.reject(new Error('x')) })
  expect((await screen.findByRole('alert')).textContent).toContain('Não foi possível concluir')
  expect(screen.getByRole('button', { name: 'Entrar' })).toBeTruthy()
})

test('provedor fora do ar é informado', async () => {
  abrir('/entrar', { signinRedirect: () => Promise.reject(new Error('x')) })
  await userEvent.click(screen.getByRole('button', { name: 'Entrar' }))
  expect((await screen.findByRole('alert')).textContent).toContain('indisponível')
})
