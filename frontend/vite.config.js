import { defineConfig, loadEnv } from 'vite'
import react from '@vitejs/plugin-react'

const DEFAULT_STORE_API_URL = 'http://localhost:8084'
const DEFAULT_FRONTEND_PORT = 5173

function parseFrontendPort(value) {
  if (!value) {
    return DEFAULT_FRONTEND_PORT
  }

  if (!/^\d+$/.test(value)) {
    throw new Error('FRONTEND_PORT must be an integer between 1 and 65535.')
  }

  const port = Number(value)

  if (!Number.isSafeInteger(port) || port < 1 || port > 65535) {
    throw new Error('FRONTEND_PORT must be an integer between 1 and 65535.')
  }

  return port
}

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, '.', '')
  const storeApiUrl = env.STORE_API_URL || DEFAULT_STORE_API_URL
  const frontendPort = parseFrontendPort(env.FRONTEND_PORT)

  return {
    plugins: [react()],
    server: {
      port: frontendPort,
      strictPort: true,
      proxy: {
        '/api': {
          target: storeApiUrl,
        },
      },
    },
    test: {
      environment: 'jsdom',
      setupFiles: './src/test/setup.js',
    },
  }
})
