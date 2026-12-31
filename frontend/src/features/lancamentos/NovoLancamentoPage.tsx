import { useCallback, useEffect, useMemo, useRef, useState, type FormEvent } from 'react'
import { Link } from 'react-router'
import { mensagemDe, useConsulta, useHttp } from '../../shared/api/contexto'
import { ProblemaApi, SituacaoNaoConfirmada } from '../../shared/api/httpClient'
import { diasAtras, formatarData, formatarMoeda, lerValor } from '../../shared/formato'
import { Falha } from '../../shared/ui/Falha'
import { lancamentosApi, type Categoria, type NovoLancamento, type Tipo } from './api'
import { CategoriasDialog } from './CategoriasDialog'
import {
  abrirPendencia, confirmarPendencia, manterPendencia, resolverPendencia, usePendencia, type Pendencia,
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
  const botaoReenviar = useRef<HTMLButtonElement>(null)
  const enviava = useRef(false)
  const [ativas, setAtivas] = useState<Categoria[]>()
  const [gerenciando, setGerenciando] = useState(false)
  const botaoCategorias = useRef<HTMLButtonElement>(null)
  const naoConfirmada = pendencia !== undefined && !enviando

  function focar(campo: Campo) {
    formulario.current?.querySelector<HTMLElement>(`[name="${campo}"]`)?.focus()
  }

  // O navegador tira o foco do que é desabilitado durante o envio; sem isto, o teclado volta ao início.
  useEffect(() => {
    if (enviava.current && !enviando) {
      if (naoConfirmada) botaoReenviar.current?.focus()
      else if (confirmado) focar('valor')
      else formulario.current?.querySelector<HTMLElement>('[type="submit"]')?.focus()
    }
    enviava.current = enviando
  }, [confirmado, enviando, naoConfirmada])

  // Só depois de o diálogo sair da página: enquanto ele está aberto, o resto não recebe foco.
  const abriuCategorias = useRef(false)
  useEffect(() => {
    if (abriuCategorias.current && !gerenciando) botaoCategorias.current?.focus()
    abriuCategorias.current = gerenciando
  }, [gerenciando])

  async function enviar(envio: Pendencia, reenvio: boolean) {
    setFalha(undefined)
    abrirPendencia(envio)
    try {
      confirmarPendencia(await api.registrar(envio.lancamento, envio.chave))
      formulario.current?.reset()
    } catch (erro) {
      // Num reenvio, uma recusa por acesso nada diz sobre o primeiro envio: a pendência continua.
      const semConclusao = erro instanceof SituacaoNaoConfirmada
        || (reenvio && erro instanceof ProblemaApi && [401, 403, 429].includes(erro.status))
      if (semConclusao) manterPendencia(envio)
      else resolverPendencia()
      if (!(erro instanceof SituacaoNaoConfirmada)) setFalha(mensagemDe(erro))
    }
  }

  function aoEnviar(evento: FormEvent<HTMLFormElement>) {
    evento.preventDefault()
    if (enviando || pendencia) return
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
    const primeiro = (['valor', 'data', 'categoria', 'meio'] as const).find((c) => novos[c])
    if (primeiro || !valor) {
      if (primeiro) focar(primeiro)
      return
    }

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
    erros[campo] && <span id={`erro-${campo}`} className="erro">{erros[campo]}</span>

  return (
    <>
      <p role="status" className={confirmado ? 'sucesso' : undefined}>
        {confirmado && (
          `${confirmado.type === 'ENTRADA' ? 'Entrada' : 'Saída'} de ${formatarMoeda(confirmado.amount)} `
          + `registrada em ${formatarData(confirmado.transaction_date)}.`
        )}
      </p>
      {falha && <p role="alert" className="aviso">{falha}</p>}

      {conferirRecentes && (
        <div role="alert" className="aviso">
          <p>
            Um lançamento anterior ficou sem confirmação. Confira os{' '}
            <Link to="/lancamentos">lançamentos recentes</Link> antes de registrar de novo.
          </p>
          <button type="button" className="secundario" onClick={resolverPendencia}>Já conferi</button>
        </div>
      )}

      {naoConfirmada && (
        <div role="alert" className="aviso">
          <p>
            <strong>Situação não confirmada.</strong> Não recebemos a resposta para{' '}
            {pendencia.lancamento.type === 'ENTRADA' ? 'a entrada' : 'a saída'} de{' '}
            {formatarMoeda(pendencia.lancamento.amount)}. Reenvie para confirmar; ela não será duplicada.
          </p>
          <div className="acoes">
            <button ref={botaoReenviar} type="button" onClick={() => void enviar(pendencia, true)}>Reenviar</button>
            <Link to="/lancamentos">Conferir lançamentos recentes</Link>
          </div>
        </div>
      )}

      <form ref={formulario} onSubmit={aoEnviar} noValidate className="formulario painel">
        <fieldset disabled={enviando || naoConfirmada} className="campos">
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
          <button type="submit">{enviando ? 'Registrando…' : 'Registrar'}</button>
        </fieldset>
      </form>

      {gerenciando && <CategoriasDialog aoMudar={setAtivas} aoFechar={() => setGerenciando(false)} />}
    </>
  )
}
