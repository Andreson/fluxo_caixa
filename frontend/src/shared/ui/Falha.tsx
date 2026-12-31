export function Falha({ mensagem, aoRepetir }: { mensagem: string; aoRepetir(): void }) {
  return (
    <div role="alert" className="aviso">
      <p>{mensagem}</p>
      <button type="button" className="secundario" onClick={aoRepetir}>Tentar de novo</button>
    </div>
  )
}
