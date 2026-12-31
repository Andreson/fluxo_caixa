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

/** Percorre com Tab até o campo, como faz quem não usa mouse. */
export async function tabAte(page: Page, papel: 'textbox' | 'combobox' | 'button', nome: string) {
  const alvo = page.getByRole(papel, { name: nome })
  for (let i = 0; i < 25; i++) {
    if (await alvo.evaluate((e) => e === document.activeElement)) return
    await page.keyboard.press('Tab')
  }
  throw new Error(`"${nome}" não é alcançado com Tab`)
}

export async function preencher(page: Page, descricao: string) {
  await expect(page.getByLabel('Valor (R$)')).toBeVisible()
  await tabAte(page, 'textbox', 'Valor (R$)')
  await page.keyboard.type('12,34')
  await tabAte(page, 'combobox', 'Categoria')
  await page.keyboard.type('Vendas')
  await tabAte(page, 'combobox', 'Meio de pagamento')
  await page.keyboard.type('Pix')
  await tabAte(page, 'textbox', 'Descrição (opcional)')
  await page.keyboard.type(descricao)
  await tabAte(page, 'button', 'Registrar')
  await page.keyboard.press('Enter')
}
