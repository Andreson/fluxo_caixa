import { useCallback, useMemo, useState } from 'react'
import { useAuth } from '../../auth/sessao'
import { useConsulta, useHttp } from '../../shared/api/contexto'
import { formatarData, formatarDataHora, formatarMoeda } from '../../shared/formato'
import { Falha } from '../../shared/ui/Falha'
import { lancamentosApi, type Lancamento } from './api'
import { resolverPendencia, usePendencia } from './pendencia'

export function LancamentosRecentesPage() {
  const gerente = useAuth().sessao?.perfil === 'GERENTE'
  const http = useHttp()
  const api = useMemo(() => lancamentosApi(http), [http])
  const [pagina, setPagina] = useState(0)
  const consulta = useConsulta(useCallback(() => api.recentes(pagina), [api, pagina]))
  const { conferirRecentes } = usePendencia()

  return (
    <>
      <p>{gerente ? 'Todos os lançamentos' : 'Seus lançamentos'} registrados nos últimos 7 dias.</p>

      {conferirRecentes && (
        <div role="alert" className="aviso">
          <p>
            Veja se o lançamento sem confirmação está na lista. Se não estiver, registre-o de novo.
          </p>
          <button type="button" className="secundario" onClick={resolverPendencia}>Já conferi</button>
        </div>
      )}

      {consulta.estado === 'carregando' && <p role="status">Carregando…</p>}
      {consulta.estado === 'falhou' && <Falha mensagem={consulta.mensagem} aoRepetir={consulta.repetir} />}
      {consulta.estado === 'pronta' && (
        <>
          {consulta.dados.items.length === 0 ? <p>Nenhum lançamento neste período.</p> : (
            <ul className="lancamentos" aria-label="Lançamentos recentes">
              {consulta.dados.items.map((l) => <Item key={l.id} lancamento={l} mostrarAutor={gerente} />)}
            </ul>
          )}
          {(pagina > 0 || consulta.dados.has_next) && (
            <nav aria-label="Páginas" className="acoes">
              <button type="button" className="secundario" disabled={pagina === 0} onClick={() => setPagina(pagina - 1)}>
                Mais novos
              </button>
              <span role="status">Página {pagina + 1}</span>
              <button
                type="button" className="secundario" disabled={!consulta.dados.has_next}
                onClick={() => setPagina(pagina + 1)}
              >
                Mais antigos
              </button>
            </nav>
          )}
        </>
      )}
    </>
  )
}

function Item({ lancamento: l, mostrarAutor }: { lancamento: Lancamento; mostrarAutor: boolean }) {
  const entrada = l.type === 'ENTRADA'
  return (
    <li>
      <div>
        <strong>{l.category.name}</strong>
        {l.status === 'ESTORNADO' && <span className="marca">Estornado</span>}
        {l.reversal_of_id && <span className="marca">Estorno</span>}
        {l.description && <p>{l.description}</p>}
        {l.reversal_reason && <p>Motivo: {l.reversal_reason}</p>}
        <p className="detalhe">
          {formatarData(l.transaction_date)} · {l.payment_method.description}
          {mostrarAutor && ` · ${l.created_by}`} · registrado em {formatarDataHora(l.created_at)}
        </p>
      </div>
      {/* O tipo vai em texto: a cor não pode ser a única indicação. */}
      <span className={entrada ? 'quantia entrada-valor' : 'quantia saida-valor'}>
        <span>{entrada ? 'Entrada' : 'Saída'}</span> {formatarMoeda(l.amount)}
      </span>
    </li>
  )
}
