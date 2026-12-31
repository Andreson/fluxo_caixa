import { useId, useLayoutEffect, useRef, type ReactNode } from 'react'
import { Icone } from './Icone'

interface Props {
  tom: 'sucesso' | 'aviso'
  titulo: string
  children: ReactNode
  /** Botões além do de fechar; o primeiro recebe o foco. */
  acoes?: ReactNode
  fechar?: string
  aoFechar(): void
}

/** Popup com o resultado de uma operação. Ao fechar, o navegador devolve o foco a quem o tinha. */
export function ResultadoDialog({ tom, titulo, children, acoes, fechar = 'OK', aoFechar }: Props) {
  const dialogo = useRef<HTMLDialogElement>(null)
  const id = useId()

  // O fechamento precisa ocorrer antes de o diálogo sair da página, ou o foco se perde.
  useLayoutEffect(() => {
    const atual = dialogo.current
    atual?.showModal()
    return () => atual?.close()
  }, [])

  return (
    <dialog
      ref={dialogo} className={tom === 'aviso' ? 'resultado atencao' : 'resultado'} aria-labelledby={`${id}-titulo`} aria-describedby={`${id}-texto`}
      onCancel={(e) => {
        e.preventDefault()
        aoFechar()
      }}
    >
      <span className="selo"><Icone nome={tom === 'sucesso' ? 'certo' : 'alerta'} /></span>
      <h2 id={`${id}-titulo`}>{titulo}</h2>
      <div id={`${id}-texto`}>{children}</div>
      <div className="acoes">
        {acoes}
        <button type="button" className={acoes ? 'secundario' : undefined} onClick={aoFechar}>{fechar}</button>
      </div>
    </dialog>
  )
}
