import { useEffect, useRef, useState } from 'react'
import { FUSO, formatarAtualizacao, formatarData, formatarMoeda } from '../../shared/formato'
import { Icone } from '../../shared/ui/Icone'
import type { Lancamento } from './api'

interface Props {
  lancamento: Lancamento
  mostrarAutor: boolean
  aoEstornar?: ((lancamento: Lancamento, botao: HTMLElement) => void) | undefined
}

/** A data só aparece no registro quando é diferente da data do lançamento (retroativo). */
function registro(l: Lancamento): string {
  const [hora, data] = formatarAtualizacao(l.created_at, FUSO, new Date(`${l.transaction_date}T12:00:00-03:00`)).split(' de ')
  return data ? `registrado em ${data.slice(0, 5)}, ${hora}` : `registrado às ${hora}`
}

export function CartaoLancamento({ lancamento: l, mostrarAutor, aoEstornar }: Props) {
  const entrada = l.type === 'ENTRADA'
  const estornavel = l.status === 'LIQUIDADO' && !l.reversal_of_id
  const texto = [l.reversal_reason && `Motivo: ${l.reversal_reason}`, l.description].filter(Boolean).join(' · ')
  const principal = useRef<HTMLDivElement>(null)
  const [cortado, setCortado] = useState(false)
  const [aberto, setAberto] = useState(false)

  useEffect(() => {
    if (aberto) return
    const medir = () => setCortado(
      [...(principal.current?.querySelectorAll('strong, p') ?? [])].some((e) => e.scrollWidth > e.clientWidth),
    )
    medir()
    window.addEventListener('resize', medir)
    return () => window.removeEventListener('resize', medir)
  }, [aberto])

  return (
    <li className={`${entrada ? 'entradas' : 'saidas'}${aberto ? ' aberto' : ''}`}>
      <span className={entrada ? 'sentido entradas' : 'sentido saidas'}><Icone nome={entrada ? 'entrada' : 'saida'} /></span>
      <div className="principal" ref={principal}>
        <div>
          <strong>{l.category.name}</strong>
          {l.status === 'ESTORNADO' && <span className="marca">Estornado</span>}
          {l.reversal_of_id && <span className="marca">Estorno</span>}
        </div>
        <div>
          {texto && <p>{texto}</p>}
          {(cortado || aberto) && (
            <button
              type="button" className="mais" aria-expanded={aberto} onClick={() => setAberto(!aberto)}
              aria-label={`${aberto ? 'Menos' : 'Mais'} detalhes de ${l.category.name}, ${formatarMoeda(l.amount)}`}
            >
              {aberto ? 'menos' : 'mais'}
            </button>
          )}
        </div>
      </div>
      <div className="dados">
        <span>{l.payment_method.description}</span>{' '}
        <span>{formatarData(l.transaction_date)}</span>{' '}
        {mostrarAutor && <><span>{l.created_by}</span>{' '}</>}
        <span>{registro(l)}</span>
      </div>
      {/* O tipo vai em texto: a cor não pode ser a única indicação. */}
      <span className={entrada ? 'quantia entrada-valor' : 'quantia saida-valor'}>
        <span>{entrada ? 'Entrada' : 'Saída'}</span> {formatarMoeda(l.amount)}
      </span>
      {aoEstornar && estornavel && (
        <button
          type="button" className="secundario estornar" onClick={(e) => aoEstornar(l, e.currentTarget)}
          aria-label={`Estornar ${entrada ? 'entrada' : 'saída'} de ${formatarMoeda(l.amount)}, ${l.category.name}`}
        >
          Estornar
        </button>
      )}
    </li>
  )
}
