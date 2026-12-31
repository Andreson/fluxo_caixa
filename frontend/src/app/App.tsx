import type { ReactNode } from 'react'
import { Navigate, NavLink, Outlet, Route, Routes, useLocation } from 'react-router'
import { CAMINHO_RETORNO } from '../auth/oidc'
import { useAuth, type Perfil } from '../auth/sessao'
import { EntradaPage } from '../features/entrada/EntradaPage'

const TODOS: Perfil[] = ['OPERADOR', 'GERENTE']

interface Tela {
  caminho: string
  titulo: string
  perfis: Perfil[]
  conteudo: ReactNode
}

const TELAS: Tela[] = [
  { caminho: '/lancamentos/novo', titulo: 'Novo lançamento', perfis: TODOS, conteudo: <EmConstrucao /> },
  { caminho: '/lancamentos', titulo: 'Lançamentos recentes', perfis: TODOS, conteudo: <EmConstrucao /> },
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

  if (estado === 'carregando') return <Carregando />
  if (!sessao) return <Navigate to="/entrar" replace state={{ destino: pathname + search }} />

  const { perfil } = sessao
  return (
    <>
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
        <button type="button" className="secundario" onClick={() => void sair()}>
          Sair
        </button>
      </header>
      <main>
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
      <h1>{tela.titulo}</h1>
      {tela.conteudo}
    </>
  )
}

function Mensagem({ titulo, children }: { titulo: string; children?: ReactNode }) {
  return (
    <>
      <h1>{titulo}</h1>
      {children && <p>{children}</p>}
    </>
  )
}

function Carregando() {
  return <p role="status" className="carregando">Carregando…</p>
}

function EmConstrucao() {
  return <p>Esta tela ainda não está disponível.</p>
}
