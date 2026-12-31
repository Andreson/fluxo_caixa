import { useEffect, useMemo, useState } from 'react'
import { mensagemDe, useHttp } from '../../shared/api/contexto'
import { ProblemaApi } from '../../shared/api/httpClient'
import { formatarAtualizacao, formatarData, FUSO } from '../../shared/formato'
import { exportacaoApi, type ConsultaSaldo, type Exportacao, type Formato } from './api'

const INTERVALO_MS = 2_000
const EM_ANDAMENTO: Exportacao['status'][] = ['PENDENTE', 'PROCESSANDO']

interface Pedido {
  /** Os filtros da tela podem mudar depois do pedido. */
  consulta: ConsultaSaldo
  exportacao?: Exportacao
  falha?: string
}

export function ExportacaoPanel({ consulta }: { consulta: ConsultaSaldo }) {
  const http = useHttp()
  const api = useMemo(() => exportacaoApi(http), [http])
  const [pedido, setPedido] = useState<Pedido>()
  const [formato, setFormato] = useState<Formato>('CSV')
  const [baixando, setBaixando] = useState(false)
  const { exportacao, falha } = pedido ?? {}
  const ocupado = !!pedido && !falha && (!exportacao || EM_ANDAMENTO.includes(exportacao.status))

  async function atualizar(de: ConsultaSaldo, buscar: () => Promise<Exportacao>, anterior?: Exportacao) {
    try {
      const nova = await buscar()
      setPedido({ consulta: de, exportacao: nova })
    } catch (erro) {
      setPedido({ consulta: de, ...(anterior && { exportacao: anterior }), falha: mensagemDe(erro) })
    }
  }

  // Cada resposta cria um novo pedido, que agenda a próxima consulta até a situação ser final.
  useEffect(() => {
    if (!pedido?.exportacao || pedido.falha || !EM_ANDAMENTO.includes(pedido.exportacao.status)) return
    const { consulta: de, exportacao: atual } = pedido
    const espera = setTimeout(() => void atualizar(de, () => api.situacao(atual.job_id), atual), INTERVALO_MS)
    return () => clearTimeout(espera)
  }, [api, pedido])

  // aria-disabled no lugar de disabled: o botão mantém o foco de quem usa o teclado.
  function solicitar() {
    if (ocupado || baixando) return
    setPedido({ consulta })
    void atualizar(consulta, () => api.solicitar(consulta, formato))
  }

  function verificar() {
    if (!pedido?.exportacao) return
    const { consulta: de, exportacao: atual } = pedido
    setPedido({ consulta: de, exportacao: atual })
    void atualizar(de, () => api.situacao(atual.job_id), atual)
  }

  async function baixar(de: ConsultaSaldo, atual: Exportacao) {
    if (baixando) return
    setBaixando(true)
    setPedido({ consulta: de, exportacao: atual })
    try {
      if (atual.format === 'PDF') abrir((await api.link(atual.job_id)).url)
      else salvar(await api.baixar(atual.job_id), `extrato-${de.de}-a-${de.ate}.csv`)
    } catch (erro) {
      // 410: o prazo venceu no servidor.
      if (erro instanceof ProblemaApi && erro.status === 410) {
        setPedido({ consulta: de, exportacao: { ...atual, status: 'EXPIRADA' } })
      } else {
        setPedido({ consulta: de, exportacao: atual, falha: mensagemDe(erro) })
      }
    } finally {
      setBaixando(false)
    }
  }

  const pronta = pedido && exportacao?.status === 'CONCLUIDA' ? { de: pedido.consulta, atual: exportacao } : undefined

  return (
    <section className="exportacao painel" aria-labelledby="exportacao-titulo">
      <h2 id="exportacao-titulo">Exportar extrato</h2>
      <p className="detalhe">Arquivo com os lançamentos do período e dos filtros consultados.</p>
      <fieldset className="opcoes">
        <legend>Formato</legend>
        <label><input type="radio" name="formato" checked={formato === 'CSV'} onChange={() => setFormato('CSV')} /> CSV (planilha)</label>
        <label><input type="radio" name="formato" checked={formato === 'PDF'} onChange={() => setFormato('PDF')} /> PDF</label>
      </fieldset>
      <div className="acoes">
        <button type="button" className="secundario" aria-disabled={ocupado} onClick={solicitar}>
          {ocupado ? 'Gerando…' : 'Gerar arquivo'}
        </button>
        {pronta && (
          <button type="button" aria-disabled={baixando} onClick={() => void baixar(pronta.de, pronta.atual)}>
            {baixando ? 'Baixando…' : 'Baixar arquivo'}
          </button>
        )}
      </div>
      <p role="status">{pedido && !falha && descrever(pedido)}</p>
      {falha && (
        <div role="alert" className="aviso">
          <p>{falha}</p>
          {exportacao && EM_ANDAMENTO.includes(exportacao.status) && (
            <button type="button" className="secundario" onClick={verificar}>Verificar de novo</button>
          )}
        </div>
      )}
    </section>
  )
}

function descrever({ consulta: { de, ate, tipo, categoria, meio }, exportacao }: Pedido): string {
  const extrato = `Extrato${exportacao ? ` em ${exportacao.format}` : ''} de ${formatarData(de)} a ${formatarData(ate)}${tipo || categoria || meio ? ', com filtros' : ''}`
  switch (exportacao?.status) {
    case undefined:
    case 'PENDENTE': return `${extrato}: na fila.`
    case 'PROCESSANDO': return `${extrato}: em processamento.`
    case 'CONCLUIDA': {
      const prazo = exportacao.expires_at ? `, disponível até ${formatarAtualizacao(exportacao.expires_at, FUSO)}` : ''
      const aviso = exportacao.format === 'PDF' ? ' Quem tiver o link do arquivo pode abri-lo até esse horário.' : ''
      return `${extrato}: pronto${prazo}.${aviso}`
    }
    case 'FALHOU': return `${extrato}: não foi possível gerar. Gere de novo.`
    case 'EXPIRADA': return `${extrato}: o prazo de 15 minutos terminou. Gere de novo.`
  }
}

/** Em outra aba, um erro do armazenamento não tira a pessoa da aplicação. */
function abrir(endereco: string) {
  const link = document.createElement('a')
  link.href = endereco
  link.target = '_blank'
  link.rel = 'noopener noreferrer'
  link.click()
}

/** O download exige o token, por isso não pode ser um link comum. */
function salvar(arquivo: Blob, nome: string) {
  const endereco = URL.createObjectURL(arquivo)
  const link = document.createElement('a')
  link.href = endereco
  link.download = nome
  link.click()
  // O navegador começa a ler depois do clique.
  setTimeout(() => URL.revokeObjectURL(endereco), 10_000)
}
