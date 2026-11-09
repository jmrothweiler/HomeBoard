/*
 * The wall display's photo screensaver: finds the photos in a Nextcloud folder and picks them in a random order
 * that shows every photo once before any repeats. Same rules as the Android app (Photos.kt).
 */
import type { DavClient, DavResponse } from './dav'

/** A photo in the user's Nextcloud files. `path` is relative to their files ("Photos/Family/beach.jpg"). */
export interface PhotoFile { path: string; fileId: string | null; type: string }
/** A folder's direct contents, for the folder picker. */
export interface FolderListing { folders: string[]; photos: PhotoFile[] }

export const PHOTO_TYPES = ['image/jpeg', 'image/png', 'image/webp', 'image/gif', 'image/heic', 'image/heif']
const EXT: Record<string, string> = {
  jpg: 'image/jpeg', jpeg: 'image/jpeg', png: 'image/png', webp: 'image/webp', gif: 'image/gif', heic: 'image/heic', heif: 'image/heif',
}
/** At most this many photos are collected, and folders this deep, so a huge library doesn't stall the display. */
export const MAX_PHOTOS = 5000
export const MAX_DEPTH = 8
export const PHOTO_PROPS = '<d:resourcetype/><d:getcontenttype/><oc:fileid/>'

export function photoType(name: string, reported: string | null | undefined): string | null {
  const t = reported?.split(';')[0].trim().toLowerCase()
  if (t && PHOTO_TYPES.includes(t)) return t
  const dot = name.lastIndexOf('.')
  return dot < 0 ? null : EXT[name.slice(dot + 1).toLowerCase()] ?? null
}

const byName = (a: string, b: string) => {
  const x = a.slice(a.lastIndexOf('/') + 1), y = b.slice(b.lastIndexOf('/') + 1)
  return x.localeCompare(y, undefined, { sensitivity: 'base' })
}

/**
 * Turns a Depth: 1 PROPFIND of `folder` into its subfolders and photos. `userId` is the user's Nextcloud id.
 * Hidden names (starting with ".") are skipped.
 */
export function photoListing(responses: DavResponse[], userId: string, folder: string): FolderListing {
  const root = `/remote.php/dav/files/${userId}/`
  const self = folder.replace(/^\/+|\/+$/g, '')
  const folders: string[] = []
  const photos: PhotoFile[] = []
  for (const r of responses) {
    let p: string
    try { p = decodeURIComponent(/^https?:\/\//.test(r.href) ? new URL(r.href).pathname : r.href) } catch { continue }
    const at = p.indexOf(root)
    if (at < 0) continue
    const rel = p.slice(at + root.length).replace(/^\/+|\/+$/g, '')
    if (rel === self) continue
    const name = rel.slice(rel.lastIndexOf('/') + 1)
    if (!name || name.startsWith('.')) continue
    const rt = r.prop('DAV:', 'resourcetype')
    if (rt?.children.some(c => c.localName === 'collection')) { folders.push(rel); continue }
    const type = photoType(name, r.prop('DAV:', 'getcontenttype')?.textContent)
    if (!type) continue
    photos.push({ path: rel, fileId: r.prop('http://owncloud.org/ns', 'fileid')?.textContent.trim() || null, type })
  }
  folders.sort(byName)
  photos.sort((a, b) => a.path.localeCompare(b.path, undefined, { sensitivity: 'base' }))
  return { folders, photos }
}

/** A folder's subfolders and photos ("" = the top of the user's files). */
export async function listFolder(dav: DavClient, path: string): Promise<FolderListing> {
  const url = (await dav.fileUrl(path)).replace(/\/+$/, '') + '/'
  return photoListing(await dav.propfind(url, '1', PHOTO_PROPS), await dav.userId(), path)
}

/** All photos in `folder` (and its subfolders when `subfolders`), one folder at a time. */
export async function collectPhotos(list: (path: string) => Promise<FolderListing>, folder: string, subfolders: boolean): Promise<PhotoFile[]> {
  const out: PhotoFile[] = []
  const queue: [string, number][] = [[folder.replace(/^\/+|\/+$/g, ''), 0]]
  while (queue.length && out.length < MAX_PHOTOS) {
    const [f, depth] = queue.shift()!
    let l: FolderListing
    // A subfolder that can't be read is skipped; the chosen folder itself must work.
    try { l = await list(f) } catch (e) { if (depth === 0) throw e; continue }
    out.push(...l.photos.slice(0, MAX_PHOTOS - out.length))
    if (subfolders && depth < MAX_DEPTH) for (const s of l.folders) queue.push([s, depth + 1])
  }
  return out
}

/** A screen-sized JPEG of the photo, made by Nextcloud, through HomeBoard's server (null without a file id). */
export function previewUrl(prefix: string, p: PhotoFile, w: number, h: number): string | null {
  return p.fileId ? `${prefix}/index.php/core/preview?fileId=${encodeURIComponent(p.fileId)}&x=${w}&y=${h}&a=1&forceIcon=0` : null
}

/** "Photos/Family" → "Family"; "" → "All files" */
export const folderName = (path: string) => path.replace(/^\/+|\/+$/g, '').split('/').pop() || 'All files'

/** "Photos/Family/Summer" → ["", "Photos", "Photos/Family", "Photos/Family/Summer"] */
export function crumbs(path: string): string[] {
  const parts = path.split('/').filter(Boolean)
  return ['', ...parts.map((_, i) => parts.slice(0, i + 1).join('/'))]
}

/** "1 photo", "86 photos · 6 folders" */
export function countText(photos: number, folders: number): string {
  const p = photos === 1 ? '1 photo' : `${photos.toLocaleString('en-US')} photos`
  return folders === 0 ? p : folders === 1 ? `${p} · 1 folder` : `${p} · ${folders} folders`
}

/**
 * Deals photos in a random order: every photo once, then a fresh shuffle (never starting with the one just shown).
 * A new list keeps the place for photos still in it.
 */
export class PhotoDeck {
  private all: PhotoFile[] = []
  private order: PhotoFile[] = []
  private last: PhotoFile | null = null
  constructor(private random: () => number = Math.random) {}

  get size() { return this.all.length }

  setPhotos(photos: PhotoFile[]) {
    const keep = new Set(photos.map(p => p.path))
    this.all = photos
    this.order = this.order.filter(p => keep.has(p.path))
  }

  next(): PhotoFile | null {
    if (!this.all.length) return null
    if (!this.order.length) {
      const s = [...this.all]
      for (let i = s.length - 1; i > 0; i--) { const j = Math.floor(this.random() * (i + 1)); [s[i], s[j]] = [s[j], s[i]] }
      if (s.length > 1 && this.last && s[0].path === this.last.path) s.push(s.shift()!)
      this.order = s
    }
    return (this.last = this.order.shift()!)
  }
}
