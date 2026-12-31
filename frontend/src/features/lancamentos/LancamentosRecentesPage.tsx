import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useAuth } from '../../auth/sessao'
import { useConsulta, useHttp } from '../../shared/api/contexto'
import { formatarData, formatarDataHora, formatarMoeda } from '../../shared/formato'
import { Falha } from '../../shared/ui/Falha'
import { Icone } from '../../shared/ui/Icone'
import { lancamentosApi, type Lancamento } from './api'
import { EstornoDialog } from './EstornoDialog'
import { resolverPendencia, usePendencia } from './pendencia'

export function LancamentosRecentesPage() {
  const gerente = useAuth().sessao?.perfil === 'GERENTE'
  const http = useHttp()
  const api = useMemo(() => lancamentosApi(http), [http])
  const [pagina, setPagina] = useState(0)
  const consulta = useConsulta(useCallback(() => api.recentes(pagina), [api, pagina]))
  const { conferirRecentes } = usePendencia()
  const [original, setOriginal] = useState<Lancamento>()
  const [estorno, setEstorno] = useState<Lancamento>()
  const mensagem = useRef<HTMLParagraphElement>(null)
  const focoAoFechar = useRef<HTMLElement>(null)

  // Só depois de o diálogo sair da página: enquanto ele está aberto, o resto não recebe foco.
  useEffect(() => {
    if (!original) focoAoFechar.current?.focus()
  }, [original])

  function abrirEstorno(lancamento: Lancamento, botao: HTMLElement) {
    focoAoFechar.current = botao
    setEstorno(undefined)
    setOriginal(lancamento)
  }

  /** Ao recarregar, o botão de origem deixa de existir, e o foco vai para a mensagem. */
  function fecharEstorno(recarregar: boolean) {
    setOriginal(undefined)
    if (recarregar) {
      focoAoFechar.current = mensagem.current
      consulta.repetir()
    }
  }

  return (
    <>
      <p className="detalhe">{gerente ? 'Todos os lançamentos' : 'Seus lançamentos'} registrados nos últimos 7 dias.</p>
      <p ref={mensagem} role="status" tabIndex={-1} className={estorno ? 'sucesso' : undefined}>
        {estorno && `Estorno de ${formatarMoeda(estorno.amount)} registrado em ${formatarData(estorno.transaction_date)}.`}
      </p>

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
              {consulta.dados.items.map((l) => (
                <Item key={l.id} lancamento={l} mostrarAutor={gerente} aoEstornar={gerente ? abrirEstorno : undefined} />
              ))}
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

      {original && (
        <EstornoDialog
          original={original}
          estornar={(motivo, chave) => api.estornar(original.id, motivo, chave)}
          aoConcluir={(gravado) => {
            setEstorno(gravado)
            fecharEstorno(true)
          }}
          aoFechar={fecharEstorno}
        />
      )}
    </>
  )
}

interface ItemProps {
  lancamento: Lancamento
  mostrarAutor: boolean
  aoEstornar?: ((lancamento: Lancamento, botao: HTMLElement) => void) | undefined
}

function Item({ lancamento: l, mostrarAutor, aoEstornar }: ItemProps) {
  const entrada = l.type === 'ENTRADA'
  const estornavel = l.status === 'LIQUIDADO' && !l.reversal_of_id
  return (
    <li>
      <span className={entrada ? 'sentido entradas' : 'sentido saidas'}><Icone nome={entrada ? 'entrada' : 'saida'} /></span>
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
      {aoEstornar && estornavel && (
        <button
          type="button" className="secundario" onClick={(e) => aoEstornar(l, e.currentTarget)}
          aria-label={`Estornar ${entrada ? 'entrada' : 'saída'} de ${formatarMoeda(l.amount)}, ${l.category.name}`}
        >
          Estornar
        </button>
      )}
    </li>
  )
}
