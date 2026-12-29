# HomeBoard

A household calendar, to-do list, grocery list and medication reminders. Everything
is stored in your Nextcloud. The same app runs on the kitchen wall tablet and on
everyone's phone, and every device stays in sync.

## Web version

There's also a web version for computers, in [`web/`](web/README.md). It runs on its own server (e.g.
`homeboard.example.com`) and uses the same Nextcloud data, so it stays in sync with the app. On an
**iPhone** it works as an app from the home screen, with a bottom tab bar and lock-screen medication and trash
reminders (see "iPhone" in the web README).

## Where your data lives in Nextcloud

| What | Stored as | Also visible in |
|---|---|---|
| Calendar events | Your Nextcloud calendars (CalDAV) | Nextcloud Calendar, phone calendar apps |
| To-do list | A Nextcloud **Tasks** list | Nextcloud Tasks app |
| Shopping list | Another Nextcloud **Tasks** list (store = tag) | Nextcloud Tasks app |
| Dinner plan | A Nextcloud calendar (e.g. "Meals"), one event per dinner | Nextcloud Calendar, phone calendars |
| Recipes | The Nextcloud **Cookbook** app | Cookbook app |
| Whiteboards | `HomeBoard/boards/*.json` (pictures in `HomeBoard/Board pictures/`) | Nextcloud Files |
| Device check-ins for Settings → Devices (name, version, account, last seen) | `HomeBoard/devices/*.json`, one per device | Nextcloud Files |
| People, stores, medications, dose log, as-needed medicines and doses, chores, trash schedule, weather place, tabs, shopping history | `HomeBoard/house.json` in Files | Nextcloud Files |

Nothing is stored only on a device, so a phone can be lost or replaced without losing anything.

## Install

1. On the phone or tablet, open the **Releases** page of this repository and download the newest
   `HomeBoard-1.0.N.apk`.
2. Tap the file. If Android asks, allow your browser to *install unknown apps*.
3. Updates: download and install the newer APK over the old one. Your settings stay.

## First-time setup (do this once, on one device)

1. Open HomeBoard, enter your Nextcloud address and tap **Sign in with Nextcloud**. Approve
   in the browser page that opens; HomeBoard receives its own app password automatically.
2. **To-Do** tab → create a list (e.g. "HomeBoard To-Do"). **Shopping** tab → create "Shopping", then tap **+ Store** to add the shops you use.
3. **Settings → Household** → add each person and pick a color.
4. **Meds** tab → add medications with their times and days, either ongoing or for a date range (e.g. a 10-day
   antibiotic; reminders stop after the last day and it moves to **Finished**). Under **Medicine Cabinet**, add the medicines you give
   only when someone needs them (a fever reducer, allergy medicine). Each medicine can have several doses, each
   with its amount and the people who get it (e.g. 5 mL for Leo, 7.5 mL for Ava; a person can be in more than one), plus the wait between doses
   and the most doses in 24 hours from the label if you like.

## Sharing with the rest of the family

Each person signs in with their own Nextcloud account. For them to see the same lists and medications,
share these from the account that created them (in Nextcloud, with **Can edit**):

- the **HomeBoard To-Do** and **Shopping** lists: Nextcloud Calendar or Tasks → list menu → *Share* → add the user,
  tick *Can edit*;
- the **HomeBoard** folder: Nextcloud Files → *Share* → add the user, *Can edit*;
- any calendars you want on the wall display (read-only is fine).

Then on their device: To-Do and Shopping tabs → pick the shared list. If their shared folder shows up under
a different name (e.g. "HomeBoard (2)"), set it under **Settings → Lists → Shared data folder**.

Tip: the wall tablet can use a separate "family" Nextcloud account that everything is shared with.

## Calendar and shopping

- **Calendar:** switch between **Month** and **Week** at the top. Each device remembers its choice. On the
  tablet the week is a time grid; on a phone it's a day-by-day list.
  **Day** shows one day on a time grid with each event's times in full (and its location on a tablet or computer,
  next to a small month for jumping to any day); ‹ › move a day at a time, and tapping a day in Week opens it.
  The month shows event names in each day (a day with one event wraps its name over several lines; tablets and
  computers also show start times), and an event lasting several days is one bar across those days. Tap a day for
  its full list.
- **Event colors:** an event can have its own color instead of its calendar's: pick one under **Color** when adding
  it, or tap the event and pick one there (for a repeating event, every occurrence). **Calendar** goes back to the
  calendar's color. Colors are saved in the event the standard way, so Nextcloud's Calendar shows them too (as the
  nearest named color); a color changed there is picked up here.
