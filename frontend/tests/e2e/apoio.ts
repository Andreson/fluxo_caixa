import AxeBuilder from '@axe-core/playwright'
import { expect, type Page } from '@playwright/test'

/** Exige o ambiente local (infra/docker-compose.yml). Usuários: infra/keycloak/README.md. */
export async function entrar(page: Page, usuario: string, caminho = '/') {
  await page.goto(caminho)
  await page.locator('#username').fill(usuario)
  await page.locator('#password').fill(`${usuario}-dev`)
  await page.locator('#kc-login').click()
  await expect(page.getByRole('button', { name: 'Sair' })).toBeVisible()
}

/** Percorre com Tab até o campo, como faz quem não usa mouse. */
export async function tabAte(page: Page, papel: 'textbox' | 'combobox' | 'button', nome: string) {
  const alvo = page.getByRole(papel, { name: nome })
  for (let i = 0; i < 40; i++) {
    if (await alvo.evaluate((e) => e === document.activeElement)) return
    await page.keyboard.press('Tab')
  }
  throw new Error(`"${nome}" não é alcançado com Tab`)
}

export async function preencher(page: Page, descricao: string, categoria = 'Vendas') {
  await expect(page.getByLabel('Valor (R$)')).toBeVisible()
  // Uma categoria recém-criada só aparece depois de a lista recarregar.
  await expect(page.getByRole('option', { name: categoria, exact: true })).toHaveCount(1)
  await tabAte(page, 'textbox', 'Valor (R$)')
  await page.keyboard.type('12,34')
  await tabAte(page, 'combobox', 'Categoria')
  await page.keyboard.type(categoria)
  await tabAte(page, 'combobox', 'Meio de pagamento')
  await page.keyboard.type('Pix')
  await tabAte(page, 'textbox', 'Descrição (opcional)')
  await page.keyboard.type(descricao)
  await tabAte(page, 'button', 'Registrar')
  await page.keyboard.press('Enter')
}

/** Espera o popup de sucesso e o fecha. */
export async function confirmarRegistro(page: Page) {
  const popup = page.getByRole('dialog', { name: 'Lançamento registrado' })
  await expect(popup).toContainText(/R\$\s12,34(Entrada|Saída) registrada em/)
  await popup.getByRole('button', { name: 'OK' }).press('Enter')
  await expect(popup).toHaveCount(0)
}

const NORMAS = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa']

/** WCAG 2.2 AA e nenhuma rolagem horizontal da página. */
export async function verificar(page: Page) {
  const { violations } = await new AxeBuilder({ page }).withTags(NORMAS).analyze()
  expect(violations.map((v) => `${v.id}: ${v.nodes.map((n) => n.target).join(' | ')}`)).toEqual([])
  const sobra = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)
  expect(sobra, 'rolagem horizontal da página').toBeLessThanOrEqual(0)
}
