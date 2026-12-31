import { formatarData, formatarMoeda, somar } from '../../shared/formato'
import type { RelatorioSaldo } from './api'

/** Resumo do período. Com filtro não há saldo, só o resultado do recorte. */
export function Indicadores({ relatorio: { items, filtered } }: { relatorio: RelatorioSaldo }) {
  const ultimo = items.at(-1)
  if (!ultimo) return null
  const principal = filtered ? somar(items.map((i) => i.net)) : ultimo.closing_balance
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
      <div>
        <dt>Total de lançamentos</dt>
        <dd>{items.reduce((total, i) => total + i.count, 0).toLocaleString('pt-BR')}</dd>
      </div>
    </dl>
  )
}
