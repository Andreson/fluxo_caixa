const TRACOS = {
  novo: 'M12 5v14M5 12h14',
  lista: 'M8 6h12M8 12h12M8 18h12M4 6h.01M4 12h.01M4 18h.01',
  relatorio: 'M4 20V4M4 20h16M8 16v-4M12.5 16V8M17 16v-6',
  sair: 'M14 4H6v16h8M10 12h10M16.5 8.5 20 12l-3.5 3.5',
  entrada: 'M7 17 17 7M9 7h8v8',
  saida: 'M7 7l10 10M17 9v8H9',
  certo: 'M5 12.5 9.5 17 19 7.5',
  alerta: 'M12 6v7M12 17.5h.01',
} as const

export type NomeIcone = keyof typeof TRACOS

/** Decorativo: o texto ao lado sempre diz o mesmo. */
export function Icone({ nome }: { nome: NomeIcone }) {
  return (
    <svg className="icone" viewBox="0 0 24 24" aria-hidden="true">
      <path d={TRACOS[nome]} />
    </svg>
  )
}

/** Uma entrada acima da linha do caixa e uma saída abaixo dela. */
export function Simbolo() {
  return (
    <svg className="simbolo" viewBox="0 0 24 24" aria-hidden="true">
      <path d="M4 1h7v10H4zM13 13h7v10h-7z" fill="currentColor" />
      <path d="M0 11h24v2H0z" className="linha-caixa" />
    </svg>
  )
}
