import { useEffect, useMemo, useState } from 'react'
import { usuariosApi, type AvisoSenha } from '../features/usuarios/api'
import { useHttp } from '../shared/api/contexto'
import { formatarDataHora } from '../shared/formato'
import { ResultadoDialog } from '../shared/ui/ResultadoDialog'

/** Uma falha aqui não atrapalha o uso: sem a confirmação, o aviso volta no próximo acesso. */
export function AvisoSenhaRedefinida() {
  const http = useHttp()
  const api = useMemo(() => usuariosApi(http), [http])
  const [aviso, setAviso] = useState<AvisoSenha>()

  useEffect(() => {
    let atual = true
    api.avisoDeSenha().then((recebido) => atual && setAviso(recebido), () => {})
    return () => {
      atual = false
    }
  }, [api])

  if (!aviso) return null
  return (
    <ResultadoDialog
      tom="aviso" titulo="Sua senha foi redefinida" fechar="Entendi"
      aoFechar={() => {
        setAviso(undefined)
        api.confirmarAviso().catch(() => {})
      }}
    >
      <p>
        <strong>{aviso.reset_by}</strong> gerou uma nova senha para você em {formatarDataHora(aviso.reset_at)}.
      </p>
      <p>Se você não pediu, avise outro Gerente da empresa.</p>
    </ResultadoDialog>
  )
}
