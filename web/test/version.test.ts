import { describe, expect, it } from 'vitest'
import { appVersion } from '../vite.config'

describe('version shown in Settings', () => {
  it('comes from the release tags', () => {
    expect(appVersion('v1.0.23\n', '1.0.0')).toBe('1.0.23')
    expect(appVersion('v1.0.23-1-gf46f131', '1.0.0')).toBe('1.0.23 + 1 change (f46f131)')
    expect(appVersion('v1.0.23-4-gf46f131-dirty', '1.0.0')).toBe('1.0.23 + 4 changes (f46f131, edited)')
    expect(appVersion('f46f131', '1.0.0')).toBe('1.0.0 (f46f131)')
    expect(appVersion(null, '1.0.0')).toBe('1.0.0')
  })
})
