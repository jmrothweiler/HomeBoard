/// <reference types="vitest" />
import { defineConfig } from 'vite'
import preact from '@preact/preset-vite'
import { execSync } from 'node:child_process'
import { readFileSync } from 'node:fs'

const pkg = JSON.parse(readFileSync(new URL('./package.json', import.meta.url), 'utf8'))

/**
 * The version shown in Settings, from the release tags the Android builds make (v1.0.23): "1.0.23" on a release,
 * "1.0.23 + 2 changes (f46f131)" when built from later commits. Falls back to package.json outside a git checkout.
 */
export function appVersion(describe: string | null, fallback: string): string {
  const d = describe?.trim()
  if (!d) return fallback
  let m = /^v(\d+\.\d+\.\d+)(-dirty)?$/.exec(d)
  if (m) return m[1] + (m[2] ? ' (edited)' : '')
  m = /^v(\d+\.\d+\.\d+)-(\d+)-g([0-9a-f]+)(-dirty)?$/.exec(d)
  if (m) return `${m[1]} + ${m[2]} ${m[2] === '1' ? 'change' : 'changes'} (${m[3]}${m[4] ? ', edited' : ''})`
  m = /^([0-9a-f]{7,})(-dirty)?$/.exec(d)
  if (m) return `${fallback} (${m[1]})`
  return fallback
}

function gitDescribe(): string | null {
  try {
    return execSync("git describe --tags --match 'v[0-9]*' --always --dirty", { cwd: new URL('.', import.meta.url), stdio: ['ignore', 'pipe', 'ignore'] }).toString()
  } catch { return null }
}

const built = new Date().toLocaleDateString('en-US', { month: 'short', day: 'numeric', year: 'numeric' })

export default defineConfig({
  plugins: [preact()],
  define: {
    __APP_VERSION__: JSON.stringify(`${appVersion(gitDescribe(), pkg.version)} · built ${built}`),
    __APP_RELEASE__: JSON.stringify(appVersion(gitDescribe(), pkg.version)),   // for the Devices card
  },
  build: { target: 'es2020', sourcemap: false },
  server: {
    // `npm run dev` talks to a locally running HomeBoard server (npm start) for sign-in and Nextcloud.
    proxy: { '/api': 'http://localhost:8080', '/nc': 'http://localhost:8080' },
  },
  test: { environment: 'node', include: ['test/**/*.test.ts'] },
})
