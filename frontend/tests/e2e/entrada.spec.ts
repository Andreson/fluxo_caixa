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

test('recarregar mantém a sessão e a tela', async ({ page }) => {
  await entrar(page, 'gerente.a', '/saldo')
  const historico = await page.evaluate(() => history.length)
  for (let i = 0; i < 2; i++) {
    await page.reload()
    await expect(page.getByRole('heading', { name: 'Relatórios' })).toBeVisible()
    await expect(page).toHaveURL('/saldo')
  }
  expect(await page.evaluate(() => history.length)).toBe(historico)

  // Encerrada no provedor, a sessão não é retomada.
  await page.context().clearCookies()
  await page.reload()
  await expect(page.getByRole('alert')).toContainText('expirou')

  await entrar(page, 'gerente.a')
  await page.getByRole('button', { name: 'Sair' }).click()
  await expect(page.getByRole('button', { name: 'Entrar' })).toBeVisible()
  await page.reload()
  await expect(page.getByRole('button', { name: 'Entrar' })).toBeVisible()
})
