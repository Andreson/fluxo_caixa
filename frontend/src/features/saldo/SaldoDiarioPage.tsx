import { useCallback, useMemo, useState } from 'react'
import { useConsulta, useHttp } from '../../shared/api/contexto'
import { diasAtras, formatarAtualizacao, formatarMoeda } from '../../shared/formato'
import { Falha } from '../../shared/ui/Falha'
import { formatarPeriodo, saldoApi, type Atualidade, type ConsultaSaldo, type RelatorioSaldo } from './api'
import { ExportacaoPanel } from './ExportacaoPanel'
import { FiltrosSaldo } from './FiltrosSaldo'
import { GraficoFluxo } from './GraficoFluxo'
import { Indicadores } from './Indicadores'
import { SaldoAlteradoAviso } from './SaldoAlteradoAviso'

export function SaldoDiarioPage() {
  const http = useHttp()
  const api = useMemo(() => saldoApi(http), [http])
  const [filtros, setFiltros] = useState<ConsultaSaldo>(() => ({
    de: diasAtras(7), ate: diasAtras(0), agrupar: 'DAY', tipo: '', categoria: '', meio: '',
  }))
  const consulta = useConsulta(useCallback(() => api.diario(filtros), [api, filtros]))

  return (
    <>
      <FiltrosSaldo inicial={filtros} aoConsultar={setFiltros} />
      {consulta.estado === 'carregando' && <p role="status">Carregando…</p>}
      {consulta.estado === 'falhou' && <Falha mensagem={consulta.mensagem} aoRepetir={consulta.repetir} />}
      {consulta.estado === 'pronta' && (
        <>
          <Situacao atualidade={consulta.dados.freshness} />
          <Indicadores relatorio={consulta.dados} />
          <SaldoAlteradoAviso relatorio={consulta.dados} />
          {consulta.dados.filtered && <p>Com filtro, aparecem só os totais do recorte, sem saldo.</p>}
          <GraficoFluxo relatorio={consulta.dados} />
          <Tabela relatorio={consulta.dados} agrupado={filtros.agrupar !== 'DAY'} />
        </>
      )}
      <ExportacaoPanel consulta={filtros} />
    </>
  )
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

function Tabela({ relatorio: { items, filtered }, agrupado }: { relatorio: RelatorioSaldo; agrupado: boolean }) {
  return (
    // Em telas estreitas a tabela rola aqui dentro; o foco permite rolar pelo teclado.
    <div className="painel rolagem" role="region" aria-label={filtered ? 'Totais do filtro' : 'Saldo por período'} tabIndex={0}>
      <table>
        <thead>
          <tr>
            <th scope="col">{agrupado ? 'Período' : 'Dia'}</th>
            {!filtered && <th scope="col">Abertura</th>}
            <th scope="col">Entradas</th>
            <th scope="col">Saídas</th>
            <th scope="col">{filtered ? 'Resultado' : 'Fechamento'}</th>
            <th scope="col">Lançamentos</th>
          </tr>
        </thead>
        <tbody>
          {items.toReversed().map((i) => (
            <tr key={i.period_start}>
              <th scope="row">
                {formatarPeriodo(i)}
                {i.changed_after_close && <span className="marca">Alterado</span>}
              </th>
              {!filtered && <td><Quantia valor={i.opening_balance} /></td>}
              <td><Quantia valor={i.total_credits} /></td>
              <td><Quantia valor={i.total_debits} /></td>
              <td className="fechamento"><Quantia valor={filtered ? i.net : i.closing_balance} /></td>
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
