import { describe, expect, it } from 'vitest'
import { DavClient } from '../src/core/dav'
import { PhotoDeck, collectPhotos, countText, crumbs, folderName, listFolder, photoType, previewUrl, type PhotoFile } from '../src/core/photos'
import { FakeNextcloud, demoPhotos, fakeHttp } from './fake-nextcloud.mjs'

describe('photo screensaver', () => {
  const fake = new FakeNextcloud()
  demoPhotos(fake)
  fake.files.set('Photos/Family/.thumb.jpg', { body: Buffer.from('x'), etag: '"h"', type: 'image/jpeg' })
  fake.files.set('Photos/Family/IMG_1.HEIC', { body: Buffer.from('x'), etag: '"i"', type: 'application/octet-stream' })
  const dav = new DavClient(fakeHttp(fake), '/nc')
  const list = (p: string) => listFolder(dav, p)

  it('lists a folder: subfolders and photos, hidden files and non-photos left out', async () => {
    const l = await list('Photos/Family')
    expect(l.folders).toEqual(['Photos/Family/Summer + Lake'])
    expect(l.photos.map(p => p.path)).toEqual(['Photos/Family/Fall hike.jpg', 'Photos/Family/IMG_1.HEIC', 'Photos/Family/Lake sunset.jpg', 'Photos/Family/Snow day.jpg'])
    expect(l.photos.find(p => p.path.endsWith('HEIC'))?.type).toBe('image/heic')
    expect(l.photos.every(p => p.fileId)).toBe(true)
    expect((await list('')).folders).toEqual(['Documents', 'Photos'])
  })

  it('collects photos from subfolders, or not', async () => {
    expect((await collectPhotos(list, 'Photos/Family', true)).length).toBe(6)
    expect((await collectPhotos(list, 'Photos/Family', false)).length).toBe(4)
    await expect(collectPhotos(list, 'Nope', true)).rejects.toThrow()
    const skipBad = async (p: string) => { if (p.includes('Summer')) throw new Error('no'); return list(p) }
    expect((await collectPhotos(skipBad, 'Photos/Family', true)).length).toBe(4)
  })

  it('preview addresses go through HomeBoard\'s server', async () => {
    const [p] = (await list('Photos/Family')).photos
    expect(previewUrl('/nc', p, 1920, 1080)).toBe(`/nc/index.php/core/preview?fileId=${p.fileId}&x=1920&y=1080&a=1&forceIcon=0`)
    expect(previewUrl('/nc', { ...p, fileId: null }, 1, 1)).toBeNull()
    const res = fake.handle('GET', `/index.php/core/preview?fileId=${p.fileId}&x=10&y=10`, { authorization: 'Basic ' + Buffer.from('jon:app-pass-123').toString('base64') })
    expect(res.code).toBe(200)
  })

  it('labels', () => {
    expect(photoType('a.JPEG', null)).toBe('image/jpeg')
    expect(photoType('a.txt', 'text/plain')).toBeNull()
    expect(folderName('')).toBe('All files')
    expect(folderName('Photos/Family')).toBe('Family')
    expect(crumbs('Photos/Family')).toEqual(['', 'Photos', 'Photos/Family'])
    expect(countText(1240, 14)).toBe('1,240 photos · 14 folders')
    expect(countText(1, 1)).toBe('1 photo · 1 folder')
  })

  it('deals every photo once per round, without repeating across rounds', () => {
    const ps: PhotoFile[] = [1, 2, 3, 4, 5].map(i => ({ path: `p${i}.jpg`, fileId: String(i), type: 'image/jpeg' }))
    let seed = 7
    const deck = new PhotoDeck(() => ((seed = (seed * 16807) % 2147483647) / 2147483647))
    deck.setPhotos(ps)
    for (let round = 0; round < 20; round++) {
      const got = ps.map(() => deck.next()!.path)
      expect(new Set(got).size).toBe(5)
      const nextFirst = deck.next()!.path
      expect(nextFirst).not.toBe(got[4])
      deck.setPhotos(ps)   // same list: keeps its place
      ps.slice(1).forEach(() => deck.next())
    }
    deck.setPhotos(ps.slice(0, 2))
    for (let i = 0; i < 6; i++) expect(['p1.jpg', 'p2.jpg']).toContain(deck.next()!.path)
    const empty = new PhotoDeck()
    expect(empty.next()).toBeNull()
  })
})
