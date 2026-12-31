import { expect, test } from '@playwright/test'
import { entrar, verificar } from './apoio'

for (const width of [360, 1280]) {
  test.describe(`${width} px`, () => {
    test.use({ viewport: { width, height: 800 } })

    test('entrada com o provedor fora do ar', async ({ page }) => {
      await page.route('**/.well-known/openid-configuration', (rota) => rota.abort())
      await page.goto('/entrar')
      await expect(page.getByRole('alert')).toContainText('indisponível')
      await expect(page.getByRole('button', { name: 'Entrar de novo' })).toBeVisible()
      await verificar(page)
    })

    test('página de senha do Keycloak, com erro', async ({ page }) => {
      await page.goto('/entrar')
      await expect(page.locator('#username')).toBeVisible()
      await expect(page.getByRole('heading', { name: 'Acesse sua empresa' })).toBeVisible()
      await verificar(page)
      await page.getByRole('button', { name: 'Exibir senha' }).click()
      await expect(page.locator('#password')).toHaveAttribute('type', 'text')
      await page.getByRole('button', { name: 'Ocultar senha' }).click()
      await expect(page.locator('#password')).toHaveAttribute('type', 'password')
      // Usuário inexistente: não conta como tentativa contra uma conta real.
      await page.locator('#username').fill('nao-existe')
      await page.locator('#password').fill('errada')
      await page.locator('#kc-login').click()
      await expect(page.getByText(/inválid/)).toBeVisible()
      await verificar(page)
    })

    test('novo lançamento, com erros e sem confirmação', async ({ page }) => {
      await entrar(page, 'gerente.a', '/lancamentos/novo')
      await page.getByRole('button', { name: 'Registrar' }).click()
      await expect(page.getByText('Escolha uma categoria.')).toBeVisible()
      await verificar(page)

      await page.getByRole('button', { name: 'Gerenciar categorias' }).click()
      await page.getByRole('button', { name: /^Inativar/ }).first().click()
      await page.getByRole('button', { name: 'Criar' }).click()
      await expect(page.getByText('Informe o nome da categoria.')).toBeVisible()
      await verificar(page)
      await page.getByRole('button', { name: 'Fechar' }).click()

      await page.route('**/v1/transactions', (rota) => rota.abort())
      await page.getByLabel('Valor (R$)').fill('10')
      await page.getByLabel('Categoria').selectOption({ index: 1 })
      await page.getByLabel('Meio de pagamento').selectOption({ index: 1 })
      await page.getByRole('button', { name: 'Registrar' }).click()
      await expect(page.getByRole('button', { name: 'Reenviar' })).toBeVisible()
      await verificar(page)

      // Resposta simulada, para não gravar um lançamento a cada execução.
      await page.route('**/v1/transactions', (rota) => rota.fulfill({
        status: 201,
        json: {
          id: 'x', type: 'ENTRADA', amount: '10.00', transaction_date: '2026-01-02', status: 'LIQUIDADO',
          category: { id: 'c', name: 'Vendas', active: true }, payment_method: { id: 'm', code: 'PIX', description: 'PIX' },
        },
      }))
      await page.getByRole('button', { name: 'Reenviar' }).click()
      await expect(page.getByRole('dialog', { name: 'Lançamento registrado' })).toBeVisible()
      await verificar(page)
    })

    test('lançamentos recentes', async ({ page }) => {
      await entrar(page, 'gerente.a', '/lancamentos')
      await expect(page.getByRole('list', { name: 'Lançamentos recentes' })).toBeVisible()
      // Só vêm os cartões que cabem: a página não rola na vertical.
      expect(await page.evaluate(() => document.documentElement.scrollHeight - window.innerHeight)).toBeLessThanOrEqual(0)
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

    test('relatórios', async ({ page }) => {
      await entrar(page, 'gerente.a', '/saldo')
      await expect(page.getByRole('table')).toBeVisible()
      await verificar(page)

      await page.getByLabel('De', { exact: true }).fill('')
      await page.getByRole('button', { name: 'Consultar' }).click()
      await expect(page.getByText('Informe as duas datas.')).toBeVisible()
      await verificar(page)

      await page.route('**/daily-balance**', (rota) => rota.abort())
      await page.reload()
      await expect(page.getByRole('button', { name: 'Tentar de novo' })).toBeVisible()
      await verificar(page)
    })

    // Respostas simuladas, para não criar usuários a cada execução.
    test('usuários, com os diálogos e o aviso de senha redefinida', async ({ page }) => {
      const pessoa = (id: string, parcial: object) => ({
        id, name: 'Maria Aparecida dos Santos Albuquerque', username: 'maria.aparecida.santos.albuquerque',
        email: 'maria.aparecida.santos.albuquerque@empresa.exemplo.com', role: 'OPERADOR', status: 'ATIVO',
        password_change_pending: false, ...parcial,
      })
      const senha = { temporary_password: 'Abcd2345Efgh6789', expires_at: '2026-01-05T15:00:00Z' }
      await page.route('**/v1/me/password-notice', (rota) => rota.request().method() === 'GET'
        ? rota.fulfill({ json: { reset_by: 'gerente.a', reset_at: '2026-01-02T15:00:00Z' } })
        : rota.fulfill({ status: 204 }))
      await page.route(/\/v1\/users(\?|$)/, (rota) => rota.request().method() === 'GET'
        ? rota.fulfill({ json: { has_next: true, items: [
          pessoa('1', { username: 'gerente.a', role: 'GERENTE' }), pessoa('2', { password_change_pending: true }),
          pessoa('3', { name: 'João Lima', status: 'DESABILITADO' }),
        ] } })
        : rota.fulfill({ status: 201, json: { user: pessoa('4', {}), ...senha } }))
      await entrar(page, 'gerente.a', '/usuarios')
      await expect(page.getByRole('dialog', { name: 'Sua senha foi redefinida' })).toBeVisible()
      await verificar(page)
      await page.getByRole('button', { name: 'Entendi' }).click()
      await expect(page.getByRole('list', { name: 'Usuários da empresa' })).toBeVisible()
      await verificar(page)

      await page.getByRole('button', { name: /^Desabilitar/ }).click()
      await expect(page.getByRole('dialog', { name: /^Desabilitar/ })).toBeVisible()
      await verificar(page)
      await page.getByRole('button', { name: 'Cancelar' }).click()

      await page.getByRole('button', { name: 'Novo usuário' }).click()
      await page.getByRole('button', { name: 'Cadastrar' }).click()
      await expect(page.getByText('Escolha o perfil de acesso.')).toBeVisible()
      await verificar(page)
      await page.getByLabel('Nome', { exact: true }).fill('Maria')
      await page.getByLabel('Nome de usuário').fill('maria')
      await page.getByLabel('E-mail').fill('maria@exemplo.com')
      await page.getByRole('radio', { name: 'Gerente' }).check()
      await page.getByRole('button', { name: 'Cadastrar' }).click()
      await expect(page.getByRole('heading', { name: 'Criar um Gerente?' })).toBeFocused()
      await verificar(page)
      await page.getByRole('button', { name: 'Confirmar cadastro' }).click()
      await expect(page.getByRole('dialog', { name: 'Senha provisória' })).toBeVisible()
      await verificar(page)
    })
  })
}

test('aviso de inatividade', async ({ page }) => {
  await page.clock.install()
  await entrar(page, 'gerente.a')
  // O token dura 4 min: avança até cada renovação, como em uma página aberta de verdade.
  for (let i = 0; i < 9; i++) {
    const renovado = page.waitForResponse(/openid-connect\/token/)
    await page.clock.fastForward('03:05')
    await (await renovado).finished()
    await expect(page.getByRole('alertdialog')).toHaveCount(0)
  }
  await page.clock.fastForward('01:25')
  await expect(page.getByRole('alertdialog')).toBeVisible()
  await expect(page.getByRole('button', { name: 'Continuar' })).toBeFocused()
  await verificar(page)
})
