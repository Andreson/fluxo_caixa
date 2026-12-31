import { expect, test, type Page } from '@playwright/test'

// Exige o ambiente local (infra/docker-compose.yml). Usuários: infra/keycloak/README.md.
async function entrar(page: Page, usuario: string, caminho = '/') {
  await page.goto(caminho)
  await page.getByRole('button', { name: 'Entrar' }).click()
  await page.locator('#username').fill(usuario)
  await page.locator('#password').fill(`${usuario}-dev`)
  await page.locator('#kc-login').click()
}

test('gerente entra, volta à tela pedida e sai', async ({ page }) => {
  await entrar(page, 'gerente.a', '/saldo')
  await expect(page.getByRole('heading', { name: 'Saldo diário' })).toBeVisible()
  await expect(page).toHaveURL('/saldo')

  const guardado = await page.evaluate(() => JSON.stringify({ ...localStorage, ...sessionStorage }))
  expect(guardado).not.toContain('access_token')

  await page.getByRole('button', { name: 'Sair' }).click()
  await expect(page.getByRole('button', { name: 'Entrar' })).toBeVisible()
})

test('operador não vê nem abre o saldo', async ({ page }) => {
  await entrar(page, 'operador.a', '/saldo')
  await expect(page.getByRole('heading', { name: 'Acesso não permitido' })).toBeVisible()
  await expect(page.getByRole('link', { name: 'Saldo diário' })).toHaveCount(0)
})
