import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { BrowserRouter } from 'react-router'
import { App } from './app/App'
import { AuthProvider } from './auth/AuthProvider'
import { criarUserManager } from './auth/oidc'
import { ApiProvider } from './shared/api/ApiProvider'
import '@fontsource-variable/archivo/wdth.css'
import './estilo.css'

const oidc = criarUserManager()

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <BrowserRouter>
      <AuthProvider oidc={oidc}>
        <ApiProvider>
          <App />
        </ApiProvider>
      </AuthProvider>
    </BrowserRouter>
  </StrictMode>,
)
