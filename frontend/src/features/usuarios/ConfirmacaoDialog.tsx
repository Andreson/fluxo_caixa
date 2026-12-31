import { useId, useLayoutEffect, useRef, useState, type ReactNode } from 'react'
import { mensagemDe } from '../../shared/api/contexto'
import { ServicoIndisponivel } from '../../shared/api/httpClient'

interface Props {
  titulo: string
  children: ReactNode
  confirmar: string
  /** Orientação para quando não se sabe se a operação foi concluída. */
  semResposta: string
  executar(): Promise<void>
  /** `conferir` indica que a lista pode ter mudado no servidor. */
  aoFechar(conferir: boolean): void
}

export function ConfirmacaoDialog({ titulo, children, confirmar, semResposta, executar, aoFechar }: Props) {
  const dialogo = useRef<HTMLDialogElement>(null)
  const id = useId()
  const [falha, setFalha] = useState<string>()
  const [enviando, setEnviando] = useState(false)

  useLayoutEffect(() => {
    const atual = dialogo.current
    atual?.showModal()
    return () => atual?.close()
  }, [])

  async function aoConfirmar() {
    if (enviando) return
    setFalha(undefined)
    setEnviando(true)
    try {
      await executar()
    } catch (e) {
      setFalha(e instanceof ServicoIndisponivel ? semResposta : mensagemDe(e))
      setEnviando(false)
    }
  }

  return (
    <dialog
      ref={dialogo} aria-labelledby={`${id}-titulo`} aria-describedby={`${id}-texto`}
      onCancel={(e) => {
        e.preventDefault()
        if (!enviando) aoFechar(falha !== undefined)
      }}
    >
      <h2 id={`${id}-titulo`}>{titulo}</h2>
      <div id={`${id}-texto`}>{children}</div>
      {falha && <p role="alert" className="aviso">{falha}</p>}
      <div className="acoes">
        <button type="button" aria-disabled={enviando} onClick={() => void aoConfirmar()}>
          {enviando ? 'Aguarde…' : confirmar}
        </button>
        <button type="button" className="secundario" disabled={enviando} onClick={() => aoFechar(falha !== undefined)}>
          {falha ? 'Conferir na lista' : 'Cancelar'}
        </button>
      </div>
    </dialog>
  )
}
