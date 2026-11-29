import { fileURLToPath } from 'node:url'
import { defineConfig, loadEnv, type ProxyOptions } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'
import { proxiedHost } from './src/lib/devProxy.ts'

// K-66: DEV_API_TARGET (repo-root .env — one per machine — or the shell) points the dev server at
// another backend: https://localhost (local Docker stack) or https://<server domain>. Unset = the
// IDE backend on :8080.
function apiProxy(target: string | undefined): ProxyOptions {
  // changeOrigin: false keeps the browser's Host (`<tenant>.localhost:3000`): the dev backend then
  // resolves the tenant from the Host exactly like prod, and Origin == Host is same-origin —
  // rewriting Host to :8080 turned every tenant-subdomain request into a rejected CORS call.
  if (!target) return { target: 'http://localhost:8080', changeOrigin: false }
  const url = new URL(target)
  return {
    target: url.origin,
    changeOrigin: false,
    // The local stack's certificate is self-signed; a server's is verified.
    secure: url.hostname !== 'localhost',
    configure: (proxy) => {
      proxy.on('proxyReq', (proxyReq, req) => {
        const host = proxiedHost(req.headers.host ?? '', url.host)
        proxyReq.setHeader('host', host)
        if (req.headers.origin) proxyReq.setHeader('origin', `${url.protocol}//${host}`)
      })
    },
  }
}

// https://vite.dev/config/
export default defineConfig(({ command, mode }) => {
  // Dev server only: a build (jar/image) must never depend on this machine's .env.
  const target = command === 'serve'
    ? loadEnv(mode, fileURLToPath(new URL('..', import.meta.url)), 'DEV_').DEV_API_TARGET
    : undefined
  return {
    plugins: [react(), tailwindcss()],
    // Tenant links stay on this dev server whatever the target's BASE_DOMAIN (lib/tenantHost).
    define: target ? { 'import.meta.env.VITE_DEV_BASE_DOMAIN': JSON.stringify('localhost') } : {},
    server: {
      port: 3000,
      host: '0.0.0.0',
      proxy: {
        '/api': apiProxy(target),
        '/actuator': apiProxy(target),
      },
    },
  }
})
