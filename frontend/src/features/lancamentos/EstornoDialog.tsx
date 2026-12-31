import { useEffect, useRef, useState, type FormEvent } from 'react'
import { mensagemDe } from '../../shared/api/contexto'
import { ProblemaApi, SituacaoNaoConfirmada } from '../../shared/api/httpClient'
import { formatarData, formatarMoeda } from '../../shared/formato'
import type { Lancamento } from './api'

interface Props {
  original: Lancamento
  estornar(motivo: string, chave: string): Promise<Lancamento>
  aoConcluir(estorno: Lancamento): void
  /** `conferir` indica que a lista pode ter mudado no servidor. */
  aoFechar(conferir: boolean): void
}

type Situacao = 'editando' | 'enviando' | 'naoConfirmada'

/**
 * Sem resposta, o reenvio usa a mesma chave. Fechar também é seguro: a lista mostra se o estorno
 * ocorreu, e o servidor recusa um segundo. Por isso nada fica guardado depois de fechar.
 */
export function EstornoDialog({ original, estornar, aoConcluir, aoFechar }: Props) {
  const dialogo = useRef<HTMLDialogElement>(null)
  const campo = useRef<HTMLInputElement>(null)
  const botao = useRef<HTMLButtonElement>(null)
  const [chave] = useState(() => crypto.randomUUID())
  const [motivo, setMotivo] = useState('')
  const [erro, setErro] = useState<string>()
  const [falha, setFalha] = useState<string>()
  const [situacao, setSituacao] = useState<Situacao>('editando')
  const enviando = situacao === 'enviando'
  const naoConfirmada = situacao === 'naoConfirmada'

  useEffect(() => {
    const atual = dialogo.current
    atual?.showModal()
    campo.current?.focus()
    return () => atual?.close()
  }, [])

  // O navegador tira o foco do botão desabilitado durante o envio.
  useEffect(() => {
    if (falha || naoConfirmada) botao.current?.focus()
  }, [falha, naoConfirmada])

  useEffect(() => {
    if (situacao === 'editando') return
    const avisar = (e: BeforeUnloadEvent) => e.preventDefault()
    window.addEventListener('beforeunload', avisar)
    return () => window.removeEventListener('beforeunload', avisar)
  }, [situacao])

  async function enviar(evento: FormEvent) {
    evento.preventDefault()
    if (enviando) return
    const texto = motivo.trim()
    setErro(texto ? undefined : 'Informe o motivo do estorno.')
    if (!texto) {
      campo.current?.focus()
      return
    }
    setFalha(undefined)
    setSituacao('enviando')
    try {
      aoConcluir(await estornar(texto, chave))
    } catch (e) {
      // Num reenvio, uma recusa por acesso nada diz sobre o primeiro envio.
      const semConclusao = e instanceof SituacaoNaoConfirmada
        || (naoConfirmada && e instanceof ProblemaApi && [401, 403, 429].includes(e.status))
      setSituacao(semConclusao ? 'naoConfirmada' : 'editando')
      if (!(e instanceof SituacaoNaoConfirmada)) setFalha(mensagemDe(e))
    }
  }

  const fechar = () => aoFechar(naoConfirmada || falha !== undefined)

  return (
    <dialog
      ref={dialogo}
      aria-labelledby="estorno-titulo"
      aria-describedby="estorno-resumo"
      onCancel={(e) => {
        e.preventDefault()
        if (!enviando) fechar()
      }}
    >
      <h2 id="estorno-titulo">Estornar lançamento</h2>
      <p id="estorno-resumo">
        {original.type === 'ENTRADA' ? 'Entrada' : 'Saída'} de {formatarMoeda(original.amount)} em{' '}
        {formatarData(original.transaction_date)}, {original.category.name}. O estorno é pelo valor total, conta no
        saldo de hoje e não pode ser desfeito.
      </p>
      {naoConfirmada && (
        <p role="alert" className="aviso">
          <strong>Situação não confirmada.</strong> Não recebemos a resposta. Reenvie para confirmar; o estorno não
          será duplicado.
        </p>
      )}
      {falha && <p role="alert" className="aviso">{falha}</p>}
      <form onSubmit={(e) => void enviar(e)} noValidate>
        <div className="campo">
          <label>
            Motivo
            <input
              ref={campo} value={motivo} maxLength={200} autoComplete="off" required
              readOnly={enviando || naoConfirmada} onChange={(e) => setMotivo(e.target.value)}
              aria-invalid={!!erro} aria-describedby={erro ? 'erro-motivo' : undefined}
            />
          </label>
          {erro && <span id="erro-motivo" className="erro">{erro}</span>}
        </div>
        <div className="acoes">
          <button ref={botao} type="submit" disabled={enviando}>
            {enviando ? 'Estornando…' : naoConfirmada ? 'Reenviar' : 'Confirmar estorno'}
          </button>
          <button type="button" className="secundario" disabled={enviando} onClick={fechar}>
            {naoConfirmada ? 'Conferir na lista' : 'Cancelar'}
          </button>
        </div>
      </form>
    </dialog>
  )
}
