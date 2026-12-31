import { expect, test, type Page } from '@playwright/test'
import { entrar, preencher, tabAte } from './apoio'

/** Fechamento de hoje, em centavos. A primeira linha é o dia mais recente. */
async function fechamento(page: Page) {
  const texto = await page.locator('tbody tr').first().locator('.fechamento').innerText()
  const centavos = Number(texto.replace(/\D/g, ''))
  return texto.includes('-') ? -centavos : centavos
}

// Usa a empresa B: os outros testes gravam na A ao mesmo tempo e mudariam o saldo.
test('o lançamento registrado aparece no saldo em até 60 s, só com o teclado', async ({ page }) => {
  test.setTimeout(100_000)
  await entrar(page, 'gerente.b', '/saldo')
  await expect(page.getByText(/^Atualizado até \d\d:\d\d$/)).toBeVisible()
  await expect(page.locator('tbody tr')).toHaveCount(8)
  const antes = await fechamento(page)

  await page.getByRole('link', { name: 'Novo lançamento' }).press('Enter')
  await preencher(page, `e2e ${crypto.randomUUID()}`)
  await expect(page.getByText(/registrada em/)).toBeVisible()

  await page.getByRole('link', { name: 'Saldo diário' }).press('Enter')
  await expect(async () => {
    await tabAte(page, 'button', 'Consultar')
    await page.keyboard.press('Enter')
    await expect(page.getByRole('table')).toBeVisible()
    expect(await fechamento(page)).toBe(antes + 1234)
  }).toPass({ timeout: 60_000, intervals: [2_000] })
})
