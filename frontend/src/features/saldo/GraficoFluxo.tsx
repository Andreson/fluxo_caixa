import { useState, type CSSProperties } from 'react'
import { formatarMoeda } from '../../shared/formato'
import { formatarPeriodo, type RelatorioSaldo } from './api'

const compacto = new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'BRL', notation: 'compact', maximumFractionDigits: 1 })

/** Entradas acima da linha e saídas abaixo, na mesma escala. Os valores exatos estão na tabela. */
export function GraficoFluxo({ relatorio: { items } }: { relatorio: RelatorioSaldo }) {
  const [ativo, setAtivo] = useState<number>()
  // Number serve só para a altura das barras; nenhum valor exibido passa por ele, exceto o topo da escala.
  const maior = Math.max(...items.map((i) => Math.max(Number(i.total_credits), Number(i.total_debits))))
  if (items.length < 2 || !(maior > 0)) return null

  const escala = arredondar(maior)
  const altura = (valor: string) => ({ '--altura': `${(Number(valor) / escala) * 100}%` }) as CSSProperties
  const passo = Math.ceil(items.length / 8)
  const item = ativo === undefined ? undefined : items[ativo]

  return (
    <figure className="painel grafico">
      <figcaption>
        <h2>Entradas e saídas</h2>
        <p className="legenda" aria-hidden="true">
          {item && <strong>{formatarPeriodo(item)}</strong>}
          <span className="entradas">Entradas {item && formatarMoeda(item.total_credits)}</span>
          <span className="saidas">Saídas {item && formatarMoeda(item.total_debits)}</span>
        </p>
      </figcaption>
      <div
        className="plotagem" role="img" onPointerLeave={() => setAtivo(undefined)}
        aria-label="Gráfico de entradas e saídas por período. Os valores estão na tabela a seguir."
      >
        <span className="escala topo-escala">{compacto.format(escala)}</span>
        <span className="escala zero-escala">0</span>
        <span className="escala base-escala">{compacto.format(escala)}</span>
        <div className="colunas">
          {items.map((i, n) => (
            <div
              key={i.period_start} className={n === ativo ? 'coluna ativa' : 'coluna'}
              onPointerEnter={() => setAtivo(n)} onPointerDown={() => setAtivo(n)}
            >
              <span className="acima"><i style={altura(i.total_credits)} /></span>
              <span className="abaixo"><i style={altura(i.total_debits)} /></span>
              <span className="rotulo">
                {(items.length - 1 - n) % passo === 0 && i.period_start.slice(5).split('-').reverse().join('/')}
              </span>
            </div>
          ))}
        </div>
      </div>
    </figure>
  )
}

/** Próximo valor "redondo": 1, 2, 5 ou 10 vezes uma potência de dez. */
function arredondar(valor: number): number {
  const potencia = 10 ** Math.floor(Math.log10(valor))
  return [1, 2, 5, 10].map((m) => m * potencia).find((t) => t >= valor) ?? valor
}
