import { useState } from 'react'
import { Navigate, useLocation } from 'react-router'
import { destinoSeguro, useAuth } from '../../auth/sessao'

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
      <h1>Fluxo de Caixa</h1>
      <p>Registre entradas e saídas e acompanhe o saldo do dia.</p>
      {aviso && <p role="alert" className="aviso">{aviso}</p>}
      <button type="button" onClick={() => void aoEntrar()} disabled={enviando}>
        {enviando ? 'Abrindo…' : 'Entrar'}
      </button>
    </main>
  )
}
