import { expect, test } from '@playwright/test'
import { entrar, preencher, tabAte } from './apoio'

test('gerente estorna só com o teclado, e a resposta perdida não duplica', async ({ page }) => {
  const descricao = `e2e ${crypto.randomUUID()}`
  const motivo = `motivo ${crypto.randomUUID()}`
  await entrar(page, 'gerente.a')
  await preencher(page, descricao)
  await expect(page.getByText(/registrada em/)).toBeVisible()
  await page.getByRole('link', { name: 'Lançamentos recentes' }).press('Enter')

  const original = page.getByRole('listitem').filter({ hasText: descricao }).filter({ hasNotText: 'Motivo:' })
  const estornar = original.getByRole('button', { name: /^Estornar/ })
  await estornar.press('Enter')
  await page.keyboard.press('Escape')
  await expect(estornar).toBeFocused()
  await page.keyboard.press('Enter')
  await expect(page.getByLabel('Motivo')).toBeFocused()
  await page.keyboard.type(motivo)

  // O servidor grava o estorno, mas a resposta não chega ao navegador.
  await page.route('**/reverse', async (rota) => {
    await rota.fetch()
    await rota.abort()
  }, { times: 1 })
  await page.keyboard.press('Enter')
  await tabAte(page, 'button', 'Reenviar')
  await page.keyboard.press('Enter')

  await expect(page.getByText(/Estorno de R\$\s12,34 registrado em/)).toBeFocused()
  await expect(page.getByText(`Motivo: ${motivo}`)).toHaveCount(1)
  await expect(original.getByText('Estornado')).toBeVisible()
  await expect(original.getByRole('button')).toHaveCount(0)
})

test('operador não vê a ação de estorno', async ({ page }) => {
  await entrar(page, 'operador.a', '/lancamentos')
  await expect(page.getByText(/registrados nos últimos 7 dias/)).toBeVisible()
  await expect(page.getByText('Carregando…')).toHaveCount(0)
  await expect(page.getByRole('button', { name: /^Estornar/ })).toHaveCount(0)
})
