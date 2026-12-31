import { useCallback, useEffect, useMemo, useRef, useState, type FormEvent } from 'react'
import { Link } from 'react-router'
import { mensagemDe, useConsulta, useHttp } from '../../shared/api/contexto'
import { ProblemaApi, SituacaoNaoConfirmada } from '../../shared/api/httpClient'
import { diasAtras, formatarData, formatarMoeda, lerValor } from '../../shared/formato'
import { Falha } from '../../shared/ui/Falha'
import { ResultadoDialog } from '../../shared/ui/ResultadoDialog'
import { lancamentosApi, type Categoria, type NovoLancamento, type Tipo } from './api'
import { CategoriasDialog } from './CategoriasDialog'
import {
  abrirPendencia, confirmarPendencia, dispensarConfirmacao, manterPendencia, resolverPendencia, usePendencia, type Pendencia,
} from './pendencia'

type Campo = 'valor' | 'data' | 'categoria' | 'meio'

export function NovoLancamentoPage() {
  const http = useHttp()
  const api = useMemo(() => lancamentosApi(http), [http])
  const cadastros = useConsulta(
    useCallback(async () => {
      const [categorias, meios] = await Promise.all([api.categoriasAtivas(), api.meiosPagamento()])
      return { categorias, meios }
    }, [api]),
  )
  const { pendencia, enviando, confirmado, conferirRecentes } = usePendencia()
  const [erros, setErros] = useState<Partial<Record<Campo, string>>>({})
  const [falha, setFalha] = useState<string>()
  const formulario = useRef<HTMLFormElement>(null)
  /** Popup da situação não confirmada; fechado, o mesmo aviso fica na página. */
  const [popupPendencia, setPopupPendencia] = useState(false)
  const [ativas, setAtivas] = useState<Categoria[]>()
  const [gerenciando, setGerenciando] = useState(false)
  const botaoCategorias = useRef<HTMLButtonElement>(null)
  const naoConfirmada = pendencia !== undefined && !enviando

  // Só depois de o diálogo sair da página: enquanto ele está aberto, o resto não recebe foco.
  const abriuCategorias = useRef(false)
  useEffect(() => {
    if (abriuCategorias.current && !gerenciando) botaoCategorias.current?.focus()
    abriuCategorias.current = gerenciando
  }, [gerenciando])

  /** Mantém o tipo escolhido: voltar para Entrada mudaria a cor da opção marcada. */
  function limpar() {
    const tipo = formulario.current?.querySelector<HTMLInputElement>('[name="tipo"]:checked')
    formulario.current?.reset()
    if (tipo) tipo.checked = true
  }

  function reenviar(envio: Pendencia) {
    setPopupPendencia(false)
    void enviar(envio, true)
  }

  async function enviar(envio: Pendencia, reenvio: boolean) {
    setFalha(undefined)
    abrirPendencia(envio)
    try {
      confirmarPendencia(await api.registrar(envio.lancamento, envio.chave))
      limpar()
    } catch (erro) {
      // Num reenvio, uma recusa por acesso nada diz sobre o primeiro envio: a pendência continua.
      const semConclusao = erro instanceof SituacaoNaoConfirmada
        || (reenvio && erro instanceof ProblemaApi && [401, 403, 429].includes(erro.status))
      if (semConclusao) {
        manterPendencia(envio)
        setPopupPendencia(true)
      } else resolverPendencia()
      if (!(erro instanceof SituacaoNaoConfirmada)) setFalha(mensagemDe(erro))
    }
  }

  function aoEnviar(evento: FormEvent<HTMLFormElement>) {
    evento.preventDefault()
    if (enviando) return
    if (pendencia) {
      setPopupPendencia(true)
      return
    }
    const dados = new FormData(evento.currentTarget)
    const texto = (nome: string) => String(dados.get(nome) ?? '').trim()
    const valor = lerValor(texto('valor'))
    const data = texto('data')

    const novos: Partial<Record<Campo, string>> = {}
    if (!valor) novos.valor = 'Informe um valor maior que zero, com até 2 casas decimais. Exemplo: 150,00.'
    if (data < diasAtras(7) || data > diasAtras(0)) novos.data = 'Escolha uma data de hoje até 7 dias atrás.'
    if (!texto('categoria')) novos.categoria = 'Escolha uma categoria.'
    if (!texto('meio')) novos.meio = 'Escolha um meio de pagamento.'
    setErros(novos)
    if (!valor || Object.keys(novos).length > 0) return

    const lancamento: NovoLancamento = {
      type: texto('tipo') as Tipo,
      amount: valor,
      transaction_date: data,
      category_id: texto('categoria'),
      payment_method_id: texto('meio'),
      ...(texto('descricao') && { description: texto('descricao') }),
    }
    void enviar({ lancamento, chave: crypto.randomUUID() }, false)
  }

  if (cadastros.estado === 'carregando') return <p role="status">Carregando…</p>
  if (cadastros.estado === 'falhou') return <Falha mensagem={cadastros.mensagem} aoRepetir={cadastros.repetir} />

  const { meios } = cadastros.dados
  const categorias = ativas ?? cadastros.dados.categorias
  const erro = (campo: Campo) => ({
    'aria-invalid': erros[campo] ? true : undefined,
    'aria-describedby': erros[campo] ? `erro-${campo}` : undefined,
  })
  const mensagemErro = (campo: Campo) =>
    erros[campo] && <span id={`erro-${campo}`} role="alert" className="erro">{erros[campo]}</span>

  return (
    <>
      {conferirRecentes && (
        <div role="alert" className="aviso">
          <p>
            Um lançamento anterior ficou sem confirmação. Confira os{' '}
            <Link to="/lancamentos">lançamentos recentes</Link> antes de registrar de novo.
          </p>
          <button type="button" className="secundario" onClick={resolverPendencia}>Já conferi</button>
        </div>
      )}

      {naoConfirmada && !popupPendencia && (
        <div role="alert" className="aviso">
          <p><strong>Situação não confirmada.</strong> {textoPendencia(pendencia)}</p>
          <div className="acoes">
            <button type="button" onClick={() => reenviar(pendencia)}>Reenviar</button>
            <Link to="/lancamentos">Conferir lançamentos recentes</Link>
          </div>
        </div>
      )}

      <form ref={formulario} onSubmit={aoEnviar} noValidate className="formulario painel">
        <fieldset className="campos">
          <legend className="oculto">Dados do lançamento</legend>
          <fieldset className="opcoes">
            <legend>Tipo</legend>
            <label className="entradas"><input type="radio" name="tipo" value="ENTRADA" defaultChecked /> Entrada</label>
            <label className="saidas"><input type="radio" name="tipo" value="SAIDA" /> Saída</label>
          </fieldset>
          <div className="campo destaque">
            <label>
              Valor (R$)
              <input name="valor" inputMode="decimal" autoComplete="off" required {...erro('valor')} />
            </label>
            {mensagemErro('valor')}
          </div>
          <div className="campo">
            <label>
              Data
              <input
                type="date" name="data" defaultValue={diasAtras(0)} min={diasAtras(7)} max={diasAtras(0)}
                required {...erro('data')}
              />
            </label>
            {mensagemErro('data')}
          </div>
          <div className="campo">
            <label>
              Categoria
              <select name="categoria" defaultValue="" required {...erro('categoria')}>
                <option value="">Escolha</option>
                {categorias.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
              </select>
            </label>
            {mensagemErro('categoria')}
            <button ref={botaoCategorias} type="button" className="secundario" onClick={() => setGerenciando(true)}>
              Gerenciar categorias
            </button>
          </div>
          <div className="campo">
            <label>
              Meio de pagamento
              <select name="meio" defaultValue="" required {...erro('meio')}>
                <option value="">Escolha</option>
                {meios.map((m) => <option key={m.id} value={m.id}>{m.description}</option>)}
              </select>
            </label>
            {mensagemErro('meio')}
          </div>
          <div className="campo">
            <label>
              Descrição (opcional)
              <input name="descricao" maxLength={200} autoComplete="off" />
            </label>
          </div>
          <button type="submit" aria-disabled={enviando}>{enviando ? 'Registrando…' : 'Registrar'}</button>
        </fieldset>
      </form>

      {confirmado && (
        <ResultadoDialog tom="sucesso" titulo="Lançamento registrado" aoFechar={dispensarConfirmacao}>
          <p className={`quantia ${confirmado.type === 'ENTRADA' ? 'entrada-valor' : 'saida-valor'}`}>
            {formatarMoeda(confirmado.amount)}
          </p>
          <p>
            {confirmado.type === 'ENTRADA' ? 'Entrada' : 'Saída'} registrada em{' '}
            {formatarData(confirmado.transaction_date)}
          </p>
          <p className="detalhe">{confirmado.category.name} · {confirmado.payment_method.description}</p>
        </ResultadoDialog>
      )}
      {falha && !naoConfirmada && (
        <ResultadoDialog tom="aviso" titulo="Lançamento não registrado" aoFechar={() => setFalha(undefined)}>
          <p>{falha}</p>
          <p className="detalhe">Os dados continuam no formulário.</p>
        </ResultadoDialog>
      )}
      {naoConfirmada && popupPendencia && (
        <ResultadoDialog
          tom="aviso" titulo="Situação não confirmada" fechar="Fechar" aoFechar={() => setPopupPendencia(false)}
          acoes={<>
            <button type="button" onClick={() => reenviar(pendencia)}>Reenviar</button>
            <Link to="/lancamentos">Conferir lançamentos recentes</Link>
          </>}
        >
          {falha && <p>{falha}</p>}
          <p>{textoPendencia(pendencia)}</p>
        </ResultadoDialog>
      )}

      {gerenciando && <CategoriasDialog aoMudar={setAtivas} aoFechar={() => setGerenciando(false)} />}
    </>
  )
}

const textoPendencia = ({ lancamento: l }: Pendencia) =>
  `Não recebemos a resposta para ${l.type === 'ENTRADA' ? 'a entrada' : 'a saída'} de ${formatarMoeda(l.amount)}. `
  + 'Reenvie para confirmar; ela não será duplicada.'
