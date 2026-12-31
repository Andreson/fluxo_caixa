import { existsSync, readFileSync } from 'node:fs'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

// Mesmo certificado dos serviços; gere com infra/scripts/preparar-ambiente.sh.
const certs = new URL('../infra/certs/', import.meta.url)
const cert = new URL('servidor.crt', certs)
const https = existsSync(cert)
  ? { cert: readFileSync(cert), key: readFileSync(new URL('servidor.key', certs)) }
  : undefined

export default defineConfig({
  plugins: [react()],
  server: { port: 5173, strictPort: true, https },
  test: { environment: 'jsdom', include: ['tests/unit/**/*.test.{ts,tsx}'] },
})
