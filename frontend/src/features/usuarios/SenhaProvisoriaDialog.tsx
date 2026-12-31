import { useLayoutEffect, useRef, useState } from 'react'
import { formatarDataHora } from '../../shared/formato'
import type { SenhaProvisoria } from './api'

interface Props {
  nome: string
  usuario: string
  senha: SenhaProvisoria
  aoFechar(): void
}

/** A senha existe só enquanto este diálogo está aberto. Esc não o fecha, para ela não se perder por engano. */
export function SenhaProvisoriaDialog({ nome, usuario, senha, aoFechar }: Props) {
  const dialogo = useRef<HTMLDialogElement>(null)
  const titulo = useRef<HTMLHeadingElement>(null)
  const [copia, setCopia] = useState<string>()

  useLayoutEffect(() => {
    const atual = dialogo.current
    atual?.showModal()
    titulo.current?.focus()
    return () => atual?.close()
  }, [])

  async function copiar() {
    try {
      await navigator.clipboard.writeText(senha.temporary_password)
      setCopia('Senha copiada.')
    } catch {
      setCopia('Não foi possível copiar. Selecione e copie a senha.')
    }
  }

  return (
    <dialog
      ref={dialogo} aria-labelledby="senha-titulo" aria-describedby="senha-texto"
      onCancel={(e) => e.preventDefault()}
    >
      <h2 id="senha-titulo" ref={titulo} tabIndex={-1}>Senha provisória</h2>
      <div id="senha-texto">
        <p>Entregue a <strong>{nome}</strong> por um meio seguro. Ela não será mostrada de novo.</p>
        <dl className="credencial">
          <dt>Usuário</dt>
          <dd>{usuario}</dd>
          <dt>Senha</dt>
          <dd className="senha">{senha.temporary_password}</dd>
        </dl>
        <p className="detalhe">
          Vale até {formatarDataHora(senha.expires_at)}. No primeiro acesso, o sistema pede a criação de uma nova senha.
        </p>
      </div>
      <p role="status" className="detalhe">{copia}</p>
      <div className="acoes">
        <button type="button" onClick={() => void copiar()}>Copiar senha</button>
        <button type="button" className="secundario" onClick={aoFechar}>Já anotei, fechar</button>
      </div>
    </dialog>
  )
}
