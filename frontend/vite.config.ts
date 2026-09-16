import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'

const allowedHosts = (process.env.VITE_ALLOWED_HOSTS ?? '')
  .split(',')
  .map((host) => host.trim())
  .filter(Boolean)

export default defineConfig({
  base: process.env.VITE_PREVIEW_MODE === 'true' ? '/smartphone-store/' : '/',
  plugins: [react(),tailwindcss(),{
    name:'local-dev-csp', apply:'serve',
    transformIndexHtml(html){return html.replace(/<meta\s+http-equiv="Content-Security-Policy"[^>]*\/>/i,'')},
  }],
  server:{
    host:'127.0.0.1',
    port:5173,
    strictPort:true,
    ...(allowedHosts.length > 0 ? { allowedHosts } : {}),
    proxy:{'/api':'http://127.0.0.1:8080','/actuator':'http://127.0.0.1:8080'},
  },
})
