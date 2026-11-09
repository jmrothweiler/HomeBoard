// What the web server's push notifications say, and when. The server runs this (bundled into server/gen/core.mjs)
// every minute for each phone or browser that turned notifications on; the tests check it directly.
import { addDays, hhmm, slotLabel, ymd } from './dates'
import { binsOn, doseAt, doseKey, dosesDue, houseFromJson, memberById, type House } from './house'

/** What one device asked to be told about. members: whose medications (a medication for no one in particular always counts). */
export interface PushPlan { meds: boolean; trash: boolean; members: string[] }

export interface Reminder { key: string; title: string; body: string; url: string }

/** A dose only goes out within this long of when it was due, so turning notifications on doesn't send old ones. */
export const LATE_MINUTES = 60
/** Trash reminders: the evening before, and the morning of pickup. */
export const TRASH_EVENING = '19:00'
export const TRASH_MORNING = '06:30'

export function remindersDue(h: House, now: Date, plan: PushPlan): Reminder[] {
  const out: Reminder[] = []
  if (plan.meds) {
    for (const d of dosesDue(h, now)) {
      const who = d.med.memberId
      if (who != null && !plan.members.includes(who)) continue
      // A snoozed dose comes back with a new key when the snooze runs out.
      const from = d.log?.snoozeUntil ?? doseAt(d)
      if (now.getTime() - from.getTime() > LATE_MINUTES * 60000) continue
      const m = memberById(h, who)
      out.push({
        key: `med|${doseKey(d)}|${d.log?.snoozeUntil?.getTime() ?? ''}`,
        title: `Medication time${m ? ' for ' + m.name : ''}`,
        body: `${d.med.name}${d.med.dose ? ' · ' + d.med.dose : ''} — ${slotLabel(d.slot)}`,
        url: '/#meds',
      })
    }
  }
  if (plan.trash) {
    const t = h.trash, today = ymd(now), time = hhmm(now)
    const words = (b: { trash: boolean; recycling: boolean }) => (b.trash && b.recycling ? 'Trash & recycling' : b.trash ? 'Trash' : 'Recycling')
    const tm = addDays(today, 1), bt = binsOn(t, tm)
    if (t.eveningBefore && (bt.trash || bt.recycling) && !t.done.includes(tm) && time >= TRASH_EVENING)
      out.push({ key: `trash|${tm}|evening`, title: `${words(bt)} tomorrow`, body: 'Put the bins out tonight.', url: '/#today' })
    const b = binsOn(t, today)
    if (t.morning && (b.trash || b.recycling) && !t.done.includes(today) && time >= TRASH_MORNING && time < '12:00')
      out.push({ key: `trash|${today}|morning`, title: `${words(b)} day`, body: 'Bins go to the curb this morning.', url: '/#today' })
  }
  return out
}

/** For the server: read the house file's text and work out the reminders. */
export const remindersFromText = (houseText: string, now: Date, plan: PushPlan) => remindersDue(houseFromJson(houseText), now, plan)
