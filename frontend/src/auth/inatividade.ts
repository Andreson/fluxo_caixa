import { useEffect, useRef, useState } from 'react'

export const LIMITE_MS = 30 * 60_000
export const AVISO_MS = 60_000
const EVENTOS_DE_USO = ['pointerdown', 'keydown', 'wheel', 'touchstart'] as const

export type Motivo = 'sem-uso' | 'saida'
type Mensagem = { tipo: 'uso'; em: number } | { tipo: 'fim'; motivo: Motivo }

interface Reacoes {
  aoEsgotar(): void
  /** Outra aba encerrou a sessão, inclusive no provedor. */
  aoEncerrarEmOutraAba(motivo: Motivo): void
}

/**
 * Encerra após 30 minutos sem uso (FR-029). O uso em uma aba vale para todas, e o fim também.
 * Compara horários em vez de contar tempo, porque o navegador atrasa os timers com a máquina suspensa.
 *
 * @returns segundos restantes durante o aviso, a função que continua a sessão e a que avisa as outras abas da saída
 */
export function useInatividade(ativa: boolean, reacoes: Reacoes) {
  const [restante, setRestante] = useState<number>()
  const registrarUso = useRef(() => {})
  const avisarSaida = useRef(() => {})
  const reagir = useRef(reacoes)
  useEffect(() => {
    reagir.current = reacoes
  })

  useEffect(() => {
    if (!ativa) return
    const canal = new BroadcastChannel('fluxo-caixa-sessao')
    let ultimoUso = Date.now()
    let avisando = false
    let encerrada = false

    const verificar = () => {
      if (encerrada) return
      const falta = ultimoUso + LIMITE_MS - Date.now()
      avisando = falta <= AVISO_MS
      setRestante(avisando ? Math.max(0, Math.ceil(falta / 1000)) : undefined)
      if (falta <= 0) {
        encerrada = true
        canal.postMessage({ tipo: 'fim', motivo: 'sem-uso' } satisfies Mensagem)
        reagir.current.aoEsgotar()
      }
    }
    const usar = () => {
      ultimoUso = Date.now()
      canal.postMessage({ tipo: 'uso', em: ultimoUso } satisfies Mensagem)
      verificar()
    }
    // Durante o aviso, só o botão continua a sessão: um toque acidental não basta.
    const aoUsar = () => {
      if (!avisando && Date.now() - ultimoUso > 1_000) {
        verificar()
        if (!avisando) usar()
      }
    }
    canal.onmessage = ({ data }: MessageEvent<Mensagem>) => {
      if (data.tipo === 'uso') {
        ultimoUso = Math.max(ultimoUso, data.em)
        verificar()
      } else if (!encerrada) {
        encerrada = true
        reagir.current.aoEncerrarEmOutraAba(data.motivo)
      }
    }
    registrarUso.current = usar
    // Pelo mesmo canal: outro objeto BroadcastChannel entregaria a mensagem também a esta aba.
    avisarSaida.current = () => {
      encerrada = true
      canal.postMessage({ tipo: 'fim', motivo: 'saida' } satisfies Mensagem)
    }
    const timer = setInterval(verificar, 1_000)
    for (const e of EVENTOS_DE_USO) window.addEventListener(e, aoUsar, { capture: true, passive: true })
    document.addEventListener('visibilitychange', verificar)
    return () => {
      clearInterval(timer)
      for (const e of EVENTOS_DE_USO) window.removeEventListener(e, aoUsar, { capture: true })
      document.removeEventListener('visibilitychange', verificar)
      canal.close()
      registrarUso.current = () => {}
      avisarSaida.current = () => {}
      setRestante(undefined)
    }
  }, [ativa])

  return { restante, continuar: () => registrarUso.current(), avisarSaida }
}
