import { describe, expect, it } from 'vitest'
import { deviceFromJson, deviceToJson, lastSeenText, newestVersion, updateHint, versionCmp, visibleDevices, type DeviceInfo } from '../src/core/devices'

const now = new Date(2026, 11, 28, 12, 0)
const dev = (id: string, version: string, minsAgo: number, platform: 'android' | 'web' = 'android'): DeviceInfo =>
  ({ id, name: id, platform, kind: 'phone', version, user: 'jon', lastSeen: new Date(now.getTime() - minsAgo * 60000) })

describe('devices', () => {
  it('round-trips the check-in file', () => {
    const d = dev('tab', '1.0.30', 5)
    expect(deviceFromJson(deviceToJson(d))).toEqual(d)
    expect(deviceFromJson('not json')).toBeNull()
    expect(deviceFromJson('{"id":"x"}')).toBeNull()
  })
  it('compares versions', () => {
    expect(versionCmp('1.0.9', '1.0.30')).toBeLessThan(0)
    expect(versionCmp('1.0.30 + 2 changes (abc1234)', '1.0.30')).toBe(0)
    expect(newestVersion([dev('a', '1.0.28', 1), dev('b', '1.0.30', 1), dev('c', '', 1)])).toBe('1.0.30')
    expect(updateHint(dev('a', '1.0.28', 1, 'web'), '1.0.30')).toBe('Reopen to update')
    expect(updateHint(dev('a', '1.0.28', 1), '1.0.30')).toBe('Update the app')
    expect(updateHint(dev('a', '1.0.30', 1), '1.0.30')).toBeNull()
  })
  it('lists and describes devices', () => {
    const list = visibleDevices([dev('old', '1', 61 * 1440), dev('away', '1', 300), dev('on', '1', 3)], now)
    expect(list.map(d => d.id)).toEqual(['on', 'away'])
    expect(lastSeenText(dev('x', '1', 3), now)).toBe('Online')
    expect(lastSeenText(dev('x', '1', 40), now)).toBe('Last seen 40 min ago')
    expect(lastSeenText(dev('x', '1', 300), now)).toBe('Last seen 5 hr ago')
    expect(lastSeenText(dev('x', '1', 1440), now)).toBe('Last seen yesterday')
    expect(lastSeenText(dev('x', '1', 9 * 1440), now)).toBe('Last seen Dec 19')
  })
})
