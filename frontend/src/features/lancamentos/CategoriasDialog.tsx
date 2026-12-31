import { useCallback, useEffect, useMemo, useRef, useState, type FormEvent } from 'react'
import { mensagemDe, useHttp } from '../../shared/api/contexto'
import { ServicoIndisponivel } from '../../shared/api/httpClient'
import { lancamentosApi, type Categoria } from './api'

interface Props {
  /** Recebe as ativas a cada mudança, para o formulário não perder o que já foi digitado. */
  aoMudar(ativas: Categoria[]): void
  aoFechar(): void
}

const SEM_RESPOSTA = 'Não recebemos a resposta. Confira na lista se a mudança foi feita.'

export function CategoriasDialog({ aoMudar, aoFechar }: Props) {
  const http = useHttp()
  const api = useMemo(() => lancamentosApi(http), [http])
  const dialogo = useRef<HTMLDialogElement>(null)
  const campo = useRef<HTMLInputElement>(null)
  const proximoFoco = useRef<string>(undefined)
  const [lista, setLista] = useState<Categoria[]>()
  const [nome, setNome] = useState('')
  const [erro, setErro] = useState<string>()
  const [falha, setFalha] = useState<string>()
  const [mensagem, setMensagem] = useState<string>()
  const [confirmando, setConfirmando] = useState<string>()
  const [ocupado, setOcupado] = useState(false)

  useEffect(() => {
    const atual = dialogo.current
    atual?.showModal()
    campo.current?.focus()
    return () => atual?.close()
  }, [])

  // O botão usado some da linha; sem isto, o teclado voltaria ao início.
  useEffect(() => {
    if (proximoFoco.current) document.getElementById(proximoFoco.current)?.focus()
    proximoFoco.current = undefined
  }, [confirmando, mensagem, falha])

  const carregar = useCallback(async () => {
    const todas = await api.categorias()
    // Ativas primeiro; dentro de cada grupo vale a ordem alfabética da API.
    setLista(todas.toSorted((a, b) => Number(b.active) - Number(a.active)))
    return todas
  }, [api])

  const recarregar = useCallback(() => {
    setFalha(undefined)
    carregar().catch((e: unknown) => setFalha(mensagemDe(e)))
  }, [carregar])
  useEffect(recarregar, [recarregar])

  async function executar(acao: () => Promise<unknown>, sucesso: string): Promise<boolean> {
    setOcupado(true)
    setFalha(undefined)
    setMensagem(undefined)
    let feito = false
    try {
      await acao()
      feito = true
      setMensagem(sucesso)
    } catch (e) {
      setFalha(e instanceof ServicoIndisponivel ? SEM_RESPOSTA : mensagemDe(e))
    }
    try {
      aoMudar((await carregar()).filter((c) => c.active))
    } catch (e) {
      setFalha(mensagemDe(e))
    }
    setOcupado(false)
    return feito
  }

  async function criar(evento: FormEvent) {
    evento.preventDefault()
    if (ocupado) return
    const texto = nome.trim()
    setErro(texto ? undefined : 'Informe o nome da categoria.')
    campo.current?.focus()
    if (texto && await executar(() => api.criarCategoria(texto), `Categoria ${texto} criada.`)) setNome('')
  }

  async function inativar({ id, name }: Categoria) {
    if (ocupado) return
    await executar(() => api.inativarCategoria(id), `Categoria ${name} inativada.`)
    proximoFoco.current = 'categorias-titulo'
    setConfirmando(undefined)
  }

  function pedirConfirmacao(id: string | undefined, foco: string) {
    proximoFoco.current = foco
    setConfirmando(id)
  }

  return (
    <dialog
      ref={dialogo}
      aria-labelledby="categorias-titulo"
      onCancel={(e) => {
        e.preventDefault()
        aoFechar()
      }}
    >
      <h2 id="categorias-titulo" tabIndex={-1}>Categorias</h2>
      <form onSubmit={(e) => void criar(e)} noValidate>
        <div className="campo">
          <label>
            Nova categoria
            <input
              ref={campo} value={nome} maxLength={120} autoComplete="off" onChange={(e) => setNome(e.target.value)}
              aria-invalid={!!erro} aria-describedby={erro ? 'erro-categoria-nova' : undefined}
            />
          </label>
          {erro && <span id="erro-categoria-nova" className="erro">{erro}</span>}
          <button type="submit" aria-disabled={ocupado}>Criar</button>
        </div>
      </form>
      <p role="status" className={mensagem ? 'sucesso' : undefined}>{mensagem}</p>
      {falha && (
        <div role="alert" className="aviso">
          <p>{falha}</p>
          {!lista && <button type="button" className="secundario" onClick={recarregar}>Tentar de novo</button>}
        </div>
      )}
      {!lista && !falha && <p role="status">Carregando…</p>}
      {lista && (
        <ul className="categorias" aria-label="Categorias cadastradas">
          {lista.map((c) => (
            <li key={c.id}>
              <span>{c.name}{!c.active && <span className="marca">Inativa</span>}</span>
              {c.active && confirmando !== c.id && (
                <button
                  id={`inativar-${c.id}`} type="button" className="secundario" aria-label={`Inativar ${c.name}`}
                  onClick={() => pedirConfirmacao(c.id, 'confirmar-inativacao')}
                >
                  Inativar
                </button>
              )}
              {c.active && confirmando === c.id && (
                <div className="confirmacao">
                  <p id="aviso-inativacao">Não dá para reativar nem criar outra com o mesmo nome. O histórico não muda.</p>
                  <div className="acoes">
                    <button
                      id="confirmar-inativacao" type="button" aria-describedby="aviso-inativacao" aria-disabled={ocupado}
                      onClick={() => void inativar(c)}
                    >
                      Confirmar inativação
                    </button>
                    <button
                      type="button" className="secundario"
                      onClick={() => pedirConfirmacao(undefined, `inativar-${c.id}`)}
                    >
                      Voltar
                    </button>
                  </div>
                </div>
              )}
            </li>
          ))}
        </ul>
      )}
      <button type="button" className="secundario" onClick={aoFechar}>Fechar</button>
    </dialog>
  )
}
