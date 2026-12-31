import { useSyncExternalStore } from 'react'
import type { Lancamento, NovoLancamento } from './api'

/**
 * Lançamento enviado e ainda sem resposta conclusiva (FR-028). Fica só na memória, com a chave de
 * idempotência, inclusive ao trocar de tela. O navegador guarda apenas o indicador de que há pendência.
 */
export interface Pendencia {
  lancamento: NovoLancamento
  chave: string
}

const INDICADOR = 'lancamento-nao-confirmado'
const ouvintes = new Set<() => void>()
let atual: Pendencia | undefined
let enviando = false
let confirmado: Lancamento | undefined

function avisarAntesDeSair(evento: BeforeUnloadEvent) {
  evento.preventDefault()
}

function definir(nova: Pendencia | undefined, emEnvio = false) {
  atual = nova
  enviando = emEnvio
  if (nova) window.addEventListener('beforeunload', avisarAntesDeSair)
  else window.removeEventListener('beforeunload', avisarAntesDeSair)
  for (const avisar of ouvintes) avisar()
}

/** Chamar antes do envio: a página pode ser recarregada enquanto a resposta não chega. */
export function abrirPendencia(pendencia: Pendencia) {
  sessionStorage.setItem(INDICADOR, '1')
  confirmado = undefined
  definir(pendencia, true)
}

/** O envio terminou sem resposta conclusiva. */
export function manterPendencia(pendencia: Pendencia) {
  // Se a sessão terminou durante o envio, os dados já saíram da memória e não podem voltar.
  if (atual === pendencia) definir(pendencia)
}

/** Guardado aqui porque o usuário pode ter trocado de tela antes de a resposta chegar. */
export function confirmarPendencia(gravado: Lancamento) {
  const sessaoMantida = atual !== undefined
  resolverPendencia()
  if (sessaoMantida) {
    confirmado = gravado
    definir(undefined)
  }
}

/** O servidor respondeu ou o usuário conferiu os recentes. */
export function resolverPendencia() {
  sessionStorage.removeItem(INDICADOR)
  definir(undefined)
}

/** O usuário já viu a confirmação. */
export function dispensarConfirmacao() {
  confirmado = undefined
  for (const avisar of ouvintes) avisar()
}

/** Fim da sessão: os dados saem da memória, e o indicador fica para orientar a volta. */
export function esquecerLancamento() {
  confirmado = undefined
  definir(undefined)
}

const assinar = (ouvinte: () => void) => {
  ouvintes.add(ouvinte)
  return () => ouvintes.delete(ouvinte)
}

/** @returns a pendência que ainda pode ser reenviada e se há uma anterior a conferir */
export function usePendencia() {
  const pendencia = useSyncExternalStore(assinar, () => atual)
  const indicada = useSyncExternalStore(assinar, () => sessionStorage.getItem(INDICADOR) !== null)
  const emEnvio = useSyncExternalStore(assinar, () => enviando)
  const ultimo = useSyncExternalStore(assinar, () => confirmado)
  return { pendencia, enviando: emEnvio, confirmado: ultimo, conferirRecentes: indicada && !pendencia }
}