- **Phones** always have the tab bar at the bottom, whatever the display size; tablets have it down the side.
- **Shopping:** one shared list, split by store. The store dropdown at the top shows **All stores** (everything,
  grouped by store) or one store's items, A–Z, with how many are on the list for each; **+ Add a store…** is at the
  bottom of it, and the pencil next to it renames or removes the store you're looking at (its items become
  "Any store"). Items can also be "Any store". Tapping the **Add an item…** box lists things bought before that
  aren't on the list (newest first); typing narrows the list. Tap as many as you need, or press Enter to add exactly
  what you typed. Each store can have an icon: type its
  website and tap **Get icon from website** (it uses the site's own icon, falling back to DuckDuckGo's
  icon service), and **Use the icon's color** to match the store's color to its logo.

## Meals, chores and trash day

- **Meals:** needs the free **Cookbook** app in Nextcloud (an admin installs it under Apps). The Meals tab
  shows the week's dinners; tap **+ Plan dinner** to pick a recipe or type something like "Leftovers".
  **Recipes** lists your cookbook; **Add from website** imports a recipe from its page. In a recipe, tick
  the ingredients you need, pick a store and tap **Add to Shopping**. **Add this week's ingredients**
  gathers everything the planned dinners need that isn't already on the list. Dinners are events in a
  "Meals" calendar (HomeBoard creates it); share it with the family so everyone sees the plan.
