import { createContext, use, useCallback, useEffect, useState } from 'react'
import type { HttpClient } from './httpClient'

export const ApiContext = createContext<HttpClient | undefined>(undefined)

export function useHttp(): HttpClient {
  const http = use(ApiContext)
  if (!http) throw new Error('useHttp precisa estar dentro de ApiProvider')
  return http
}

export type Consulta<T> =
  | { estado: 'carregando' }
  | { estado: 'pronta'; dados: T }
  | { estado: 'falhou'; mensagem: string }

/** `buscar` precisa ser estável (useCallback); quando muda, a consulta é refeita. */
export function useConsulta<T>(buscar: () => Promise<T>): Consulta<T> & { repetir(): void } {
  const [consulta, setConsulta] = useState<Consulta<T>>({ estado: 'carregando' })
  const [tentativa, setTentativa] = useState(0)

  useEffect(() => {
    // Uma resposta atrasada não pode substituir a de uma busca mais nova.
    let atual = true
    setConsulta({ estado: 'carregando' })
    buscar().then(
      (dados) => atual && setConsulta({ estado: 'pronta', dados }),
      (erro: unknown) => atual && setConsulta({ estado: 'falhou', mensagem: mensagemDe(erro) }),
    )
    return () => {
      atual = false
    }
  }, [buscar, tentativa])

  return { ...consulta, repetir: useCallback(() => setTentativa((t) => t + 1), []) }
}

export function mensagemDe(erro: unknown): string {
  return erro instanceof Error ? erro.message : 'Não foi possível concluir a operação.'
}
