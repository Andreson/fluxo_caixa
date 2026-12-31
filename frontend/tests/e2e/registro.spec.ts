import { expect, test, type Page } from '@playwright/test'
import { entrar } from './apoio'

/** Percorre com Tab até o campo, como faz quem não usa mouse. */
async function tabAte(page: Page, papel: 'textbox' | 'combobox' | 'button', nome: string) {
  const alvo = page.getByRole(papel, { name: nome })
  for (let i = 0; i < 25; i++) {
    if (await alvo.evaluate((e) => e === document.activeElement)) return
    await page.keyboard.press('Tab')
  }
  throw new Error(`"${nome}" não é alcançado com Tab`)
}

async function preencher(page: Page, descricao: string) {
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

test('registra só com o teclado e vê o lançamento nos recentes', async ({ page }) => {
  const descricao = `e2e ${crypto.randomUUID()}`
  await entrar(page, 'operador.a')
  await preencher(page, descricao)
  await expect(page.getByText(/Entrada de R\$\s12,34 registrada em/)).toBeVisible()
  await page.getByRole('link', { name: 'Lançamentos recentes' }).click()
  await expect(page.getByText(descricao)).toHaveCount(1)
})

test('resposta perdida: reenvia pelo teclado sem duplicar', async ({ page }) => {
  const descricao = `e2e ${crypto.randomUUID()}`
  await entrar(page, 'operador.a')
  // O servidor grava, mas a resposta não chega ao navegador.
  await page.route('**/v1/transactions', async (rota) => {
    await rota.fetch()
    await rota.abort()
  }, { times: 1 })
  await preencher(page, descricao)
  await expect(page.getByRole('button', { name: 'Reenviar' })).toBeFocused()
  await page.keyboard.press('Enter')
  await expect(page.getByText(/registrada em/)).toBeVisible()
  await page.getByRole('link', { name: 'Lançamentos recentes' }).click()
  await expect(page.getByText(descricao)).toHaveCount(1)
})

test('recarregar com pendência avisa e, na volta, orienta a conferência', async ({ page }) => {
  await entrar(page, 'operador.a')
  await page.route('**/v1/transactions', (rota) => rota.abort(), { times: 1 })
  await preencher(page, 'não enviado')
  await expect(page.getByRole('button', { name: 'Reenviar' })).toBeVisible()

  const avisos: string[] = []
  page.on('dialog', (d) => {
    avisos.push(d.type())
    void d.accept()
  })
  await page.reload()
  expect(avisos).toEqual(['beforeunload'])
  // O provedor ainda tem a sessão, então não pede a senha.
  await page.getByRole('button', { name: 'Entrar' }).click()
  await expect(page.getByText(/ficou sem confirmação/)).toBeVisible()
})
