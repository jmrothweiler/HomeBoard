// Web Push for HomeBoard: lock-screen notifications on phones (including iPhones with HomeBoard on the home screen)
// and browsers, sent by this server so they arrive even when HomeBoard isn't open.
//
// Standards, done with Node's own crypto (no dependencies): VAPID (RFC 8292) to identify this server to the push
// service, and aes128gcm message encryption (RFC 8291 / RFC 8188) so only the subscribed device can read a message.
import crypto from 'node:crypto'
import fs from 'node:fs'
import path from 'node:path'

const b64u = buf => Buffer.from(buf).toString('base64url')
const unb64u = s => Buffer.from(s, 'base64url')

/* ------------------------------------------------------------------ VAPID */

/** This server's VAPID key pair, made on first use and kept in DATA_DIR/vapid.json (private: 0600). */
export function vapidKeys(dataDir) {
  const file = path.join(dataDir, 'vapid.json')
  try {
    const k = JSON.parse(fs.readFileSync(file, 'utf8'))
    if (k.publicKey && k.privateJwk) return k
  } catch { /* make new ones */ }
  const { publicKey, privateKey } = crypto.generateKeyPairSync('ec', { namedCurve: 'prime256v1' })
  const jwk = publicKey.export({ format: 'jwk' })
  const k = { publicKey: b64u(Buffer.concat([Buffer.from([4]), unb64u(jwk.x), unb64u(jwk.y)])), privateJwk: privateKey.export({ format: 'jwk' }) }
  fs.mkdirSync(dataDir, { recursive: true })
  fs.writeFileSync(file, JSON.stringify(k), { mode: 0o600 })
  return k
}

/** The Authorization header for a push service: a short-lived ES256-signed token (RFC 8292). */
export function vapidAuth(endpoint, keys, subject) {
  const header = b64u(JSON.stringify({ typ: 'JWT', alg: 'ES256' }))
  const claims = b64u(JSON.stringify({ aud: new URL(endpoint).origin, exp: Math.floor(Date.now() / 1000) + 12 * 3600, sub: subject }))
  const key = crypto.createPrivateKey({ key: keys.privateJwk, format: 'jwk' })
  const sig = crypto.sign('sha256', Buffer.from(`${header}.${claims}`), { key, dsaEncoding: 'ieee-p1363' })
  return `vapid t=${header}.${claims}.${b64u(sig)}, k=${keys.publicKey}`
}

/* ------------------------------------------------------------------ encryption (RFC 8291) */

/** Encrypts a message for one subscription ({ p256dh, auth } from the browser). Returns the request body. */
export function encrypt(payload, sub, { salt = crypto.randomBytes(16), ecdh = null } = {}) {
  const uaPublic = unb64u(sub.p256dh)
  const authSecret = unb64u(sub.auth)
  if (!ecdh) { ecdh = crypto.createECDH('prime256v1'); ecdh.generateKeys() }   // a fresh key for every message
  const asPublic = ecdh.getPublicKey()
  const shared = ecdh.computeSecret(uaPublic)
  const keyInfo = Buffer.concat([Buffer.from('WebPush: info\0'), uaPublic, asPublic])
  const ikm = Buffer.from(crypto.hkdfSync('sha256', shared, authSecret, keyInfo, 32))
  const cek = Buffer.from(crypto.hkdfSync('sha256', ikm, salt, Buffer.from('Content-Encoding: aes128gcm\0'), 16))
  const nonce = Buffer.from(crypto.hkdfSync('sha256', ikm, salt, Buffer.from('Content-Encoding: nonce\0'), 12))
  const cipher = crypto.createCipheriv('aes-128-gcm', cek, nonce)
  // One record: the message, then 0x02 to mark it as the last.
  const body = Buffer.concat([cipher.update(Buffer.concat([Buffer.from(payload), Buffer.from([2])])), cipher.final(), cipher.getAuthTag()])
  const rs = Buffer.alloc(4); rs.writeUInt32BE(4096)
  return Buffer.concat([salt, rs, Buffer.from([asPublic.length]), asPublic, body])
}

/** Sends one message. Returns the push service's status; 404 and 410 mean the subscription is gone. */
export async function sendPush(sub, payload, keys, subject, { fetchImpl = fetch, ttl = 3600 } = {}) {
  const r = await fetchImpl(sub.endpoint, {
    method: 'POST',
    headers: {
      Authorization: vapidAuth(sub.endpoint, keys, subject),
      'Content-Encoding': 'aes128gcm',
      'Content-Type': 'application/octet-stream',
      TTL: String(ttl),
      Urgency: 'high',
    },
    body: encrypt(JSON.stringify(payload), sub.keys),
  })
  return r.status
}

/** Only real push services get messages (keeps this server from being pointed at arbitrary addresses). */
export function allowedEndpoint(u) {
  try {
    const x = new URL(u)
    if (x.protocol !== 'https:') return false
    return [/\.push\.apple\.com$/, /^fcm\.googleapis\.com$/, /\.googleapis\.com$/, /\.push\.services\.mozilla\.com$/, /\.notify\.windows\.com$/,
      /^web\.push\.apple\.com$/].some(re => re.test(x.hostname))
  } catch { return false }
}
