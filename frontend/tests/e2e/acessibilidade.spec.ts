import AxeBuilder from '@axe-core/playwright'
import { expect, test, type Page } from '@playwright/test'
import { entrar } from './apoio'

const NORMAS = ['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa']

async function verificar(page: Page) {
  const { violations } = await new AxeBuilder({ page }).withTags(NORMAS).analyze()
  expect(violations.map((v) => `${v.id}: ${v.nodes.map((n) => n.target).join(' | ')}`)).toEqual([])
  const sobra = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)
  expect(sobra, 'rolagem horizontal da página').toBeLessThanOrEqual(0)
}

for (const width of [360, 1280]) {
  test.describe(`${width} px`, () => {
    test.use({ viewport: { width, height: 800 } })

    test('entrada', async ({ page }) => {
      await page.goto('/entrar')
      await expect(page.getByRole('button', { name: 'Entrar' })).toBeVisible()
      await verificar(page)
    })

    test('novo lançamento, com erros e sem confirmação', async ({ page }) => {
      await entrar(page, 'gerente.a', '/lancamentos/novo')
      await page.getByRole('button', { name: 'Registrar' }).click()
      await expect(page.getByText('Escolha uma categoria.')).toBeVisible()
      await verificar(page)

      await page.route('**/v1/transactions', (rota) => rota.abort())
      await page.getByLabel('Valor (R$)').fill('10')
      await page.getByLabel('Categoria').selectOption({ index: 1 })
      await page.getByLabel('Meio de pagamento').selectOption({ index: 1 })
      await page.getByRole('button', { name: 'Registrar' }).click()
      await expect(page.getByRole('button', { name: 'Reenviar' })).toBeVisible()
      await verificar(page)
    })

    test('lançamentos recentes', async ({ page }) => {
      await entrar(page, 'gerente.a', '/lancamentos')
      await expect(page.getByRole('list', { name: 'Lançamentos recentes' })).toBeVisible()
      await verificar(page)

      await page.getByRole('button', { name: /^Estornar/ }).first().click()
      await page.getByRole('button', { name: 'Confirmar estorno' }).click()
      await expect(page.getByText('Informe o motivo do estorno.')).toBeVisible()
      await verificar(page)

      await page.route('**/reverse', (rota) => rota.abort())
      await page.getByLabel('Motivo').fill('teste')
      await page.getByRole('button', { name: 'Confirmar estorno' }).click()
      await expect(page.getByRole('button', { name: 'Reenviar' })).toBeVisible()
      await verificar(page)
    })

    test('saldo diário', async ({ page }) => {
      await entrar(page, 'gerente.a', '/saldo')
      await expect(page.getByRole('table')).toBeVisible()
      await verificar(page)

      await page.getByLabel('De', { exact: true }).fill('')
      await page.getByRole('button', { name: 'Consultar' }).click()
      await expect(page.getByText('Informe as duas datas.')).toBeVisible()
      await verificar(page)

      await page.route('**/daily-balance**', (rota) => rota.abort())
      await page.reload()
      await page.getByRole('button', { name: 'Entrar' }).click()
      await expect(page.getByRole('button', { name: 'Tentar de novo' })).toBeVisible()
      await verificar(page)
    })
  })
}

test('aviso de inatividade', async ({ page }) => {
  await page.clock.install()
  await entrar(page, 'gerente.a')
  // O token dura 15 min: avança até cada renovação, como em uma página aberta de verdade.
  for (let i = 0; i < 2; i++) {
    const renovado = page.waitForResponse(/openid-connect\/token/)
    await page.clock.fastForward('14:05')
    await (await renovado).finished()
    await expect(page.getByRole('alertdialog')).toHaveCount(0)
  }
  await page.clock.fastForward('01:00')
  await expect(page.getByRole('alertdialog')).toBeVisible()
  await expect(page.getByRole('button', { name: 'Continuar' })).toBeFocused()
  await verificar(page)
})
