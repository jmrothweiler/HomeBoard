process.env.TZ = 'America/Chicago'
import crypto from 'node:crypto'
import { describe, expect, it } from 'vitest'
import { emptyHouse, withLog, type House, type Med } from '../src/core/house'
import { remindersDue } from '../src/core/push'
// @ts-expect-error plain JS server module
import { allowedEndpoint, encrypt, vapidAuth } from '../server/push.mjs'

const drops: Med = { id: 'dr', memberId: 'leo', name: 'Allergy drops', dose: '2 drops', times: ['07:30'], days: [1, 2, 3, 4, 5, 6, 7], notes: null, active: true, created: '2026-01-01' }
const vit: Med = { ...drops, id: 'vd', memberId: 'sara', name: 'Vitamin D', dose: null, times: ['07:30'] }
const fish: Med = { ...drops, id: 'fo', memberId: null, name: 'Fish oil', dose: null, times: ['07:30'] }
const h: House = { ...emptyHouse(), members: [{ id: 'leo', name: 'Leo', color: '#f80' }, { id: 'sara', name: 'Sara', color: '#e49' }], meds: [drops, vit, fish] }
const at = (hh: number, mm: number, day = 10) => new Date(2026, 10, day, hh, mm)
const plan = { meds: true, trash: true, members: ['leo'] }

describe('push reminders', () => {
  it('sends due doses for the chosen people, once they are due', () => {
    expect(remindersDue(h, at(7, 29), plan)).toEqual([])
    const r = remindersDue(h, at(7, 31), plan)
    expect(r.map(x => x.title)).toEqual(['Medication time for Leo', 'Medication time'])   // Sara's isn't chosen; Fish oil is for anyone
    expect(r[0].body).toBe('Allergy drops · 2 drops — 7:30 AM')
    expect(r[0].url).toBe('/#meds')
    expect(remindersDue(h, at(8, 45), plan)).toEqual([])   // over an hour late: not sent
  })
  it('skips doses already taken, and sends again when a snooze runs out', () => {
    const taken = withLog(h, 'dr', '2026-11-10', '07:30', { state: 'taken', at: at(7, 31), by: null, snoozeUntil: null })
    expect(remindersDue(taken, at(7, 35), plan).map(x => x.body)).not.toContain('Allergy drops · 2 drops — 7:30 AM')
    const snoozed = withLog(h, 'dr', '2026-11-10', '07:30', { state: 'snoozed', at: at(7, 31), by: null, snoozeUntil: at(7, 41) })
    expect(remindersDue(snoozed, at(7, 35), plan).some(x => x.body.startsWith('Allergy'))).toBe(false)
    const again = remindersDue(snoozed, at(7, 42), plan).find(x => x.body.startsWith('Allergy'))!
    expect(again.key).not.toBe(remindersDue(h, at(7, 31), plan)[0].key)
  })
  it('reminds about trash the evening before and that morning', () => {
    const th: House = { ...h, meds: [], trash: { trash: { weekday: 3, everyOther: false, anchor: null }, recycling: null, eveningBefore: true, morning: true, delayed: [], done: [] } }
    expect(remindersDue(th, at(18, 59), plan)).toEqual([])
    expect(remindersDue(th, at(19, 0), plan).map(x => x.title)).toEqual(['Trash tomorrow'])
    expect(remindersDue(th, at(6, 31, 11), plan).map(x => x.title)).toEqual(['Trash day'])
    expect(remindersDue({ ...th, trash: { ...th.trash, done: ['2026-11-11'] } }, at(6, 31, 11), plan)).toEqual([])
    expect(remindersDue(th, at(19, 0), { ...plan, trash: false })).toEqual([])
  })
})

describe('push messages', () => {
  it('encrypts so only the device can read it (RFC 8291)', () => {
    // The "phone": its key pair and auth secret.
    const ua = crypto.createECDH('prime256v1'); ua.generateKeys()
    const auth = crypto.randomBytes(16)
    const sub = { p256dh: ua.getPublicKey().toString('base64url'), auth: auth.toString('base64url') }
    const body: Buffer = encrypt('{"title":"Hi"}', sub)
    // Decrypt the way a browser does.
    const salt = body.subarray(0, 16), idlen = body[20], asPublic = body.subarray(21, 21 + idlen), ct = body.subarray(21 + idlen)
    expect(body.readUInt32BE(16)).toBe(4096)
    const shared = ua.computeSecret(asPublic)
    const ikm = Buffer.from(crypto.hkdfSync('sha256', shared, auth, Buffer.concat([Buffer.from('WebPush: info\0'), ua.getPublicKey(), asPublic]), 32))
    const cek = Buffer.from(crypto.hkdfSync('sha256', ikm, salt, Buffer.from('Content-Encoding: aes128gcm\0'), 16))
    const nonce = Buffer.from(crypto.hkdfSync('sha256', ikm, salt, Buffer.from('Content-Encoding: nonce\0'), 12))
    const d = crypto.createDecipheriv('aes-128-gcm', cek, nonce)
    d.setAuthTag(ct.subarray(ct.length - 16))
    const plain = Buffer.concat([d.update(ct.subarray(0, ct.length - 16)), d.final()])
    expect(plain.subarray(0, -1).toString()).toBe('{"title":"Hi"}')
    expect(plain[plain.length - 1]).toBe(2)
  })
  it('signs the VAPID token with the server key', () => {
    const { publicKey, privateKey } = crypto.generateKeyPairSync('ec', { namedCurve: 'prime256v1' })
    const jwk = publicKey.export({ format: 'jwk' }) as { x: string; y: string }
    const keys = { publicKey: Buffer.concat([Buffer.from([4]), Buffer.from(jwk.x, 'base64url'), Buffer.from(jwk.y, 'base64url')]).toString('base64url'), privateJwk: privateKey.export({ format: 'jwk' }) }
    const h = vapidAuth('https://web.push.apple.com/abc', keys, 'https://example.com')
    const [, t, k] = /^vapid t=([^,]+), k=(.+)$/.exec(h)!
    expect(k).toBe(keys.publicKey)
    const [a, b, sig] = t.split('.')
    expect(JSON.parse(Buffer.from(b, 'base64url').toString()).aud).toBe('https://web.push.apple.com')
    expect(crypto.verify('sha256', Buffer.from(`${a}.${b}`), { key: publicKey, dsaEncoding: 'ieee-p1363' }, Buffer.from(sig, 'base64url'))).toBe(true)
  })
  it('only talks to real push services', () => {
    expect(allowedEndpoint('https://web.push.apple.com/QWxx')).toBe(true)
    expect(allowedEndpoint('https://fcm.googleapis.com/fcm/send/x')).toBe(true)
    expect(allowedEndpoint('https://updates.push.services.mozilla.com/wpush/v2/x')).toBe(true)
    expect(allowedEndpoint('http://web.push.apple.com/x')).toBe(false)
    expect(allowedEndpoint('https://192.168.1.5/x')).toBe(false)
    expect(allowedEndpoint('https://evil.example.com/web.push.apple.com')).toBe(false)
  })
})
