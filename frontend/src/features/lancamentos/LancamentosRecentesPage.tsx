import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useAuth } from '../../auth/sessao'
import { useConsulta, useHttp } from '../../shared/api/contexto'
import { formatarData, formatarMoeda } from '../../shared/formato'
import { Falha } from '../../shared/ui/Falha'
import { lancamentosApi, type Lancamento } from './api'
import { useCapacidade } from './capacidade'
import { CartaoLancamento } from './CartaoLancamento'
import { EstornoDialog } from './EstornoDialog'
import { resolverPendencia, usePendencia } from './pendencia'

export function LancamentosRecentesPage() {
  const gerente = useAuth().sessao?.perfil === 'GERENTE'
  const http = useHttp()
  const api = useMemo(() => lancamentosApi(http), [http])
  const { conferirRecentes } = usePendencia()
  const [original, setOriginal] = useState<Lancamento>()
  const [estorno, setEstorno] = useState<Lancamento>()
  const lista = useRef<HTMLDivElement>(null)
  const tamanho = useCapacidade(lista, original !== undefined, `${conferirRecentes}${estorno?.id ?? ''}`)
  const [posicao, setPosicao] = useState(0)
  // Guardar a posição, e não a página, mantém o mesmo trecho à vista quando a tela muda de tamanho.
  const pagina = tamanho ? Math.floor(posicao / tamanho) : 0
  const consulta = useConsulta(useCallback(
    () => tamanho ? api.recentes(pagina, tamanho) : new Promise<never>(() => {}), [api, pagina, tamanho]))
  const irPara = (nova: number) => setPosicao(nova * (tamanho ?? 0))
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

      <div ref={lista} className="recentes">
        {consulta.estado === 'carregando' && <p role="status">Carregando…</p>}
        {consulta.estado === 'falhou' && <Falha mensagem={consulta.mensagem} aoRepetir={consulta.repetir} />}
        {consulta.estado === 'pronta' && (
          <>
            {consulta.dados.items.length === 0 ? <p>Nenhum lançamento neste período.</p> : (
              <ul className="lancamentos" aria-label="Lançamentos recentes">
                {consulta.dados.items.map((l) => (
                  <CartaoLancamento
                    key={l.id} lancamento={l} mostrarAutor={gerente} aoEstornar={gerente ? abrirEstorno : undefined}
                  />
                ))}
              </ul>
            )}
            {(pagina > 0 || consulta.dados.has_next) && (
              <nav aria-label="Páginas" className="acoes">
                <button type="button" className="secundario" disabled={pagina === 0} onClick={() => irPara(pagina - 1)}>
                  Mais novos
                </button>
                <span role="status">Página {pagina + 1}</span>
                <button
                  type="button" className="secundario" disabled={!consulta.dados.has_next}
                  onClick={() => irPara(pagina + 1)}
                >
                  Mais antigos
                </button>
              </nav>
            )}
          </>
        )}
      </div>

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
