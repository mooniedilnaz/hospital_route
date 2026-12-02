import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// The Java API runs on :8080; the dev server forwards /api calls to it.
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: { '/api': 'http://localhost:8080' },
  },
})
