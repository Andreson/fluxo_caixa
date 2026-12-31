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
  server: {
    port: 5173,
    strictPort: true,
    https,
    // Mesmos caminhos do Ingress, para o navegador ver uma só origem. O certificado local é autoassinado.
    proxy: {
      '/api/core': { target: 'https://localhost:8443', secure: false },
      '/api/reports': { target: 'https://localhost:8444', secure: false },
      // Links temporários do MinIO. O Host faz parte da assinatura, feita para a porta 5173.
      '/fluxo-caixa-exportacoes/': { target: 'http://localhost:9000', headers: { host: 'localhost:5173' } },
    },
  },
  test: { environment: 'jsdom', include: ['tests/unit/**/*.test.{ts,tsx}'] },
})
