import { defineConfig } from '@playwright/test'

export default defineConfig({
  testDir: 'tests/e2e',
  use: { baseURL: 'https://localhost:5173', ignoreHTTPSErrors: true, locale: 'pt-BR', channel: process.env.PW_CHANNEL },
  webServer: {
    command: 'npm run dev',
    url: 'https://localhost:5173',
    ignoreHTTPSErrors: true,
    reuseExistingServer: true,
  },
})
