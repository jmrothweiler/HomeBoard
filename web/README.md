# HomeBoard for the web

The same HomeBoard as the Android app — Today, Calendar, To-Do, Shopping, Meals, Chores, Board, Meds and
Settings — in a web browser, meant for computers. It reads and writes the same Nextcloud data as the app, so
phones, the wall tablet and browsers all stay in sync.

It runs as one small Node.js program on its own server (for example `homeboard.example.com`). That program:

- serves the web pages;
- signs each browser in with Nextcloud's own sign-in page and keeps the app password **on the server** — the
  browser only gets a random sign-in cookie;
- passes the browser's calendar, file and Cookbook requests on to Nextcloud;
- fetches store icons from shop websites.

## What you need

- A Linux server with **Node.js 22** or newer (`node --version`).
- A web address for it, e.g. `homeboard.example.com`, with HTTPS from a reverse proxy (Caddy, nginx,
  Apache…) and a Let's Encrypt certificate. Browsers only allow notifications and keep the sign-in cookie on
  HTTPS.
- Nothing has to change in Nextcloud. (Nextcloud doesn't need to know about the new address: the browser never
  talks to Nextcloud directly except on the sign-in page.)

## Install

```sh
# 1. A user for the service, and the code
sudo useradd --system --home /opt/homeboard --shell /usr/sbin/nologin homeboard
sudo git clone https://github.com/jmrothweiler/HomeBoard.git /opt/homeboard
sudo chown -R homeboard:homeboard /opt/homeboard

# 2. Build the web pages (needs internet access for npm once)
cd /opt/homeboard/web
sudo -u homeboard npm ci
sudo -u homeboard npm run build

# 3. Settings and the service
sudo cp deploy/homeboard-web.env /etc/homeboard-web.env      # edit if needed
sudo cp deploy/homeboard-web.service /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now homeboard-web
systemctl status homeboard-web                               # should say "active (running)"
curl http://localhost:8080/healthz                           # prints "ok"
```

The repository is private, so `git clone` will ask you to sign in to GitHub (a personal access token works as the
password).

## Reverse proxy

Point `homeboard.example.com` at port 8080 of this server. If the proxy runs on the same machine, uncomment
`HOST=127.0.0.1` in `/etc/homeboard-web.env` so the port isn't reachable from the network.

Caddy:

```
homeboard.example.com {
    reverse_proxy 127.0.0.1:8080
}
```

nginx:

```nginx
server {
    listen 443 ssl;
    server_name homeboard.example.com;
    # ssl_certificate … (from certbot)
    client_max_body_size 25m;
    location / {
        proxy_pass http://127.0.0.1:8080;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-Proto https;
    }
}
```

## Updating

```sh
cd /opt/homeboard
sudo -u homeboard git pull --tags
cd web && sudo -u homeboard npm ci && sudo -u homeboard npm run build
sudo systemctl restart homeboard-web
```

Signed-in browsers stay signed in across updates and restarts.

Settings → Nextcloud shows the version that's running, matching the Android app's numbers: "1.0.23", or
"1.0.23 + 2 changes (f46f131)" when it includes web changes made after that release.

If your `/etc/homeboard-web.env` was copied before notifications were added, add `TZ=America/Chicago` (your time
zone) to it, so reminders go out at the right local time.

## Using it

Open the address, click **Sign in with Nextcloud** and approve HomeBoard in the tab that opens. Each person signs in
with their own Nextcloud account, exactly like the app (see "Sharing with the rest of the family" in the main README).

Some settings belong to each browser, like each Android device: which lists and calendars to show, the first day of
the week, display size, light/dark, the device name, and whose medication reminders to show. Everything else (people,
stores, medications, as-needed doses, chores, trash days, tabs, boards) is shared through Nextcloud.

- **Medication reminders** appear while HomeBoard is open in a tab: tick the people under **Settings → This browser**
  and switch on **Desktop notifications**. To get them even when HomeBoard is closed, switch on **Notifications,
  even when HomeBoard is closed** instead (sent by the HomeBoard server; see below).
- **Wall display mode** (Settings → This browser) is for a computer used as a kitchen screen: full-screen medication
  alerts with a chime, back to Today after 3 minutes, and dimming at night.
- **Photo screensaver** (shown under Settings when Wall display mode is on): random photos from a Nextcloud folder
  after the screen is left alone, with the clock, next event and weather on top. A tap, a key or moving the mouse
  brings HomeBoard back. Photos come through HomeBoard's server as screen-sized previews made by Nextcloud.
- **Board**: draw with the mouse, a pen or a touch screen; Ctrl+Z undoes your last stroke. **Save to Nextcloud** puts a
  PNG in `HomeBoard/Board pictures/`; **Download** saves one to this computer.

## iPhone

HomeBoard works on an iPhone as an app from the home screen (iOS 16.4 or later):

1. Open the HomeBoard address in **Safari** and sign in.
2. Tap **Share → Add to Home Screen**, then open HomeBoard from its new icon (not from Safari).
3. **Settings → This browser**: tick whose medications this phone should be reminded about, then switch on
   **Notifications, even when HomeBoard is closed** and allow notifications. **Send a test notification** checks it.

On a phone the tabs are in a bar at the bottom: four tabs plus **More** for the rest and Settings. **Settings → This
browser → Phone bottom bar** picks which four.

Notifications (on iPhones and in Chrome, Edge or Firefox on any computer or Android phone):

- **Medications**: when a dose is due for the people ticked (and for medicines that aren't for anyone in particular),
  and again after a snooze ends. A dose already given or skipped isn't sent; one more than an hour late isn't either.
- **Trash & recycling** (can be switched off): at 7 PM the evening before and 6:30 AM on the day, unless the bins are
  already marked out.
- Tapping a notification opens HomeBoard on that tab. iPhone notifications have no Taken button — mark the dose in
  the app.

The server checks every minute using the signed-in person's Nextcloud access, so it must keep running. It needs
`TZ` set to your time zone in `/etc/homeboard-web.env` (already in the example file) and keeps two files in
`DATA_DIR`: `vapid.json` (its own push key, made on first use — keep it, or every phone has to switch notifications
on again) and `push.json` (which phones get what). Messages only go to the browser makers' push services (Apple,
Google, Mozilla, Microsoft) and are encrypted so only the phone can read them. Signing out stops that browser's
notifications.

## Signing out and security

- **Settings → Sign out** removes the browser's session and deletes its app password in Nextcloud.
- You can also see and revoke HomeBoard's app passwords in Nextcloud under **Settings → Security → Devices & sessions**
  (they're named "HomeBoard (web)").
- Sign-ins are kept in `/var/lib/homeboard-web/sessions.json` (readable only by the service). Browsers not used for
  180 days are signed out automatically.
- Store icons are only fetched from public websites; addresses inside your home network are refused.
- The weather forecast is loaded by the browser directly from Open-Meteo (`api.open-meteo.com`), which needs no account;
  only the place's coordinates are sent.

## Development

```sh
npm ci
npm test                     # core logic tests (iCalendar, CalDAV, house file, chores, trash, recipes, boards)
node test/fake-nextcloud.mjs 8090 --demo &          # a pretend Nextcloud with sample data
NEXTCLOUD_URL=http://localhost:8090 COOKIE_SECURE=false npm start   # after npm run build
```

Pushing changes under `web/` runs the web checks on GitHub; it doesn't build an APK.
