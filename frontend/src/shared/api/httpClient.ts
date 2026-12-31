/** Erro devolvido pela API no formato RFC 7807. */
export class ProblemaApi extends Error {
  override name = 'ProblemaApi'
  constructor(
    readonly status: number,
    readonly titulo: string,
    readonly detalhe: string,
    readonly tipo?: string,
    /** Campo do formulário a que a recusa se refere. */
    readonly campo?: string,
  ) {
    super(detalhe)
  }
}

/** A consulta não teve resposta. A tela informa a indisponibilidade e nunca mostra zero no lugar. */
export class ServicoIndisponivel extends Error {
  override name = 'ServicoIndisponivel'
  constructor() {
    super('Serviço indisponível. Tente de novo em instantes.')
  }
}

/**
 * Uma gravação foi enviada, mas não se sabe se foi concluída. O reenvio precisa usar a mesma
 * chave de idempotência; com outra, o lançamento poderia ser duplicado.
 */
export class SituacaoNaoConfirmada extends Error {
  override name = 'SituacaoNaoConfirmada'
  constructor(readonly chaveIdempotencia: string) {
    super('Situação não confirmada. Reenvie para confirmar; o lançamento não será duplicado.')
  }
}

interface Configuracao {
  obterToken(): string | undefined
  aoPerderSessao(): void
  buscar?: typeof fetch
  tempoLimiteMs?: number
}

export interface HttpClient {
  obter<T>(caminho: string, parametros?: Record<string, string | undefined>): Promise<T>
  /** A chave vem de quem chama, que a mantém entre as tentativas. */
  gravar<T>(caminho: string, corpo: unknown, chaveIdempotencia: string): Promise<T>
  /** Só para operações sem valor financeiro, que podem ser repetidas sem dano. Lançamentos usam `gravar`. */
  executar<T>(caminho: string, corpo?: unknown): Promise<T>
  remover(caminho: string): Promise<void>
  baixar(caminho: string): Promise<Blob>
}

/** Um extrato de 90 dias pode demorar mais que uma consulta. */
const TEMPO_DOWNLOAD_MS = 120_000

export function criarHttpClient(config: Configuracao): HttpClient {
  const { obterToken, aoPerderSessao, buscar = (...a) => fetch(...a), tempoLimiteMs = 15_000 } = config

  async function enviar<T>(
    caminho: string, opcoes: RequestInit, semResposta: () => Error,
    ler: (r: Response) => Promise<unknown> = lerJson, limiteMs = tempoLimiteMs,
  ): Promise<T> {
    const headers = new Headers(opcoes.headers)
    if (!headers.has('Accept')) headers.set('Accept', 'application/json, application/problem+json')
    const token = obterToken()
    if (token) headers.set('Authorization', `Bearer ${token}`)

    let resposta: Response
    let corpo: unknown
    try {
      resposta = await buscar(caminho, {
        ...opcoes,
        headers,
        cache: 'no-store',
        credentials: 'omit',
        signal: AbortSignal.timeout(limiteMs),
      })
      // Dentro do try: a conexão também pode cair no meio da resposta.
      corpo = await (resposta.ok ? ler(resposta) : lerJson(resposta))
    } catch {
      throw semResposta()
    }
    if (resposta.status >= 500) throw semResposta()
    if (resposta.status === 401) aoPerderSessao()
    if (!resposta.ok) throw problema(resposta.status, corpo)
    return corpo as T
  }

  return {
    obter: (caminho, parametros = {}) => {
      const consulta = new URLSearchParams()
      for (const [nome, valor] of Object.entries(parametros)) {
        if (valor !== undefined && valor !== '') consulta.set(nome, valor)
      }
      const sufixo = consulta.size > 0 ? `?${consulta}` : ''
      return enviar(caminho + sufixo, { method: 'GET' }, () => new ServicoIndisponivel())
    },
    gravar: (caminho, corpo, chaveIdempotencia) =>
      enviar(
        caminho,
        {
          method: 'POST',
          headers: { 'Content-Type': 'application/json', 'Idempotency-Key': chaveIdempotencia },
          body: JSON.stringify(corpo),
        },
        () => new SituacaoNaoConfirmada(chaveIdempotencia),
      ),
    executar: (caminho, corpo) =>
      enviar(
        caminho,
        {
          method: 'POST',
          ...(corpo !== undefined && {
            headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(corpo),
          }),
        },
        () => new ServicoIndisponivel(),
      ),
    remover: (caminho) => enviar(caminho, { method: 'DELETE' }, () => new ServicoIndisponivel()),
    baixar: (caminho) =>
      enviar(
        caminho, { method: 'GET', headers: { Accept: 'text/csv, application/problem+json' } },
        () => new ServicoIndisponivel(), (r) => r.blob(), TEMPO_DOWNLOAD_MS,
      ),
  }
}

async function lerJson(resposta: Response): Promise<unknown> {
  const texto = await resposta.text()
  if (texto === '') return undefined
  try {
    return JSON.parse(texto)
  } catch (erro) {
    // Um erro de proxy pode vir em HTML; já um sucesso ilegível conta como sem resposta.
    if (resposta.ok) throw erro
    return undefined
  }
}

function problema(status: number, corpo: unknown): ProblemaApi {
  const dados = (typeof corpo === 'object' && corpo !== null ? corpo : {}) as Record<string, unknown>
  const texto = (campo: string) => (typeof dados[campo] === 'string' ? dados[campo] : undefined)
  return new ProblemaApi(
    status,
    texto('title') ?? 'Não foi possível concluir a operação',
    texto('detail') ?? 'Tente de novo. Se o erro continuar, procure o suporte.',
    texto('type'),
    texto('field'),
  )
}
