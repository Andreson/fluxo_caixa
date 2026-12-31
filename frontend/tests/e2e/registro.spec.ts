import { expect, test } from '@playwright/test'
import { confirmarRegistro, entrar, preencher } from './apoio'

test('registra só com o teclado e vê o lançamento nos recentes', async ({ page }) => {
  const descricao = `e2e ${crypto.randomUUID()}`
  await entrar(page, 'operador.a')
  await preencher(page, descricao)
  await confirmarRegistro(page)
  await expect(page.getByRole('button', { name: 'Registrar' })).toBeFocused()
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
  await confirmarRegistro(page)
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
