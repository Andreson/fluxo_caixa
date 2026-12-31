/** Fuso padrão do comerciante. O token não informa outro; a data final é sempre validada pela API. */
export const FUSO = 'America/Sao_Paulo'

const moeda = new Intl.NumberFormat('pt-BR', { style: 'currency', currency: 'BRL' })
const diaIso = new Intl.DateTimeFormat('en-CA', { timeZone: FUSO, year: 'numeric', month: '2-digit', day: '2-digit' })
const diaExtenso = new Intl.DateTimeFormat('pt-BR', { timeZone: FUSO, weekday: 'long', day: 'numeric', month: 'long' })
const dataHora = new Intl.DateTimeFormat('pt-BR', { timeZone: FUSO, dateStyle: 'short', timeStyle: 'short' })

/** Recebe o texto decimal da API; o Intl o formata sem passar por ponto flutuante. */
export function formatarMoeda(valor: string): string {
  return moeda.format(valor as Intl.StringNumericLiteral)
}

/** Soma valores da API ("-12.30") em centavos inteiros, sem ponto flutuante. */
export function somar(valores: string[]): string {
  const total = valores.reduce((soma, v) => soma + BigInt(v.replace('.', '')), 0n)
  const digitos = (total < 0n ? -total : total).toString().padStart(3, '0')
  return `${total < 0n ? '-' : ''}${digitos.slice(0, -2)}.${digitos.slice(-2)}`
}

export function formatarData(iso: string): string {
  const [ano, mes, dia] = iso.split('-')
  return `${dia}/${mes}/${ano}`
}

/** Exemplo: "quinta-feira, 31 de dezembro". */
export const hojePorExtenso = () => diaExtenso.format(new Date())

export const formatarDataHora = (instante: string) => dataHora.format(new Date(instante))

/** @returns "HH:MM", com a data quando não for de hoje no fuso informado */
export function formatarAtualizacao(instante: string, fuso: string, agora = new Date()): string {
  const quando = new Date(instante)
  const dia = (d: Date) => d.toLocaleDateString('pt-BR', { timeZone: fuso, dateStyle: 'short' })
  const hora = quando.toLocaleTimeString('pt-BR', { timeZone: fuso, timeStyle: 'short' })
  return dia(quando) === dia(agora) ? hora : `${hora} de ${dia(quando)}`
}

/** @returns a data de hoje menos `dias`, em ISO, no fuso do comerciante */
export function diasAtras(dias: number, agora = new Date()): string {
  const data = new Date(`${diaIso.format(agora)}T00:00:00Z`)
  data.setUTCDate(data.getUTCDate() - dias)
  return data.toISOString().slice(0, 10)
}

/**
 * Converte "1.234,56" em "1234.56". Aceita também ponto decimal com 1 ou 2 casas.
 * @returns undefined se não for um valor maior que zero com até 2 casas
 */
export function lerValor(texto: string): string | undefined {
  const limpo = texto.replace(/^\s*R\$/, '').trim()
  let valor: string
  if (/^(\d+|\d{1,3}(\.\d{3})+)(,\d{1,2})?$/.test(limpo)) valor = limpo.replaceAll('.', '').replace(',', '.')
  else if (/^\d+\.\d{1,2}$/.test(limpo)) valor = limpo
  else return undefined
  const [inteiro = '', centavos = ''] = valor.split('.')
  const semZeros = inteiro.replace(/^0+(?=\d)/, '')
  if (semZeros.length > 13 || /^0*$/.test(semZeros + centavos)) return undefined
  return `${semZeros}.${centavos.padEnd(2, '0')}`
}
