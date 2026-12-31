import { expect, test } from '@playwright/test'
import { entrar } from './apoio'

test('gerente entra, volta à tela pedida e sai', async ({ page }) => {
  await entrar(page, 'gerente.a', '/saldo')
  await expect(page.getByRole('heading', { name: 'Relatórios' })).toBeVisible()
  await expect(page).toHaveURL('/saldo')

  const guardado = await page.evaluate(() => JSON.stringify({ ...localStorage, ...sessionStorage }))
  expect(guardado).not.toContain('access_token')

  await page.getByRole('button', { name: 'Sair' }).click()
  await expect(page.getByRole('button', { name: 'Entrar' })).toBeVisible()
})

test('operador não vê nem abre o saldo', async ({ page }) => {
  await entrar(page, 'operador.a', '/saldo')
  await expect(page.getByRole('heading', { name: 'Acesso não permitido' })).toBeVisible()
  await expect(page.getByRole('link', { name: 'Relatórios' })).toHaveCount(0)
})