- **Weather:** a 7-day forecast, the next 12 hours, and a weather card on Today. The forecast comes from
  [Open-Meteo](https://open-meteo.com/) (free, no account). Pick the place under **Settings → Weather** by ZIP code or
  town; it's shared by the whole household. Each device chooses its Today card under **Settings → Weather**: **Full**
  (with a 5-day strip) or **Compact** (current weather plus one line about rain, snow, storms, heat, cold or wind in the
  next three days).
- **Calendars:** **Settings → Calendars to show** lists every calendar in your Nextcloud account, including
  subscriptions (calendars added from a link, shown read only). Tap a calendar's colour to change it; the colour is
  saved in Nextcloud, so it matches the Nextcloud Calendar app and every device signed in to that account.
- **Chores:** off until you switch it on in **Settings → Tabs**. Each person gets a column of today's
  chores; chores can rotate between people and earn kids 1–3 stars (weekly totals reset on Sunday).
- **Trash & recycling:** set the pickup days in **Settings → Trash & recycling**. Today shows a banner the
  evening before (from 5 PM) and on pickup morning until someone taps **Bins are out**. **Delay a day**
  handles holiday weeks.
- **Board:** a family whiteboard. Draw with a finger (pen, highlighter, eraser, 8 colors, 3 sizes), add
  sticky notes (drag to move, tap to edit), and keep several boards. Boards are saved in
  `HomeBoard/boards/` and sync between devices within seconds. **Save as picture** puts a PNG in
  `HomeBoard/Board pictures/`.
- **Settings → Tabs** turns Weather, To-Do, Shopping, Meals, Chores, Board and Meds on or off for the whole household.
- If To-Do and Shopping ever show the same items, they're pointed at the same Nextcloud list; the app shows
  a warning with a one-tap fix.

## New events

**+ Event** takes a start time and either an end time or a **Length** (15 minutes to 3 hours), and can **Repeat**:
daily, weekly (on any days), monthly (on the date or e.g. the 2nd Tuesday), yearly, or a custom "every N days /
weeks / months / years", ending never, on a date, or after a number of times. Repeating events are saved with your
time zone, so they keep their local time when the clocks change. Change or delete a repeating event in the
Nextcloud Calendar app.

## Recipes

Meals → **Recipes** → **+ New recipe**, or open a recipe and tap **Edit** or **Delete**. The editor has the name,
description, category, keywords, servings, prep and cook time, ingredients and steps (one per line, so you can paste
them in), a picture link and the recipe's website. Everything is saved in Nextcloud Cookbook; fields HomeBoard doesn't
show (like nutrition) are kept as they are.

## As-needed medicines

Tap **+ Give** on the Meds tab or the Today screen to record a dose: who, which medicine (or **Other…** for a
one-off), the time and a note such as a temperature. Pick the medicine first and only the people it's set up
for stay lit; pick the person first and only their medicines stay lit. Their dose is filled in for you when they
have just one; someone set up for more than one dose picks it (**Other amount…** for anything different). Tap a chosen chip again to clear it. If the medicine has a wait or a daily limit,
the Meds tab shows **OK now** or **Next OK 1:40 PM** for each one, and the dose dialog warns when a dose
would be too soon. Today lists the doses given today, and keeps each person's latest dose of a medicine past midnight
while it isn't OK to give again yet and for 8 hours after it becomes OK. There are no alerts for these. Medication history is kept for good; tap a dose to fix or delete it.
HomeBoard only checks against the limits you enter, so copy them from the package label.

**History:** Meds tab → **History** opens a page listing the medications given (scheduled, as-needed, or both)
and, with **Missed** ticked, the doses that were skipped or missed (on their own or alongside the rest) for one person or everyone, for the last 7 or 30 days, this or last month, or
any other dates, newest or oldest first. **Save** keeps it as a PDF (e.g. for the doctor) or a
spreadsheet (CSV) for Excel or Google Sheets; **Print** prints it.

## The wall tablet

**Settings → This device → Wall display mode**:

- the screen stays on, the system bars are hidden, and it returns to **Today** after 3 minutes untouched;
- when any dose is due, a full-screen **Medication time** alert appears and chimes every 45 seconds
  until someone taps **Taken**, **Snooze 10 min** or **Skip**;
- the screen dims at night (default 10 pm – 6:30 am); a tap wakes it for two minutes.

**Photo screensaver** (Settings → Photo screensaver, shown when Wall display mode is on): after the screen is left
alone for a while (1, 3, 5 or 10 minutes), random photos from a Nextcloud folder you choose fill the screen and
cross-fade every 10 s – 5 min, with the clock, date, next event and weather on top (can be switched off). Every photo
is shown once before any repeats; subfolders are included unless you switch that off. A tap brings HomeBoard back.
Medication alerts still appear over it, and at night the usual dimming takes over. Photos are loaded as screen-sized
previews made by Nextcloud, so big camera files don't slow the tablet (JPEG, PNG, WebP, GIF and HEIC; HEIC needs
Nextcloud's HEIC previews switched on). Folders shared with you work too.

Recommended tablet settings: keep it plugged in, turn on Android's **App pinning** (Settings → Security)
and pin HomeBoard, and allow *full-screen notifications* for HomeBoard if Android 14+ asks.

## Phones

**Settings → This device → Medication reminders on this phone for:** tick the people whose reminders this
phone should show. Reminders arrive as notifications with **Taken / Snooze / Skip** buttons, repeat every
15 minutes until handled, and disappear on every device once someone handles the dose. A dose not handled
within 4 hours is marked **Missed**: its row on Today and Meds turns red, and the card shows how many were missed.
**Mark given** on a missed dose asks when it was given (just now, at the scheduled time, or another time), so
History shows the right time.

If reminders arrive late: Android Settings → Apps → HomeBoard → Battery → **Unrestricted**.

## What syncs when

- The app refreshes from Nextcloud every 45 seconds while it is open, and after every change.
- In the background, reminders are scheduled for exact times and the schedule is refreshed hourly.
- Each device checks in every 15 minutes while HomeBoard is open. **Settings → Devices** lists every phone, tablet
  and browser: online (checked in within 20 minutes) or when it was last seen, and its version, with devices behind
  the newest flagged. ✕ takes an old one off the list; devices not seen for 60 days drop off by themselves.
- Repeating events are shown correctly but can only be changed in your calendar app. Events created in
  HomeBoard are single events and can be deleted from HomeBoard.

## Building

Every push to `main` builds a signed APK on GitHub Actions and publishes it as a release.
The signing key and its password are repository secrets, never files in the repository:
`KEYSTORE_BASE64` (the key file, base64-encoded: `base64 -w0 homeboard.jks`) and `KEYSTORE_PASSWORD`.
Keep a copy of the key file and its password somewhere safe — without them, future versions can't install over the current one.

To build locally, open the project in Android Studio and press Run. `scripts/check-core.sh` runs the
non-Android tests (iCalendar, CalDAV parsing, the shared house file and dose logic) with only a JDK.

## Icon

The Android app uses the round icon (its adaptive icon, drawn in `app/src/main/res/drawable/ic_launcher_*.xml`).
`branding/` has every version as SVG and 512/1024 px PNG: **round**, **square** (rounded corners, for install icons
and anything else that wants a square) and **icon** (no background, as on browser tabs). They and the web app's
icons are drawn by `python3 scripts/app_icons.py`.

