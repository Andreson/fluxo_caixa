import { useCallback, useMemo, useRef, useState, type FormEvent } from 'react'
import { useConsulta, useHttp } from '../../shared/api/contexto'
import { lancamentosApi, type Tipo } from '../lancamentos/api'
import type { Agrupamento, ConsultaSaldo } from './api'

const MAXIMO_DIAS = 90
const UM_DIA_MS = 86_400_000

/** Cada envio entrega um novo objeto, o que refaz a consulta mesmo sem mudança nos filtros. */
export function FiltrosSaldo({ inicial, aoConsultar }: { inicial: ConsultaSaldo; aoConsultar(c: ConsultaSaldo): void }) {
  const [filtros, setFiltros] = useState(inicial)
  const [erro, setErro] = useState<string>()
  const campoDe = useRef<HTMLInputElement>(null)
  const mudar = (parte: Partial<ConsultaSaldo>) => setFiltros((atual) => ({ ...atual, ...parte }))

  // Os cadastros vêm da API de lançamentos: se ela falhar, o saldo continua disponível.
  const http = useHttp()
  const api = useMemo(() => lancamentosApi(http), [http])
  const cadastros = useConsulta(
    useCallback(async () => {
      const [categorias, meios] = await Promise.all([api.categorias(), api.meiosPagamento()])
      return { categorias, meios }
    }, [api]),
  )
  const { categorias, meios } = cadastros.estado === 'pronta' ? cadastros.dados : { categorias: [], meios: [] }
  const semCadastros = cadastros.estado !== 'pronta'

  const enviar = (evento: FormEvent) => {
    evento.preventDefault()
    const problema = validar(filtros)
    setErro(problema)
    if (problema) campoDe.current?.focus()
    else aoConsultar({ ...filtros })
  }
  const datas = { 'aria-invalid': !!erro, 'aria-describedby': erro ? 'erro-periodo' : undefined }

  return (
    <form className="filtros painel" aria-label="Filtros" noValidate onSubmit={enviar}>
      <label>
        De
        <input ref={campoDe} type="date" value={filtros.de} {...datas} onChange={(e) => mudar({ de: e.target.value })} />
      </label>
      <label>
        Até
        <input type="date" value={filtros.ate} {...datas} onChange={(e) => mudar({ ate: e.target.value })} />
      </label>
      <label>
        Agrupar por
        <select value={filtros.agrupar} onChange={(e) => mudar({ agrupar: e.target.value as Agrupamento })}>
          <option value="DAY">Dia</option>
          <option value="WEEK">Semana</option>
          <option value="MONTH">Mês</option>
        </select>
      </label>
      <label>
        Tipo
        <select value={filtros.tipo} onChange={(e) => mudar({ tipo: e.target.value as Tipo | '' })}>
          <option value="">Todos</option>
          <option value="ENTRADA">Entradas</option>
          <option value="SAIDA">Saídas</option>
        </select>
      </label>
      <label>
        Categoria
        <select value={filtros.categoria} disabled={semCadastros} onChange={(e) => mudar({ categoria: e.target.value })}>
          <option value="">Todas</option>
          {categorias.map((c) => <option key={c.id} value={c.id}>{c.active ? c.name : `${c.name} (inativa)`}</option>)}
        </select>
      </label>
      <label>
        Meio de pagamento
        <select value={filtros.meio} disabled={semCadastros} onChange={(e) => mudar({ meio: e.target.value })}>
          <option value="">Todos</option>
          {meios.map((m) => <option key={m.id} value={m.code}>{m.description}</option>)}
        </select>
      </label>
      <button type="submit">Consultar</button>
      {erro && <p id="erro-periodo" role="alert" className="erro">{erro}</p>}
      {cadastros.estado === 'falhou' && (
        <div role="status" className="acoes">
          <span>Os filtros por categoria e meio de pagamento não carregaram.</span>
          <button type="button" className="secundario" onClick={cadastros.repetir}>Carregar filtros</button>
        </div>
      )}
    </form>
  )
}

function validar({ de, ate }: ConsultaSaldo): string | undefined {
  if (!de || !ate) return 'Informe as duas datas.'
  const dias = (Date.parse(ate) - Date.parse(de)) / UM_DIA_MS + 1
  if (dias < 1) return 'A data inicial não pode ser depois da final.'
  if (dias > MAXIMO_DIAS) return `Escolha um período de até ${MAXIMO_DIAS} dias.`
  return undefined
}
