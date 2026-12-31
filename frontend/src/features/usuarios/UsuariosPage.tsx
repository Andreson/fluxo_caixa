import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useAuth } from '../../auth/sessao'
import { useConsulta, useHttp } from '../../shared/api/contexto'
import { Falha } from '../../shared/ui/Falha'
import { Icone } from '../../shared/ui/Icone'
import { usuariosApi, type SenhaProvisoria, type Situacao, type Usuario } from './api'
import { CadastroDialog } from './CadastroDialog'
import { ConfirmacaoDialog } from './ConfirmacaoDialog'
import { SenhaProvisoriaDialog } from './SenhaProvisoriaDialog'

type Aberto =
  | { tipo: 'cadastro' }
  | { tipo: 'desabilitar' | 'reabilitar' | 'senha'; alvo: Usuario }
  | { tipo: 'gerada'; alvo: Usuario; senha: SenhaProvisoria; mensagem: string }

const NOME_PERFIL = { OPERADOR: 'Operador', GERENTE: 'Gerente' }
const CONFIRA = 'Não recebemos a resposta. Confira na lista se a mudança foi feita antes de tentar de novo.'

export function UsuariosPage() {
  const eu = useAuth().sessao?.nome
  const http = useHttp()
  const api = useMemo(() => usuariosApi(http), [http])
  const [situacao, setSituacao] = useState<Situacao | ''>('')
  const [pagina, setPagina] = useState(0)
  const [aberto, setAberto] = useState<Aberto>()
  const [mensagem, setMensagem] = useState<string>()
  const consulta = useConsulta(useCallback(() => api.listar(pagina, situacao), [api, pagina, situacao]))
  const aviso = useRef<HTMLParagraphElement>(null)
  const focoAoFechar = useRef<HTMLElement>(null)

  // Só depois de o diálogo sair da página: enquanto ele está aberto, o resto não recebe foco.
  useEffect(() => {
    if (!aberto) focoAoFechar.current?.focus()
  }, [aberto])

  function abrir(novo: Aberto, botao: HTMLElement) {
    focoAoFechar.current = botao
    setMensagem(undefined)
    setAberto(novo)
  }

  /** Ao recarregar, o botão de origem deixa de existir, e o foco vai para a mensagem. */
  function fechar(recarregar: boolean, texto?: string) {
    setAberto(undefined)
    setMensagem(texto)
    if (recarregar) {
      focoAoFechar.current = aviso.current
      consulta.repetir()
    }
  }

  return (
    <>
      <div className="acoes barra-usuarios">
        <button type="button" onClick={(e) => abrir({ tipo: 'cadastro' }, e.currentTarget)}>
          <Icone nome="novo" />
          Novo usuário
        </button>
        <label>
          Situação
          <select
            value={situacao}
            onChange={(e) => {
              setSituacao(e.target.value as Situacao | '')
              setPagina(0)
              setMensagem(undefined)
            }}
          >
            <option value="">Todas</option>
            <option value="ATIVO">Ativos</option>
            <option value="DESABILITADO">Desabilitados</option>
          </select>
        </label>
      </div>
      <p ref={aviso} role="status" tabIndex={-1} className={mensagem ? 'sucesso' : undefined}>{mensagem}</p>

      {consulta.estado === 'carregando' && <p role="status">Carregando…</p>}
      {consulta.estado === 'falhou' && <Falha mensagem={consulta.mensagem} aoRepetir={consulta.repetir} />}
      {consulta.estado === 'pronta' && (
        <>
          {consulta.dados.items.length === 0 ? <p>Nenhum usuário nesta situação.</p> : (
            <ul className="usuarios" aria-label="Usuários da empresa">
              {consulta.dados.items.map((u) => (
                <li key={u.id}>
                  <div>
                    <strong>{u.name}</strong>
                    {u.username === eu && <span className="marca">Você</span>}
                    {u.status === 'DESABILITADO' && <span className="marca">Desabilitado</span>}
                    {u.status === 'ATIVO' && u.password_change_pending && <span className="marca">Falta criar a senha</span>}
                    <p>{NOME_PERFIL[u.role]} · {u.username}</p>
                    <p>{u.email}</p>
                  </div>
                  {u.username !== eu && (
                    <div className="acoes">
                      {u.status === 'ATIVO' ? (
                        <>
                          <button
                            type="button" className="secundario" aria-label={`Gerar nova senha para ${u.name}`}
                            onClick={(e) => abrir({ tipo: 'senha', alvo: u }, e.currentTarget)}
                          >
                            Gerar nova senha
                          </button>
                          <button
                            type="button" className="secundario" aria-label={`Desabilitar ${u.name}`}
                            onClick={(e) => abrir({ tipo: 'desabilitar', alvo: u }, e.currentTarget)}
                          >
                            Desabilitar
                          </button>
                        </>
                      ) : (
                        <button
                          type="button" className="secundario" aria-label={`Reabilitar ${u.name}`}
                          onClick={(e) => abrir({ tipo: 'reabilitar', alvo: u }, e.currentTarget)}
                        >
                          Reabilitar
                        </button>
                      )}
                    </div>
                  )}
                </li>
              ))}
            </ul>
          )}
          {(pagina > 0 || consulta.dados.has_next) && (
            <nav aria-label="Páginas" className="acoes">
              <button type="button" className="secundario" disabled={pagina === 0} onClick={() => setPagina(pagina - 1)}>
                Anterior
              </button>
              <span role="status">Página {pagina + 1}</span>
              <button
                type="button" className="secundario" disabled={!consulta.dados.has_next}
                onClick={() => setPagina(pagina + 1)}
              >
                Próxima
              </button>
            </nav>
          )}
        </>
      )}

      {aberto?.tipo === 'cadastro' && (
        <CadastroDialog
          cadastrar={async (novo) => {
            const { user, ...senha } = await api.cadastrar(novo)
            setAberto({ tipo: 'gerada', alvo: user, senha, mensagem: `${user.name} foi cadastrado como ${NOME_PERFIL[user.role]}.` })
          }}
          aoFechar={fechar}
        />
      )}
      {aberto?.tipo === 'desabilitar' && (
        <ConfirmacaoDialog
          titulo={`Desabilitar ${aberto.alvo.name}?`} confirmar="Desabilitar" semResposta={CONFIRA}
          executar={async () => {
            await api.desabilitar(aberto.alvo.id)
            fechar(true, `${aberto.alvo.name} foi desabilitado.`)
          }}
          aoFechar={fechar}
        >
          <p>
            <strong>{aberto.alvo.username}</strong> não poderá mais entrar. Se estiver com o sistema aberto, perde o
            acesso em até 5 minutos. Os lançamentos já feitos não mudam.
          </p>
        </ConfirmacaoDialog>
      )}
      {aberto?.tipo === 'reabilitar' && (
        <ConfirmacaoDialog
          titulo={`Reabilitar ${aberto.alvo.name}?`} confirmar="Reabilitar" semResposta={CONFIRA}
          executar={async () => {
            await api.reabilitar(aberto.alvo.id)
            fechar(true, `${aberto.alvo.name} foi reabilitado.`)
          }}
          aoFechar={fechar}
        >
          <p>
            <strong>{aberto.alvo.username}</strong> volta a entrar como {NOME_PERFIL[aberto.alvo.role]}, com a mesma
            senha de antes.
          </p>
        </ConfirmacaoDialog>
      )}
      {aberto?.tipo === 'senha' && (
        <ConfirmacaoDialog
          titulo={`Gerar nova senha para ${aberto.alvo.name}?`} confirmar="Gerar senha"
          semResposta="Não recebemos a resposta, e a senha atual pode ter deixado de valer. Gere outra para continuar."
          executar={async () => {
            const senha = await api.gerarSenha(aberto.alvo.id)
            setAberto({ tipo: 'gerada', alvo: aberto.alvo, senha, mensagem: `Nova senha gerada para ${aberto.alvo.name}.` })
          }}
          aoFechar={fechar}
        >
          <p>
            A senha atual de <strong>{aberto.alvo.username}</strong> deixa de valer na hora, e as sessões abertas são
            encerradas. No próximo acesso, o sistema avisa que você fez a redefinição.
          </p>
        </ConfirmacaoDialog>
      )}
      {aberto?.tipo === 'gerada' && (
        <SenhaProvisoriaDialog
          nome={aberto.alvo.name} usuario={aberto.alvo.username} senha={aberto.senha}
          aoFechar={() => fechar(true, aberto.mensagem)}
        />
      )}
    </>
  )
}
