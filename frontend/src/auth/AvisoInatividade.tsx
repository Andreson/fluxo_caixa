import { useEffect, useRef } from 'react'

interface Props {
  restante: number
  aoContinuar(): void
  aoSair(): void
}

export function AvisoInatividade({ restante, aoContinuar, aoSair }: Props) {
  const dialogo = useRef<HTMLDialogElement>(null)
  useEffect(() => {
    const atual = dialogo.current
    atual?.showModal()
    return () => atual?.close()
  }, [])

  return (
    <dialog
      ref={dialogo}
      role="alertdialog"
      aria-labelledby="aviso-sessao"
      aria-describedby="aviso-sessao-texto"
      onCancel={(e) => {
        e.preventDefault()
        aoContinuar()
      }}
    >
      <h2 id="aviso-sessao">Você ainda está aí?</h2>
      <p id="aviso-sessao-texto">Por segurança, a sessão será encerrada em menos de 1 minuto.</p>
      {/* Fora do texto anunciado, para o leitor de tela não repetir a cada segundo. */}
      <p aria-hidden="true" className="contagem">{restante} s</p>
      <div className="acoes">
        <button type="button" onClick={aoContinuar}>Continuar</button>
        <button type="button" className="secundario" onClick={aoSair}>Sair agora</button>
      </div>
    </dialog>
  )
}
