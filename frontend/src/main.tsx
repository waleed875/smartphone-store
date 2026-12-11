import './styles/catalog.css'
import './styles/print.css'
import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import App from './App'
import { PreviewApp } from './PreviewApp'
import './styles/index.css'
import './styles/ux-v2.css'
import './styles/luxury.css'

const isPreview = import.meta.env.VITE_PREVIEW_MODE === 'true'

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    {isPreview ? <PreviewApp /> : <App />}
  </StrictMode>,
)
