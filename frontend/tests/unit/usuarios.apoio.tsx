import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { vi } from 'vitest'
import { AuthContext, type Autenticacao } from '../../src/auth/sessao'
import type { Usuario } from '../../src/features/usuarios/api'
import { UsuariosPage } from '../../src/features/usuarios/UsuariosPage'
import { ApiContext } from '../../src/shared/api/contexto'

export const ROTA = '/api/core/v1/users'
export const SENHA = { temporary_password: 'Abcd2345Efgh6789', expires_at: '2026-01-05T15:00:00Z' }

export const usuario = (parcial: Partial<Usuario>): Usuario => ({
  id: 'u1', name: 'Maria Silva', username: 'maria.silva', email: 'maria@x.com', role: 'OPERADOR', status: 'ATIVO',
  password_change_pending: false, ...parcial,
})
export const EU = usuario({ id: 'g1', name: 'Gerente A', username: 'gerente.a', role: 'GERENTE' })

export const obter = vi.fn()
export const executar = vi.fn()
export const listar = (...items: Usuario[]) => obter.mockResolvedValue({ items, has_next: false })

HTMLDialogElement.prototype.showModal = function () { this.open = true }
HTMLDialogElement.prototype.close = function () { this.open = false }

export async function abrir() {
  const auth = {
    estado: 'autenticado', sessao: { nome: 'gerente.a', perfil: 'GERENTE' },
  } as unknown as Autenticacao
  render(
    <AuthContext value={auth}>
      <ApiContext value={{ obter, executar, gravar: vi.fn(), baixar: vi.fn(), remover: vi.fn() }}>
        <UsuariosPage />
      </ApiContext>
    </AuthContext>,
  )
  await screen.findByRole('button', { name: 'Novo usuário' })
}
export const botao = (nome: string) => screen.getByRole('button', { name: nome })
export const clicar = async (nome: string) => userEvent.click(await screen.findByRole('button', { name: nome }))
