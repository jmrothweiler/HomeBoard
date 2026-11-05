/* Settings that belong to this browser (like the Android app's per-device settings). */

export interface Prefs {
  visibleCalendars: string[] | null    // null = all
  todoList: string | null
  groceryList: string | null
  mealsCalendar: string | null
  houseFolder: string
  remindMembers: string[]              // people whose medication reminders this browser shows
  notify: boolean                      // desktop notifications for reminders
  wallMode: boolean
  nightDim: boolean
  nightStart: string
  nightEnd: string
  calendarWeek: boolean
  monthFirstDay: number                // 7 = Sunday, 1 = Monday
  weekFirstDay: number
  displaySize: 'large' | 'medium' | 'small'
  theme: 'system' | 'light' | 'dark'
  deviceName: string
  weatherCard: 'full' | 'compact'    // which weather card the Today screen shows
}

const DEFAULTS: Prefs = {
  visibleCalendars: null, todoList: null, groceryList: null, mealsCalendar: null, houseFolder: 'HomeBoard',
  remindMembers: [], notify: false, wallMode: false, nightDim: true, nightStart: '22:00', nightEnd: '06:30',
  calendarWeek: false, monthFirstDay: 7, weekFirstDay: 7, displaySize: 'medium', theme: 'system', deviceName: 'Web browser', weatherCard: 'full',
}

const KEY = 'homeboard.prefs'

export function loadPrefs(): Prefs {
  try {
    const raw = localStorage.getItem(KEY)
    if (raw) return { ...DEFAULTS, ...JSON.parse(raw) }
  } catch { /* private window or blocked storage */ }
  return { ...DEFAULTS }
}

export function savePrefs(p: Prefs) {
  try { localStorage.setItem(KEY, JSON.stringify(p)) } catch { /* ignore */ }
}
