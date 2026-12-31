import { formatarData, formatarDataHora, formatarMoeda } from '../../shared/formato'
import { formatarPeriodo, type RelatorioSaldo } from './api'

/** Dias já encerrados que mudaram por lançamento retroativo, com as causas (FR-016). */
export function SaldoAlteradoAviso({ relatorio: { items, filtered } }: { relatorio: RelatorioSaldo }) {
  const alterados = items.filter((i) => i.changed_after_close)
  if (alterados.length === 0) return null
  // O mesmo lançamento altera todos os dias seguintes, mas é uma causa só.
  const causas = [...new Map(alterados.flatMap((i) => i.late_transactions).map((l) => [l.id, l])).values()]

  return (
    <section className="aviso" aria-labelledby="saldo-alterado">
      <h2 id="saldo-alterado">{filtered ? 'Totais alterados' : 'Saldo alterado'} depois do encerramento</h2>
      <p>Lançamentos retroativos mudaram: {alterados.map(formatarPeriodo).join(', ')}.</p>
      <details>
        <summary>{causas.length === 1 ? 'Ver o lançamento' : `Ver os ${causas.length} lançamentos`}</summary>
        <ul>
          {causas.map((l) => (
            <li key={l.id}>
              {l.type === 'ENTRADA' ? 'Entrada' : 'Saída'} de {formatarMoeda(l.amount)} com data de{' '}
              {formatarData(l.transaction_date)}, registrada em {formatarDataHora(l.created_at)}
            </li>
          ))}
        </ul>
      </details>
    </section>
  )
}
