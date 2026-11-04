/*
 * Read-modify-write of the shared JSON files with ETag checks, so two devices saving at the same
 * moment never overwrite each other: the loser re-reads and re-applies its change.
 */
import { DavError, type DavClient } from './dav'
import { emptyHouse, houseFromJson, houseToJson, type House } from './house'
import { applyOp, boardFromJson, boardToJson, emptyBoard, type Board, type BoardOp } from './board'

const sleep = (ms: number) => new Promise(r => setTimeout(r, ms))
const dir = (folder: string) => folder.replace(/^\/+|\/+$/g, '') || 'HomeBoard'

export class HouseStore {
  readonly path: string
  constructor(private dav: DavClient, folder: string) { this.path = dir(folder) + '/house.json' }

  private parse(text: string): House {
    try { return text.trim() ? houseFromJson(text) : emptyHouse() } catch (e) {
      throw new DavError(`${this.path} in Nextcloud isn't valid HomeBoard data (${(e as Error).message}). Fix or delete that file.`)
    }
  }

  async load(): Promise<House> {
    const got = await this.dav.getFile(this.path)
    return got ? this.parse(got[0]) : emptyHouse()
  }

  async update(change: (h: House) => House): Promise<House> {
    for (let attempt = 0; attempt < 6; attempt++) {
      const listed = attempt > 0 ? await this.dav.fileEtag(this.path) : null
      const got = await this.dav.getFile(this.path)
      const next = change(got ? this.parse(got[0]) : emptyHouse())
      if (await this.dav.putFile(this.path, houseToJson(next), listed ?? got?.[1] ?? null, !got)) return next
      await sleep(150 * (attempt + 1))
    }
    throw new DavError('Nextcloud kept refusing to save HomeBoard/house.json (its version check failed every time). Try again in a moment.')
  }
}

export class BoardStore {
  private readonly dir: string
  constructor(private dav: DavClient, folder: string) { this.dir = dir(folder) + '/boards' }
  path(id: string) { return `${this.dir}/${id}.json` }

  async load(id: string): Promise<Board> {
    const got = await this.dav.getFile(this.path(id))
    return got ? boardFromJson(got[0]) : emptyBoard()
  }

  async apply(id: string, ops: BoardOp[], by: string | null): Promise<Board> {
    const p = this.path(id)
    for (let attempt = 0; attempt < 6; attempt++) {
      const listed = attempt > 0 ? await this.dav.fileEtag(p) : null
      const got = await this.dav.getFile(p)
      const cur = got ? boardFromJson(got[0]) : emptyBoard()
      const next = { ...ops.reduce(applyOp, cur), updatedBy: by, updatedAt: new Date() }
      if (await this.dav.putFile(p, boardToJson(next), listed ?? got?.[1] ?? null, !got)) return next
      await sleep(120 * (attempt + 1))
    }
    throw new DavError("Nextcloud kept refusing to save the board. Try again in a moment.")
  }

  async delete(id: string) { try { await this.dav.deleteFile(this.path(id)) } catch { /* already gone */ } }
}
