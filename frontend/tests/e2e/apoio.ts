import { expect, type Page } from '@playwright/test'

/** Exige o ambiente local (infra/docker-compose.yml). Usuários: infra/keycloak/README.md. */
export async function entrar(page: Page, usuario: string, caminho = '/') {
  await page.goto(caminho)
  await page.getByRole('button', { name: 'Entrar' }).click()
  await page.locator('#username').fill(usuario)
  await page.locator('#password').fill(`${usuario}-dev`)
  await page.locator('#kc-login').click()
  await expect(page.getByRole('button', { name: 'Sair' })).toBeVisible()
}
