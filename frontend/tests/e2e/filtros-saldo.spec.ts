import { expect, test, type Page } from '@playwright/test'
import { entrar, preencher, tabAte, verificar } from './apoio'

const haDias = (dias: number) => {
  const hoje = new Intl.DateTimeFormat('en-CA', { timeZone: 'America/Sao_Paulo' }).format(new Date())
  return new Date(Date.parse(hoje) - dias * 86_400_000).toISOString().slice(0, 10)
}

async function causas(page: Page) {
  await expect(page.getByRole('table')).toBeVisible()
  return page.locator('details li').count()
}

async function consultar(page: Page) {
  await tabAte(page, 'button', 'Consultar')
  await page.keyboard.press('Enter')
}

test('retroativo avisa o saldo alterado; filtros e agrupamento funcionam só com o teclado', async ({ page }) => {
  test.setTimeout(100_000)
  await page.setViewportSize({ width: 360, height: 800 })
  await entrar(page, 'gerente.a', '/saldo')
  const antes = await causas(page)

  await page.getByRole('link', { name: 'Novo lançamento' }).press('Enter')
  await page.getByLabel('Data').fill(haDias(3))
  await preencher(page, `e2e ${crypto.randomUUID()}`)
  await expect(page.getByText(/registrada em/)).toBeVisible()

  await page.getByRole('link', { name: 'Saldo diário' }).press('Enter')
  await expect(async () => {
    await consultar(page)
    expect(await causas(page)).toBeGreaterThan(antes)
  }).toPass({ timeout: 60_000, intervals: [2_000] })
  await page.locator('summary').press('Enter')
  await expect(page.locator('details li').first()).toBeVisible()
  await verificar(page)

  await tabAte(page, 'combobox', 'Agrupar por')
  await page.keyboard.type('Mês')
  await tabAte(page, 'combobox', 'Tipo')
  await page.keyboard.type('Entradas')
  await tabAte(page, 'combobox', 'Categoria')
  await page.keyboard.type('Vendas')
  await consultar(page)
  await expect(page.getByRole('columnheader', { name: 'Resultado' })).toBeVisible()
  await expect(page.getByRole('columnheader', { name: 'Fechamento' })).toHaveCount(0)
  await expect(page.getByRole('columnheader', { name: 'Período' })).toBeVisible()
  await verificar(page)
})
