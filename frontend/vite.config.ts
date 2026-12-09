import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'
import { defineConfig, loadEnv } from 'vite'

// https://vite.dev/config/
export default defineConfig(({ mode }) => {
  const { BE2_DEV_API_TARGET: target } = loadEnv(mode, process.cwd(), 'BE2_DEV_')
  return {
    plugins: [react(), tailwindcss()],
    server: target ? { proxy: { '/api': { target } } } : undefined,
  }
})
