import { cleanup, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router'
import { afterEach, describe, expect, test, vi } from 'vitest'
import { App } from '../../src/app/App'
import { AuthContext, destinoSeguro, perfilDe, type Autenticacao, type Perfil } from '../../src/auth/sessao'
import { ApiContext } from '../../src/shared/api/contexto'

afterEach(cleanup)

const pendente = () => new Promise<never>(() => {})
const semResposta = { obter: pendente, gravar: pendente, executar: pendente, baixar: pendente, remover: pendente }

function abrir(caminho: string, parcial: Partial<Autenticacao> = {}) {
  const auth: Autenticacao = {
    estado: 'anonimo',
    entrar: vi.fn(async () => {}),
    sair: vi.fn(async () => {}),
    obterToken: () => undefined,
    sessaoExpirada: () => {},
    ...parcial,
  }
  render(
    <MemoryRouter initialEntries={[caminho]}>
      <AuthContext value={auth}>
        <ApiContext value={semResposta}><App /></ApiContext>
      </AuthContext>
    </MemoryRouter>,
  )
  return auth
}

const como = (perfil: Perfil | undefined): Partial<Autenticacao> => ({
  estado: 'autenticado',
  sessao: { nome: 'maria', perfil },
})
const titulo = (name: string) => screen.queryByRole('heading', { name })
const links = () => {
  const menu = screen.queryByRole('navigation', { name: 'Principal' })
  return menu ? within(menu).queryAllByRole('link').map((l) => l.textContent) : []
}

describe('sem sessão', () => {
  test.each(['/', '/lancamentos', '/saldo', '/qualquer'])('%s leva à entrada', (caminho) => {
    const auth = abrir(caminho)
    expect(titulo('Acesse sua empresa')).toBeTruthy()
    expect(auth.entrar).toHaveBeenCalledOnce()
    expect(links()).toEqual([])
  })

  test('abre o formulário sem clique e lembra a tela pedida', () => {
    const auth = abrir('/saldo?de=2026-01-01')
    expect(screen.queryByRole('button')).toBeNull()
    expect(auth.entrar).toHaveBeenCalledWith('/saldo?de=2026-01-01')
  })

  test('mostra por que a sessão terminou e espera a pessoa', async () => {
    const auth = abrir('/entrar', { aviso: 'Sua sessão expirou.' })
    expect(screen.getByRole('alert').textContent).toBe('Sua sessão expirou.')
    expect(auth.entrar).not.toHaveBeenCalled()
    await userEvent.click(screen.getByRole('button', { name: 'Entrar de novo' }))
    expect(auth.entrar).toHaveBeenCalledOnce()
  })

  test('não mostra a entrada enquanto a sessão carrega', () => {
    const auth = abrir('/lancamentos', { estado: 'carregando' })
    expect(screen.getByRole('status')).toBeTruthy()
    expect(titulo('Acesse sua empresa')).toBeNull()
    expect(auth.entrar).not.toHaveBeenCalled()
  })
})

describe('operador', () => {
  test('não vê nem abre o saldo', () => {
    abrir('/saldo', como('OPERADOR'))
    expect(links()).toEqual(['Novo lançamento', 'Lançamentos recentes'])
    expect(titulo('Acesso não permitido')).toBeTruthy()
    expect(titulo('Relatórios')).toBeNull()
  })

  test('não abre a gestão de usuários', () => {
    abrir('/usuarios', como('OPERADOR'))
    expect(titulo('Acesso não permitido')).toBeTruthy()
    expect(titulo('Usuários')).toBeNull()
  })

  test.each([
    ['/', 'Novo lançamento'],
    ['/lancamentos', 'Lançamentos recentes'],
  ])('%s abre %s', (caminho, esperado) => {
    abrir(caminho, como('OPERADOR'))
    expect(titulo(esperado)).toBeTruthy()
  })
})

describe('gerente', () => {
  test('vê as quatro telas e abre o saldo pelo menu', async () => {
    abrir('/', como('GERENTE'))
    expect(links()).toEqual(['Novo lançamento', 'Lançamentos recentes', 'Relatórios', 'Usuários'])
    await userEvent.click(screen.getByRole('link', { name: 'Relatórios' }))
    expect(titulo('Relatórios')).toBeTruthy()
  })

  test('sai', async () => {
    const auth = abrir('/', como('GERENTE'))
    await userEvent.click(screen.getByRole('button', { name: 'Sair' }))
    expect(auth.sair).toHaveBeenCalled()
  })
})

test('usuário sem perfil não abre nenhuma tela', () => {
  abrir('/lancamentos', como(undefined))
  expect(links()).toEqual([])
  expect(titulo('Usuário sem perfil')).toBeTruthy()
})

test('perfil vem dos papéis do token', () => {
  expect(perfilDe(['OPERADOR', 'GERENTE'])).toBe('GERENTE')
  expect(perfilDe(['OPERADOR'])).toBe('OPERADOR')
  expect(perfilDe(['outro'])).toBeUndefined()
  expect(perfilDe('GERENTE')).toBeUndefined()
})

test('o destino do login nunca é outro site', () => {
  expect(destinoSeguro('/saldo')).toBe('/saldo')
  for (const externo of ['https://x.com', '//x.com', '/\\x.com', undefined, 1]) {
    expect(destinoSeguro(externo)).toBe('/')
  }
})
