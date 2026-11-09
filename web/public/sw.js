// HomeBoard's service worker: shows the reminders the HomeBoard server pushes (medications, trash day), even when
// HomeBoard isn't open, and opens the right screen when one is tapped. It doesn't cache anything.
self.addEventListener('install', () => self.skipWaiting())
self.addEventListener('activate', e => e.waitUntil(self.clients.claim()))

self.addEventListener('push', e => {
  let m = {}
  try { m = e.data ? e.data.json() : {} } catch { m = { body: e.data ? e.data.text() : '' } }
  e.waitUntil(self.registration.showNotification(m.title || 'HomeBoard', {
    body: m.body || '',
    tag: m.tag || undefined,
    icon: '/icon-192.png',
    badge: '/icon-192.png',
    data: { url: m.url || '/' },
  }))
})

self.addEventListener('notificationclick', e => {
  e.notification.close()
  const url = new URL((e.notification.data && e.notification.data.url) || '/', self.location.origin).href
  e.waitUntil((async () => {
    const wins = await self.clients.matchAll({ type: 'window', includeUncontrolled: true })
    for (const w of wins) {
      if (new URL(w.url).origin === self.location.origin) {
        await w.focus()
        try { await w.navigate(url) } catch { w.postMessage({ open: url }) }
        return
      }
    }
    await self.clients.openWindow(url)
  })())
})
