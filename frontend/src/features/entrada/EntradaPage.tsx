import { useEffect, useRef } from 'react'
import { Navigate, useLocation } from 'react-router'
import { destinoSeguro, useAuth } from '../../auth/sessao'
import { Simbolo } from '../../shared/ui/Icone'

/** Desenho da capa: alturas das entradas (acima) e saídas (abaixo) da linha do caixa. */
const BARRAS = [[34, 18], [52, 30], [28, 44], [66, 22], [46, 58], [82, 34], [58, 26], [96, 40], [74, 62], [118, 36], [90, 48], [140, 30]]

/**
 * O formulário de usuário e senha é a página do provedor, com este mesmo visual; a senha nunca passa por aqui.
 * Sem aviso, a pessoa vai direto a ele. Com aviso, a página espera, para a mensagem ser lida e não haver laço.
 */
export function EntradaPage() {
  const { estado, aviso, entrar } = useAuth()
  const destino = destinoSeguro((useLocation().state as { destino?: unknown } | null)?.destino)

  const abriu = useRef(false)

  useEffect(() => {
    if (estado !== 'anonimo' || aviso || abriu.current) return
    abriu.current = true
    void entrar(destino)
  }, [aviso, destino, entrar, estado])

  if (estado === 'autenticado') return <Navigate to={destino} replace />

  function aoEntrar() {
    abriu.current = true
    void entrar(destino)
  }

  return (
    <main className="entrada">
      <div className="capa">
        <Simbolo />
        <h1>Fluxo de Caixa</h1>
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
        {aviso ? (
          <>
            <p role="alert" className="aviso">{aviso}</p>
            <button type="button" onClick={aoEntrar}>Entrar de novo</button>
          </>
        ) : (
          <p role="status">Abrindo o formulário…</p>
        )}
      </div>
    </main>
  )
}
