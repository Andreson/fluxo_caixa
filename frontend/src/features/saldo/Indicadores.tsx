import { formatarData, formatarMoeda, somar } from '../../shared/formato'
import type { RelatorioSaldo } from './api'

/** Resumo do período. Com filtro não há saldo, só o resultado do recorte. */
export function Indicadores({ relatorio: { items, filtered } }: { relatorio: RelatorioSaldo }) {
  const ultimo = items.at(-1)
  if (!ultimo) return null
  const principal = filtered ? somar(items.map((i) => i.net)) : ultimo.closing_balance
  const quantidade = items.reduce((total, i) => total + i.count, 0)
  return (
    <dl className="indicadores">
      <div className="principal">
        <dt>{filtered ? 'Resultado do filtro' : `Saldo em ${formatarData(ultimo.period_end)}`}</dt>
        <dd>{principal === null ? 'Indisponível' : formatarMoeda(principal)}</dd>
      </div>
      <div className="entradas">
        <dt>Total de entradas</dt>
        <dd>{formatarMoeda(somar(items.map((i) => i.total_credits)))}</dd>
      </div>
      <div className="saidas">
        <dt>Total de saídas</dt>
        <dd>{formatarMoeda(somar(items.map((i) => i.total_debits)))}</dd>
      </div>
      <div className="movimentado">
        <dt>Total de lançamentos</dt>
        {/* Entradas mais saídas: o valor movimentado, e não o resultado. */}
        <dd>{formatarMoeda(somar(items.flatMap((i) => [i.total_credits, i.total_debits])))}</dd>
        <dd className="quantidade">
          {quantidade.toLocaleString('pt-BR')} {quantidade === 1 ? 'lançamento' : 'lançamentos'}, entradas + saídas
        </dd>
      </div>
    </dl>
  )
}
