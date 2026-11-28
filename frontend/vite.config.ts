import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'

// https://vite.dev/config/
export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    port: 3000,
    host: '0.0.0.0',
    // changeOrigin: false keeps the browser's Host (`<tenant>.localhost:3000`): the backend then
    // resolves the tenant from the Host exactly like prod, and Origin == Host is same-origin —
    // rewriting Host to :8080 turned every tenant-subdomain request into a rejected CORS call.
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: false
      },
      '/actuator': {
        target: 'http://localhost:8080',
        changeOrigin: false
      }
    }
  }
})
