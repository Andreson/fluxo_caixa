import { useEffect, useRef, type ReactNode } from 'react'
import { Navigate, NavLink, Outlet, Route, Routes, useLocation } from 'react-router'
import { CAMINHO_RETORNO } from '../auth/oidc'
import { useAuth, type Perfil } from '../auth/sessao'
import { EntradaPage } from '../features/entrada/EntradaPage'
import { LancamentosRecentesPage } from '../features/lancamentos/LancamentosRecentesPage'
import { NovoLancamentoPage } from '../features/lancamentos/NovoLancamentoPage'
import { usePendencia } from '../features/lancamentos/pendencia'

const TODOS: Perfil[] = ['OPERADOR', 'GERENTE']

interface Tela {
  caminho: string
  titulo: string
  perfis: Perfil[]
  conteudo: ReactNode
}

const TELAS: Tela[] = [
  { caminho: '/lancamentos/novo', titulo: 'Novo lançamento', perfis: TODOS, conteudo: <NovoLancamentoPage /> },
  { caminho: '/lancamentos', titulo: 'Lançamentos recentes', perfis: TODOS, conteudo: <LancamentosRecentesPage /> },
  { caminho: '/saldo', titulo: 'Saldo diário', perfis: ['GERENTE'], conteudo: <EmConstrucao /> },
]

export function App() {
  return (
    <Routes>
      <Route path="/entrar" element={<EntradaPage />} />
      <Route path={CAMINHO_RETORNO} element={<Carregando />} />
      <Route element={<AreaRestrita />}>
        <Route index element={<Navigate to="/lancamentos/novo" replace />} />
        {TELAS.map((tela) => (
          <Route key={tela.caminho} path={tela.caminho} element={<TelaRestrita tela={tela} />} />
        ))}
        <Route path="*" element={<Mensagem titulo="Página não encontrada" />} />
      </Route>
    </Routes>
  )
}

function AreaRestrita() {
  const { estado, sessao, sair } = useAuth()
  const { pathname, search } = useLocation()
  const { pendencia } = usePendencia()

  if (estado === 'carregando') return <Carregando />
  if (!sessao) return <Navigate to="/entrar" replace state={{ destino: pathname + search }} />

  const { perfil } = sessao
  const aoSair = () => {
    if (!pendencia || window.confirm('Há um lançamento sem confirmação. Se sair agora, confira os lançamentos recentes antes de registrar de novo. Sair mesmo assim?')) {
      void sair()
    }
  }
  return (
    <>
      <a href="#conteudo" className="pular">Ir para o conteúdo</a>
      <header className="topo">
        <strong>Fluxo de Caixa</strong>
        <nav aria-label="Principal">
          {TELAS.filter((t) => perfil && t.perfis.includes(perfil)).map((t) => (
            <NavLink key={t.caminho} to={t.caminho} end>
              {t.titulo}
            </NavLink>
          ))}
        </nav>
        <span className="usuario">{sessao.nome}</span>
        <button type="button" className="secundario" onClick={aoSair}>
          Sair
        </button>
      </header>
      <main id="conteudo" tabIndex={-1}>
        {perfil ? <Outlet /> : (
          <Mensagem titulo="Usuário sem perfil">
            Peça ao responsável o perfil de Operador ou de Gerente.
          </Mensagem>
        )}
      </main>
    </>
  )
}

/** Evita mostrar uma tela sem uso para o perfil. A proteção dos dados é feita pela API. */
function TelaRestrita({ tela }: { tela: Tela }) {
  const perfil = useAuth().sessao?.perfil
  if (!perfil || !tela.perfis.includes(perfil)) {
    return <Mensagem titulo="Acesso não permitido">Seu perfil não tem acesso a esta tela.</Mensagem>
  }
  return (
    <>
      <Titulo key={tela.caminho}>{tela.titulo}</Titulo>
      {tela.conteudo}
    </>
  )
}

function Mensagem({ titulo, children }: { titulo: string; children?: ReactNode }) {
  return (
    <>
      <Titulo>{titulo}</Titulo>
      {children && <p>{children}</p>}
    </>
  )
}

/** Ao trocar de tela, atualiza o título da aba e leva o foco ao começo, como em uma página nova. */
function Titulo({ children }: { children: string }) {
  const titulo = useRef<HTMLHeadingElement>(null)
  useEffect(() => {
    document.title = `${children} · Fluxo de Caixa`
    titulo.current?.focus()
  }, [children])
  return <h1 ref={titulo} tabIndex={-1}>{children}</h1>
}

function Carregando() {
  return <p role="status" className="carregando">Carregando…</p>
}

function EmConstrucao() {
  return <p>Esta tela ainda não está disponível.</p>
}
