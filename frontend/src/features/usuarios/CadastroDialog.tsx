import { useLayoutEffect, useRef, useState, type FormEvent } from 'react'
import type { Perfil } from '../../auth/sessao'
import { mensagemDe } from '../../shared/api/contexto'
import { ProblemaApi, ServicoIndisponivel } from '../../shared/api/httpClient'
import type { NovoUsuario } from './api'

interface Props {
  cadastrar(novo: NovoUsuario): Promise<void>
  /** `conferir` indica que a lista pode ter mudado no servidor. */
  aoFechar(conferir: boolean): void
}

type Campo = keyof NovoUsuario
type Erros = Partial<Record<Campo, string>>

const SEM_RESPOSTA =
  'Não recebemos a resposta. Confira na lista se o usuário foi criado. Se foi, gere uma nova senha provisória para ele.'

/** As mesmas regras da API, que é quem decide. */
function validar({ name, username, email, role }: Record<Campo, string>): Erros {
  const erros: Erros = {}
  if (name.length < 2) erros.name = 'Informe o nome, com 2 caracteres ou mais.'
  else if (/[<>&"$%!#?§;*~/\\|^=[\]{}()]/.test(name)) erros.name = 'Use só letras, números, espaço, ponto, hífen e apóstrofo.'
  if (!/^[a-z0-9._-]{3,50}$/.test(username)) {
    erros.username = 'Use de 3 a 50 letras minúsculas sem acento, números, ponto, hífen ou sublinhado.'
  }
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) erros.email = 'Informe um e-mail válido.'
  if (!role) erros.role = 'Escolha o perfil de acesso.'
  return erros
}

export function CadastroDialog({ cadastrar, aoFechar }: Props) {
  const dialogo = useRef<HTMLDialogElement>(null)
  const primeiro = useRef<HTMLInputElement>(null)
  const titulo = useRef<HTMLHeadingElement>(null)
  const [dados, setDados] = useState<Record<Campo, string>>({ name: '', username: '', email: '', role: '' })
  const [erros, setErros] = useState<Erros>({})
  const [falha, setFalha] = useState<string>()
  const [semResposta, setSemResposta] = useState(false)
  const [confirmando, setConfirmando] = useState(false)
  const [enviando, setEnviando] = useState(false)

  useLayoutEffect(() => {
    const atual = dialogo.current
    atual?.showModal()
    primeiro.current?.focus()
    return () => atual?.close()
  }, [])

  // O botão usado sai da tela; sem isto, o teclado voltaria ao início.
  const etapa = useRef(confirmando)
  useLayoutEffect(() => {
    if (etapa.current !== confirmando) titulo.current?.focus()
    etapa.current = confirmando
  }, [confirmando])

  const limpos = () => ({
    name: dados.name.trim(), username: dados.username.trim(), email: dados.email.trim(), role: dados.role,
  })

  function continuar(evento: FormEvent) {
    evento.preventDefault()
    if (enviando) return
    const encontrados = validar(limpos())
    setErros(encontrados)
    setFalha(undefined)
    if (Object.keys(encontrados).length > 0) return
    if (dados.role === 'GERENTE') setConfirmando(true)
    else void enviar()
  }

  async function enviar() {
    if (enviando) return
    setEnviando(true)
    try {
      await cadastrar({ ...limpos(), role: dados.role as Perfil })
    } catch (e) {
      const campo = e instanceof ProblemaApi ? e.campo : undefined
      if (campo && campo in dados) setErros({ [campo]: mensagemDe(e) })
      else setFalha(e instanceof ServicoIndisponivel ? SEM_RESPOSTA : mensagemDe(e))
      setSemResposta(e instanceof ServicoIndisponivel)
      setConfirmando(false)
      setEnviando(false)
    }
  }

  const texto = (campo: Campo, rotulo: string, ajuda: string | undefined, atributos: object) => (
    <div className="campo">
      <label>
        {rotulo}
        <input
          value={dados[campo]} autoComplete="off" required readOnly={enviando} {...atributos}
          onChange={(e) => setDados({ ...dados, [campo]: e.target.value })}
          aria-invalid={!!erros[campo]}
          aria-describedby={erros[campo] ? `erro-${campo}` : ajuda ? `ajuda-${campo}` : undefined}
        />
      </label>
      {erros[campo] ? <span id={`erro-${campo}`} role="alert" className="erro">{erros[campo]}</span>
        : ajuda && <span id={`ajuda-${campo}`} className="detalhe">{ajuda}</span>}
    </div>
  )

  return (
    <dialog
      ref={dialogo} aria-labelledby="cadastro-titulo"
      onCancel={(e) => {
        e.preventDefault()
        if (enviando) return
        if (confirmando) setConfirmando(false)
        else aoFechar(semResposta)
      }}
    >
      {confirmando ? (
        <>
          <h2 id="cadastro-titulo" ref={titulo} tabIndex={-1}>Criar um Gerente?</h2>
          <p><strong>{dados.name.trim()}</strong> poderá:</p>
          <ul>
            <li>registrar e estornar lançamentos;</li>
            <li>ver e exportar relatórios;</li>
            <li>cadastrar e desabilitar usuários, inclusive outros Gerentes.</li>
          </ul>
          <div className="acoes">
            <button type="button" aria-disabled={enviando} onClick={() => void enviar()}>
              {enviando ? 'Cadastrando…' : 'Confirmar cadastro'}
            </button>
            <button type="button" className="secundario" disabled={enviando} onClick={() => setConfirmando(false)}>
              Voltar
            </button>
          </div>
        </>
      ) : (
        <>
          <h2 id="cadastro-titulo" ref={titulo} tabIndex={-1}>Novo usuário</h2>
          {falha && <p role="alert" className="aviso">{falha}</p>}
          <form onSubmit={continuar} noValidate>
            {texto('name', 'Nome', undefined, { ref: primeiro, maxLength: 100 })}
            {texto('username', 'Nome de usuário', 'É usado para entrar e não muda depois. Exemplo: maria.silva',
              { maxLength: 50, autoCapitalize: 'none', spellCheck: false })}
            {texto('email', 'E-mail', undefined, { type: 'email', maxLength: 254 })}
            <fieldset className="opcoes campo" aria-describedby={erros.role ? 'erro-role' : undefined}>
              <legend>Perfil de acesso</legend>
              <div>
                {([['OPERADOR', 'Operador'], ['GERENTE', 'Gerente']] as const).map(([valor, nome]) => (
                  <label key={valor}>
                    <input
                      type="radio" name="perfil" value={valor} checked={dados.role === valor} disabled={enviando}
                      onChange={() => setDados({ ...dados, role: valor })}
                    />
                    {nome}
                  </label>
                ))}
              </div>
              {erros.role && <span id="erro-role" role="alert" className="erro">{erros.role}</span>}
            </fieldset>
            <div className="acoes">
              <button type="submit" aria-disabled={enviando}>{enviando ? 'Cadastrando…' : 'Cadastrar'}</button>
              <button type="button" className="secundario" disabled={enviando} onClick={() => aoFechar(semResposta)}>
                {semResposta ? 'Conferir na lista' : 'Cancelar'}
              </button>
            </div>
          </form>
        </>
      )}
    </dialog>
  )
}
