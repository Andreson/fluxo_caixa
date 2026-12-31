import { useState } from 'react'
import { Navigate, useLocation } from 'react-router'
import { destinoSeguro, useAuth } from '../../auth/sessao'
import { Simbolo } from '../../shared/ui/Icone'

/** Desenho da capa: alturas das entradas (acima) e saídas (abaixo) da linha do caixa. */
const BARRAS = [[34, 18], [52, 30], [28, 44], [66, 22], [46, 58], [82, 34], [58, 26], [96, 40], [74, 62], [118, 36], [90, 48], [140, 30]]

export function EntradaPage() {
  const { estado, aviso, entrar } = useAuth()
  const [enviando, setEnviando] = useState(false)
  const destino = destinoSeguro((useLocation().state as { destino?: unknown } | null)?.destino)

  if (estado === 'autenticado') return <Navigate to={destino} replace />

  async function aoEntrar() {
    setEnviando(true)
    await entrar(destino)
    setEnviando(false)
  }

  return (
    <main className="entrada">
      <div className="capa">
        <Simbolo />
        <h1>Fluxo de Caixa</h1>
        <p>Registre entradas e saídas e acompanhe o saldo do dia.</p>
        <svg className="capa-grafico" viewBox="0 0 480 220" preserveAspectRatio="xMidYMax slice" aria-hidden="true">
          {BARRAS.map(([acima = 0, abaixo = 0], i) => (
            <g key={i}>
              <rect x={i * 40 + 8} y={150 - acima} width="24" height={acima} className="capa-entrada" />
              <rect x={i * 40 + 8} y="152" width="24" height={abaixo} className="capa-saida" />
            </g>
          ))}
          <rect y="150" width="480" height="2" className="linha-caixa" />
        </svg>
      </div>
      <div className="acesso">
        <h2>Acesse sua empresa</h2>
        <p>Você entra com seu usuário e senha em uma página segura.</p>
        {aviso && <p role="alert" className="aviso">{aviso}</p>}
        <button type="button" onClick={() => void aoEntrar()} disabled={enviando}>
          {enviando ? 'Abrindo…' : 'Entrar'}
        </button>
      </div>
    </main>
  )
}
