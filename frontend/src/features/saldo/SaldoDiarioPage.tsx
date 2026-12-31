import { useCallback, useMemo, useRef, useState, type FormEvent } from 'react'
import { useConsulta, useHttp } from '../../shared/api/contexto'
import { diasAtras, formatarAtualizacao, formatarData, formatarMoeda } from '../../shared/formato'
import { Falha } from '../../shared/ui/Falha'
import { saldoApi, type Atualidade, type ItemSaldo, type Periodo } from './api'

const MAXIMO_DIAS = 90
const UM_DIA_MS = 86_400_000

export function SaldoDiarioPage() {
  const http = useHttp()
  const api = useMemo(() => saldoApi(http), [http])
  const [periodo, setPeriodo] = useState<Periodo>(() => ({ de: diasAtras(7), ate: diasAtras(0) }))
  const consulta = useConsulta(useCallback(() => api.diario(periodo), [api, periodo]))

  return (
    <>
      <FormularioPeriodo inicial={periodo} aoConsultar={setPeriodo} />
      {consulta.estado === 'carregando' && <p role="status">Carregando…</p>}
      {consulta.estado === 'falhou' && <Falha mensagem={consulta.mensagem} aoRepetir={consulta.repetir} />}
      {consulta.estado === 'pronta' && (
        <>
          <Situacao atualidade={consulta.dados.freshness} />
          <Tabela itens={consulta.dados.items} />
        </>
      )}
    </>
  )
}

/** Um novo objeto a cada envio refaz a consulta mesmo com as datas iguais. */
function FormularioPeriodo({ inicial, aoConsultar }: { inicial: Periodo; aoConsultar(p: Periodo): void }) {
  const [de, setDe] = useState(inicial.de)
  const [ate, setAte] = useState(inicial.ate)
  const [erro, setErro] = useState<string>()
  const campoDe = useRef<HTMLInputElement>(null)

  const enviar = (evento: FormEvent) => {
    evento.preventDefault()
    const problema = validar({ de, ate })
    setErro(problema)
    if (problema) campoDe.current?.focus()
    else aoConsultar({ de, ate })
  }
  const erroId = erro ? 'erro-periodo' : undefined

  return (
    <form className="periodo" aria-label="Período" noValidate onSubmit={enviar}>
      <label>
        De
        <input
          ref={campoDe} type="date" value={de} aria-invalid={!!erro} aria-describedby={erroId}
          onChange={(e) => setDe(e.target.value)}
        />
      </label>
      <label>
        Até
        <input
          type="date" value={ate} aria-invalid={!!erro} aria-describedby={erroId}
          onChange={(e) => setAte(e.target.value)}
        />
      </label>
      <button type="submit">Consultar</button>
      {erro && <p id="erro-periodo" role="alert" className="erro">{erro}</p>}
    </form>
  )
}

function validar({ de, ate }: Periodo): string | undefined {
  if (!de || !ate) return 'Informe as duas datas.'
  const dias = (Date.parse(ate) - Date.parse(de)) / UM_DIA_MS + 1
  if (dias < 1) return 'A data inicial não pode ser depois da final.'
  if (dias > MAXIMO_DIAS) return `Escolha um período de até ${MAXIMO_DIAS} dias.`
  return undefined
}

function Situacao({ atualidade: { status, updated_until: ate, timezone } }: { atualidade: Atualidade }) {
  const horario = ate ? `Atualizado até ${formatarAtualizacao(ate, timezone)}` : 'Horário de atualização ainda não disponível'
  if (status === 'ATUALIZADO') return <p role="status" className="detalhe">{horario}</p>
  return (
    <div role="alert" className="aviso">
      <p><strong>Saldo incompleto.</strong> Há lançamentos que ainda não entraram na conta. {horario}.</p>
    </div>
  )
}

function Tabela({ itens }: { itens: ItemSaldo[] }) {
  return (
    // Em telas estreitas a tabela rola aqui dentro; o foco permite rolar pelo teclado.
    <div className="rolagem" role="region" aria-label="Saldo por dia" tabIndex={0}>
      <table>
        <thead>
          <tr>
            <th scope="col">Dia</th>
            <th scope="col">Abertura</th>
            <th scope="col">Entradas</th>
            <th scope="col">Saídas</th>
            <th scope="col">Fechamento</th>
            <th scope="col">Lançamentos</th>
          </tr>
        </thead>
        <tbody>
          {itens.toReversed().map((i) => (
            <tr key={i.period_start}>
              <th scope="row">{formatarData(i.period_start)}</th>
              <td><Quantia valor={i.opening_balance} /></td>
              <td><Quantia valor={i.total_credits} /></td>
              <td><Quantia valor={i.total_debits} /></td>
              <td className="fechamento"><Quantia valor={i.closing_balance} /></td>
              <td>{i.count}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

/** Valor ausente não é zero. */
function Quantia({ valor }: { valor: string | null }) {
  if (valor === null) return 'Indisponível'
  return <span className={valor.startsWith('-') ? 'saida-valor' : undefined}>{formatarMoeda(valor)}</span>
}
