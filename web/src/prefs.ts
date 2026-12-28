/* Settings that belong to this browser (like the Android app's per-device settings). */

export interface Prefs {
  visibleCalendars: string[] | null    // null = all
  todoList: string | null
  groceryList: string | null
  mealsCalendar: string | null
  houseFolder: string
  remindMembers: string[]              // people whose medication reminders this browser shows
  notify: boolean                      // desktop notifications for reminders
  push: boolean                        // notifications sent by the HomeBoard server, even when HomeBoard is closed
  pushTrash: boolean                   // …including trash & recycling reminders
  wallMode: boolean
  nightDim: boolean
  nightStart: string
  nightEnd: string
  calendarWeek: boolean
  calendarView?: 'month' | 'week' | 'day'   // newer than calendarWeek, which older versions saved
  monthFirstDay: number                // 7 = Sunday, 1 = Monday
  weekFirstDay: number
  displaySize: 'large' | 'medium' | 'small'
  /** 2 = current sizes. Before, sizes were a step bigger: that Medium is now Large, that Small is now Medium. */
  sizeV?: number
  theme: 'system' | 'light' | 'dark'
  deviceName: string
  /** This browser's id for the Devices card in Settings (made the first time it checks in). */
  deviceId: string | null
  weatherCard: 'full' | 'compact'    // which weather card the Today screen shows
  phoneTabs: string[]                 // the 4 tabs in the bottom bar on a phone; the rest are under More
  // Wall display photo screensaver: random photos from a Nextcloud folder ("" = all files) after the screen is idle
  photoSaver: boolean
  photoFolder: string | null
  photoSubfolders: boolean
  photoStartMin: number
  photoEverySec: number
  photoOverlay: boolean                // clock, next event and weather on top of the photos
  photoFit: 'fill' | 'whole'           // fill crops; whole shows all of it on a blurred copy
}

const DEFAULTS: Prefs = {
  visibleCalendars: null, todoList: null, groceryList: null, mealsCalendar: null, houseFolder: 'HomeBoard',
  remindMembers: [], notify: false, push: false, pushTrash: true, wallMode: false, nightDim: true, nightStart: '22:00', nightEnd: '06:30',
  calendarWeek: false, monthFirstDay: 7, weekFirstDay: 7, displaySize: 'large', sizeV: 2, theme: 'system', deviceName: 'Web browser', deviceId: null, weatherCard: 'full', phoneTabs: ['today', 'calendar', 'shopping', 'meds'],
  photoSaver: false, photoFolder: null, photoSubfolders: true, photoStartMin: 3, photoEverySec: 20, photoOverlay: true, photoFit: 'fill',
}

const KEY = 'homeboard.prefs'

export function loadPrefs(): Prefs {
  try {
    const raw = localStorage.getItem(KEY)
    if (raw) {
      const saved = JSON.parse(raw)
      const p = { ...DEFAULTS, ...saved } as Prefs
      // Saved before the sizes moved down a step: keep the same look.
      if (saved.sizeV !== 2) p.displaySize = saved.displaySize === 'small' ? 'medium' : 'large'
      return { ...p, sizeV: 2 }
    }
  } catch { /* private window or blocked storage */ }
  return { ...DEFAULTS }
}

export function savePrefs(p: Prefs) {
  try { localStorage.setItem(KEY, JSON.stringify(p)) } catch { /* ignore */ }
}
