import { useMemo, type ReactNode } from 'react'
import { useAuth } from '../../auth/sessao'
import { ApiContext } from './contexto'
import { criarHttpClient } from './httpClient'

export function ApiProvider({ children }: { children: ReactNode }) {
  const { obterToken, sessaoExpirada } = useAuth()
  const http = useMemo(
    () => criarHttpClient({ obterToken, aoPerderSessao: sessaoExpirada }),
    [obterToken, sessaoExpirada],
  )
  return <ApiContext value={http}>{children}</ApiContext>
}
