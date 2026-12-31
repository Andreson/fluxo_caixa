import { expect, test } from '@playwright/test'
import { entrar, preencher, tabAte } from './apoio'

test('operador cria, usa e inativa uma categoria só com o teclado', async ({ page }) => {
  const nome = `Zz ${crypto.randomUUID().slice(0, 8)}`
  const descricao = `e2e ${crypto.randomUUID()}`
  await entrar(page, 'operador.a')
  const gerenciar = page.getByRole('button', { name: 'Gerenciar categorias' })

  await gerenciar.press('Enter')
  await expect(page.getByLabel('Nova categoria')).toBeFocused()
  await page.keyboard.type(nome)
  await page.keyboard.press('Enter')
  await expect(page.getByText(`Categoria ${nome} criada.`)).toBeVisible()
  await page.keyboard.press('Escape')
  await expect(gerenciar).toBeFocused()

  await preencher(page, descricao, nome)
  await expect(page.getByText(/registrada em/)).toBeVisible()

  await gerenciar.press('Enter')
  await page.getByRole('button', { name: `Inativar ${nome}` }).press('Enter')
  await expect(page.getByRole('button', { name: 'Confirmar inativação' })).toBeFocused()
  await page.keyboard.press('Enter')
  await expect(page.getByText(`Categoria ${nome} inativada.`)).toBeVisible()
  await tabAte(page, 'button', 'Fechar')
  await page.keyboard.press('Enter')

  await expect(page.getByRole('option', { name: nome })).toHaveCount(0)
  await page.getByRole('link', { name: 'Lançamentos recentes' }).press('Enter')
  await expect(page.getByRole('listitem').filter({ hasText: descricao })).toContainText(nome)
})
