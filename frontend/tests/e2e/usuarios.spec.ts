import { expect, test, type Browser, type Page } from '@playwright/test'
import { confirmarRegistro, entrar, preencher } from './apoio'

const DEFINITIVA = 'Senha-definitiva-1'

/** Cada pessoa usa o próprio navegador, com sessão separada no provedor. */
async function outraPessoa(browser: Browser) {
  return (await browser.newContext()).newPage()
}

async function informarSenha(page: Page, usuario: string, senha: string) {
  await page.goto('/')
  await page.locator('#username').fill(usuario)
  await page.locator('#password').fill(senha)
  await page.locator('#kc-login').click()
}

async function trocarSenha(page: Page, nova: string) {
  await page.locator('#password-new').fill(nova)
  await page.locator('#password-confirm').fill(nova)
  await page.locator('[type=submit]').click()
  await expect(page.getByRole('button', { name: 'Sair' })).toBeVisible()
}

async function anotarSenha(page: Page) {
  const dialogo = page.getByRole('dialog', { name: 'Senha provisória' })
  const senha = await dialogo.locator('.senha').innerText()
  await dialogo.getByRole('button', { name: 'Já anotei, fechar' }).click()
  await expect(page.getByText(senha)).toHaveCount(0)
  return senha
}

// Um só fluxo: usuários não podem ser apagados pelo sistema, e este termina desabilitado.
test('ciclo do usuário: cadastro, primeiro acesso, bloqueio, nova senha e reabilitação', async ({ page, browser }) => {
  test.setTimeout(120_000)
  const marca = Date.now().toString(36)
  const nome = `Teste ${marca}`
  const usuario = `teste.${marca}`
  const pessoa = await outraPessoa(browser)

  await entrar(page, 'gerente.a', '/usuarios')
  await page.getByRole('button', { name: 'Novo usuário' }).click()
  await page.getByLabel('Nome', { exact: true }).fill(nome)
  await page.getByLabel('Nome de usuário').fill(usuario)
  await page.getByLabel('E-mail').fill(`${usuario}@exemplo.com`)
  await page.getByLabel('Operador').check()
  await page.getByRole('button', { name: 'Cadastrar' }).click()
  const provisoria = await anotarSenha(page)

  await informarSenha(pessoa, usuario, provisoria)
  await trocarSenha(pessoa, DEFINITIVA)
  await expect(pessoa.getByRole('link', { name: 'Usuários' })).toHaveCount(0)
  await preencher(pessoa, `e2e ${marca}`)
  await confirmarRegistro(pessoa)

  // As sessões terminam na hora; o acesso já emitido vale por no máximo 5 minutos.
  await page.getByRole('button', { name: `Desabilitar ${nome}` }).click()
  await page.getByRole('dialog').getByRole('button', { name: 'Desabilitar', exact: true }).click()
  await expect(page.getByText(`${nome} foi desabilitado.`)).toBeVisible()
  await pessoa.reload()
  await expect(pessoa.getByRole('alert')).toContainText('expirou')

  // O que a pessoa registrou continua no histórico, com o nome dela.
  await page.getByRole('link', { name: 'Lançamentos recentes' }).click()
  await expect(page.getByRole('listitem').filter({ hasText: `e2e ${marca}` })).toContainText(usuario)
  await page.getByRole('link', { name: 'Usuários' }).click()

  await page.getByRole('button', { name: `Reabilitar ${nome}` }).click()
  await page.getByRole('dialog').getByRole('button', { name: 'Reabilitar', exact: true }).click()
  await page.getByRole('button', { name: `Gerar nova senha para ${nome}` }).click()
  await page.getByRole('dialog').getByRole('button', { name: 'Gerar senha' }).click()
  const nova = await anotarSenha(page)

  await informarSenha(pessoa, usuario, DEFINITIVA)
  await expect(pessoa.getByText(/inválid/)).toBeVisible()
  await informarSenha(pessoa, usuario, nova)
  await trocarSenha(pessoa, `${DEFINITIVA}b`)
  const aviso = pessoa.getByRole('dialog', { name: 'Sua senha foi redefinida' })
  await expect(aviso).toContainText('gerente.a')
  const confirmado = pessoa.waitForResponse((r) => r.request().method() === 'DELETE')
  await aviso.getByRole('button', { name: 'Entendi' }).click()
  expect((await confirmado).status()).toBe(204)
  await pessoa.reload()
  await expect(pessoa.getByRole('button', { name: 'Sair' })).toBeVisible()
  await expect(aviso).toHaveCount(0)

  await page.getByRole('button', { name: `Desabilitar ${nome}` }).click()
  await page.getByRole('dialog').getByRole('button', { name: 'Desabilitar', exact: true }).click()
  await expect(page.getByText(`${nome} foi desabilitado.`)).toBeVisible()
  await pessoa.context().close()
})
