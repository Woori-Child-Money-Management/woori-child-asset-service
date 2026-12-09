import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'
import { defineConfig, loadEnv } from 'vite'
import { backendDevCookies, scopeDevSetCookie } from './src/dev-auth-cookies.ts'

// https://vite.dev/config/
export default defineConfig(({ mode }) => {
  const { BE2_DEV_API_TARGET: target } = loadEnv(mode, process.cwd(), 'BE2_DEV_')
  return {
    plugins: [react(), tailwindcss()],
    server: target ? { proxy: { '/api': { target, configure(proxy) {
      proxy.on('proxyReq', (request, incoming) => {
        const cookies = backendDevCookies(incoming.headers.cookie, String(incoming.socket.localPort));
        if (cookies) request.setHeader('cookie', cookies);
        else request.removeHeader('cookie');
      });
      proxy.on('proxyRes', (response, incoming) => {
        const cookies = response.headers['set-cookie'];
        if (cookies) response.headers['set-cookie'] = cookies.map(cookie => scopeDevSetCookie(cookie, String(incoming.socket.localPort)));
      });
    } } } } : undefined,
  }
})
