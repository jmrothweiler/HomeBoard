/// <reference types="vitest" />
import { defineConfig } from 'vite'
import preact from '@preact/preset-vite'
import { readFileSync } from 'node:fs'

const pkg = JSON.parse(readFileSync(new URL('./package.json', import.meta.url), 'utf8'))

export default defineConfig({
  plugins: [preact()],
  define: { __APP_VERSION__: JSON.stringify(pkg.version) },
  build: { target: 'es2020', sourcemap: false },
  server: {
    // `npm run dev` talks to a locally running HomeBoard server (npm start) for sign-in and Nextcloud.
    proxy: { '/api': 'http://localhost:8080', '/nc': 'http://localhost:8080' },
  },
  test: { environment: 'node', include: ['test/**/*.test.ts'] },
})
