import { useEffect, useLayoutEffect, useState, type RefObject } from 'react'

const MINIMO = 3
const MAXIMO = 50

/** As medidas ficam no CSS, em `.recentes`, porque mudam entre celular e computador. */
export function calcularCapacidade(lista: HTMLElement): number {
  const estilo = getComputedStyle(lista)
  const rem = parseFloat(getComputedStyle(document.documentElement).fontSize) || 16
  const medida = (nome: string, padrao: number) => (parseFloat(estilo.getPropertyValue(nome)) || padrao) * rem
  const topo = lista.getBoundingClientRect().top + window.scrollY
  const livre = window.innerHeight - topo - medida('--reserva', 5)
  const espaco = medida('--espaco', 0.375)
  const cabem = Math.floor((livre + espaco) / (medida('--altura', 3.75) + espaco))
  return Math.min(MAXIMO, Math.max(MINIMO, cabem))
}

/**
 * Quantos cartões cabem na tela; `undefined` até a primeira medição.
 * Com `pausada`, ignora mudanças: o teclado do celular encolhe a tela enquanto um diálogo está aberto.
 * @param acima muda quando um aviso acima da lista aparece ou some
 */
export function useCapacidade(lista: RefObject<HTMLElement | null>, pausada: boolean, acima: string) {
  const [capacidade, setCapacidade] = useState<number>()

  useLayoutEffect(() => {
    if (!pausada && lista.current) setCapacidade(calcularCapacidade(lista.current))
  }, [lista, pausada, acima])

  useEffect(() => {
    if (pausada) return
    let espera: ReturnType<typeof setTimeout>
    const medir = () => {
      clearTimeout(espera)
      espera = setTimeout(() => lista.current && setCapacidade(calcularCapacidade(lista.current)), 200)
    }
    window.addEventListener('resize', medir)
    return () => {
      clearTimeout(espera)
      window.removeEventListener('resize', medir)
    }
  }, [lista, pausada])

  return capacidade
}
