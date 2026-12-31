import { readFile } from 'node:fs/promises'
import { expect, test } from '@playwright/test'
import { confirmarRegistro, entrar, preencher, tabAte, verificar } from './apoio'

test('gera e baixa o extrato filtrado só com o teclado', async ({ page }) => {
  test.setTimeout(100_000)
  await page.setViewportSize({ width: 360, height: 800 })
  const descricao = `=e2e ${crypto.randomUUID()}`
  await entrar(page, 'gerente.a')
  await preencher(page, descricao)
  await confirmarRegistro(page)

  await page.getByRole('link', { name: 'Relatórios' }).press('Enter')
  await expect(page.getByRole('table')).toBeVisible()
  await tabAte(page, 'combobox', 'Tipo')
  await page.keyboard.type('Entradas')
  await tabAte(page, 'button', 'Consultar')
  await page.keyboard.press('Enter')
  await expect(page.getByRole('columnheader', { name: 'Resultado' })).toBeVisible()

  // O lançamento leva alguns segundos para chegar ao lado de leitura.
  await expect(async () => {
    await tabAte(page, 'button', 'Gerar arquivo')
    await page.keyboard.press('Enter')
    await expect(page.getByText(/com filtros: pronto, disponível até \d\d:\d\d\./)).toBeVisible({ timeout: 15_000 })
    await tabAte(page, 'button', 'Baixar arquivo')
    const download = page.waitForEvent('download')
    await page.keyboard.press('Enter')
    const arquivo = await download
    expect(arquivo.suggestedFilename()).toMatch(/^extrato-\d{4}-\d\d-\d\d-a-\d{4}-\d\d-\d\d\.csv$/)
    const linhas = (await readFile(await arquivo.path(), 'utf8')).replace('\uFEFF', '').trim().split('\r\n')
    expect(linhas[0]).toMatch(/^data;tipo;categoria;/)
    expect(linhas.slice(1).every((l) => l.split(';')[1] === 'ENTRADA')).toBe(true)
    // O texto que pareceria fórmula na planilha chega neutralizado.
    expect(linhas.filter((l) => l.includes(`"'${descricao}";12,34;`))).toHaveLength(1)
  }).toPass({ timeout: 60_000, intervals: [3_000] })
  await verificar(page)
})

test('gera o PDF e baixa pelo link, que também abre sem login', async ({ page, playwright }) => {
  test.setTimeout(60_000)
  await entrar(page, 'gerente.a', '/saldo')
  await expect(page.getByRole('table')).toBeVisible()
  await page.getByRole('radio', { name: 'PDF' }).check()
  await page.getByRole('button', { name: 'Gerar arquivo' }).click()
  await expect(page.getByText(/em PDF .*disponível até \d\d:\d\d\. Quem tiver o link/)).toBeVisible({ timeout: 20_000 })

  const resposta = page.waitForResponse('**/download-link')
  // O link abre outra aba, que o Chrome fecha ao começar o download; o arquivo é entregue a esta página.
  const [arquivo] = await Promise.all([page.waitForEvent('download'), page.getByRole('button', { name: 'Baixar arquivo' }).click()])
  expect(arquivo.suggestedFilename()).toMatch(/^extrato-\d{4}-\d\d-\d\d-a-\d{4}-\d\d-\d\d\.pdf$/)
  expect((await readFile(await arquivo.path())).subarray(0, 5).toString()).toBe('%PDF-')

  const { url } = await (await resposta).json() as { url: string }
  const semSessao = await playwright.request.newContext({ ignoreHTTPSErrors: true })
  expect((await semSessao.get(url)).status()).toBe(200)
  expect((await semSessao.get(url.split('?')[0]!)).status()).toBe(403)
  expect((await semSessao.put(url, { data: 'x' })).status()).toBe(403)
  await semSessao.dispose()
  await verificar(page)
})
