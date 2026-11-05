/*
 * Weather from Open-Meteo (open-meteo.com): free, no account or key. Port of the Android app's Weather.kt.
 * The household's place is kept in the shared house file, so every device shows the same forecast.
 */
import { addDays, dayName, type LocalDate } from './dates'

/** Where the forecast is for. `query` is what was typed (a ZIP or town), `name` is what's shown. */
export interface WeatherPlace { name: string; lat: number; lon: number; query: string | null }

/** Starting place until someone picks another in Settings: ZIP 65806, Springfield, Missouri. */
export const DEFAULT_WEATHER_PLACE: WeatherPlace = { name: "Springfield, MO", lat: 37.2153, lon: -93.2982, query: '65806' }

export interface Sky { label: string; icon: string; wet: boolean }
const sky = (label: string, icon: string, wet = false): Sky => ({ label, icon, wet })
export const SKY = {
  clear: sky('Clear', 'clear'), mostlyClear: sky('Mostly clear', 'partly'), partly: sky('Partly cloudy', 'partly'),
  cloudy: sky('Cloudy', 'cloudy'), fog: sky('Fog', 'fog'), drizzle: sky('Drizzle', 'drizzle', true), rain: sky('Rain', 'rain', true),
  freezing: sky('Freezing rain', 'rain', true), snow: sky('Snow', 'snow', true), showers: sky('Showers', 'rain', true),
  snowShowers: sky('Snow showers', 'snow', true), storm: sky('Thunderstorms', 'storm', true),
}

/** WMO weather interpretation codes, as Open-Meteo reports them. */
export function skyOf(code: number): Sky {
  switch (code) {
    case 0: return SKY.clear
    case 1: return SKY.mostlyClear
    case 2: return SKY.partly
    case 3: return SKY.cloudy
    case 45: case 48: return SKY.fog
    case 51: case 53: case 55: return SKY.drizzle
    case 56: case 57: case 66: case 67: return SKY.freezing
    case 61: case 63: case 65: return SKY.rain
    case 71: case 73: case 75: case 77: return SKY.snow
    case 80: case 81: case 82: return SKY.showers
    case 85: case 86: return SKY.snowShowers
    case 95: case 96: case 99: return SKY.storm
    default: return SKY.cloudy
  }
}

/** At night, clear and partly-cloudy skies show the moon. */
export const skyIcon = (s: Sky, day: boolean) => (!day && (s.icon === 'clear' || s.icon === 'partly') ? s.icon + '_night' : s.icon)
export const skyLabel = (s: Sky, day: boolean) => (s === SKY.clear && day ? 'Sunny' : s.label)

/** Times are the place's local wall-clock time, "YYYY-MM-DDTHH:mm". */
export interface WeatherNow { time: string; temp: number; feels: number; sky: Sky; wind: number; day: boolean }
export interface WeatherHour { time: string; temp: number; sky: Sky; rain: number; day: boolean }
export interface WeatherDay { date: LocalDate; sky: Sky; high: number; low: number; rain: number; sunrise: string | null; sunset: string | null; wind: number }
export interface Forecast { now: WeatherNow; hours: WeatherHour[]; days: WeatherDay[] }

const FORECAST = 'https://api.open-meteo.com/v1/forecast'
const GEOCODE = 'https://geocoding-api.open-meteo.com/v1/search'

export function forecastUrl(p: WeatherPlace): string {
  return `${FORECAST}?latitude=${p.lat.toFixed(4)}&longitude=${p.lon.toFixed(4)}` +
    '&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m,is_day' +
    '&hourly=temperature_2m,weather_code,precipitation_probability,is_day' +
    '&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset,wind_speed_10m_max' +
    '&temperature_unit=fahrenheit&wind_speed_unit=mph&precipitation_unit=inch&timezone=auto&forecast_days=7'
}

/** Search by town or ZIP code; a 5-digit ZIP searches US places only. */
export function geocodeUrl(query: string): string {
  const q = query.trim()
  return `${GEOCODE}?name=${encodeURIComponent(q)}&count=8&language=en&format=json${/^\d{5}$/.test(q) ? '&countryCode=US' : ''}`
}

type O = Record<string, unknown>
const obj = (v: unknown): O => (v && typeof v === 'object' && !Array.isArray(v) ? v as O : {})
const arr = (v: unknown): unknown[] => (Array.isArray(v) ? v : [])
const rnd = (v: unknown) => (typeof v === 'number' && Number.isFinite(v) ? Math.round(v) : 0)
const str = (v: unknown) => (typeof v === 'string' ? v : null)

export function parseForecast(json: string): Forecast {
  const root = obj(JSON.parse(json))
  if (root.error === true) throw new Error(str(root.reason) ?? 'The weather service refused the request.')
  const c = obj(root.current)
  const now: WeatherNow = { time: str(c.time) ?? '', temp: rnd(c.temperature_2m), feels: rnd(c.apparent_temperature),
    sky: skyOf(rnd(c.weather_code)), wind: rnd(c.wind_speed_10m), day: rnd(c.is_day) !== 0 }
  const h = obj(root.hourly)
  const hours: WeatherHour[] = arr(h.time).flatMap((t, i) => (typeof t === 'string' ? [{
    time: t, temp: rnd(arr(h.temperature_2m)[i]), sky: skyOf(rnd(arr(h.weather_code)[i])),
    rain: rnd(arr(h.precipitation_probability)[i]), day: arr(h.is_day)[i] === undefined ? true : rnd(arr(h.is_day)[i]) !== 0,
  }] : []))
  const d = obj(root.daily)
  const days: WeatherDay[] = arr(d.time).flatMap((t, i) => (typeof t === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(t) ? [{
    date: t, sky: skyOf(rnd(arr(d.weather_code)[i])), high: rnd(arr(d.temperature_2m_max)[i]), low: rnd(arr(d.temperature_2m_min)[i]),
    rain: rnd(arr(d.precipitation_probability_max)[i]), sunrise: str(arr(d.sunrise)[i]), sunset: str(arr(d.sunset)[i]),
    wind: rnd(arr(d.wind_speed_10m_max)[i]),
  }] : []))
  if (!days.length) throw new Error('The weather service sent an empty forecast.')
  return { now, hours, days }
}

/** The next n hours, starting with the current one ("YYYY-MM-DDTHH:mm" in the place's time). */
export function nextHours(f: Forecast, from: string, n = 12): WeatherHour[] {
  const hour = from.slice(0, 13)
  return f.hours.filter(h => h.time.slice(0, 13) >= hour).slice(0, n)
}

export function dayWord(d: LocalDate, from: LocalDate): string {
  if (d === from) return 'today'
  if (d === addDays(from, 1)) return 'tomorrow'
  return dayName(d)
}

/** One line about the next three days worth knowing (for the small Today card), or null. */
export function heads(f: Forecast, from: LocalDate): string | null {
  for (const d of f.days.filter(x => x.date >= from).slice(0, 3)) {
    const w = dayWord(d.date, from)
    const temps = `${d.high}° / ${d.low}°`
    if (d.sky === SKY.storm && d.rain >= 30) return `⛈️ Storms ${w} (${d.rain}%) · ${temps}`
    if ((d.sky === SKY.snow || d.sky === SKY.snowShowers) && d.rain >= 40) return `❄️ Snow ${w} (${d.rain}%) · ${temps}`
    if (d.sky.wet && d.rain >= 50) return `🌧️ Rain ${w} (${d.rain}%) · ${temps}`
    if (d.high >= 95) return `🥵 Hot ${w} · high of ${d.high}°`
    if (d.low <= 15) return `🥶 Very cold ${w} · low of ${d.low}°`
    if (d.wind >= 30) return `💨 Windy ${w} · gusts near ${d.wind} mph`
  }
  return null
}

const STATES: Record<string, string> = {
  Alabama: 'AL', Alaska: 'AK', Arizona: 'AZ', Arkansas: 'AR', California: 'CA', Colorado: 'CO', Connecticut: 'CT', Delaware: 'DE',
  'District of Columbia': 'DC', Florida: 'FL', Georgia: 'GA', Hawaii: 'HI', Idaho: 'ID', Illinois: 'IL', Indiana: 'IN', Iowa: 'IA',
  Kansas: 'KS', Kentucky: 'KY', Louisiana: 'LA', Maine: 'ME', Maryland: 'MD', Massachusetts: 'MA', Michigan: 'MI', Minnesota: 'MN',
  Mississippi: 'MS', Missouri: 'MO', Montana: 'MT', Nebraska: 'NE', Nevada: 'NV', 'New Hampshire': 'NH', 'New Jersey': 'NJ',
  'New Mexico': 'NM', 'New York': 'NY', 'North Carolina': 'NC', 'North Dakota': 'ND', Ohio: 'OH', Oklahoma: 'OK', Oregon: 'OR',
  Pennsylvania: 'PA', 'Rhode Island': 'RI', 'South Carolina': 'SC', 'South Dakota': 'SD', Tennessee: 'TN', Texas: 'TX', Utah: 'UT',
  Vermont: 'VT', Virginia: 'VA', Washington: 'WA', 'West Virginia': 'WV', Wisconsin: 'WI', Wyoming: 'WY',
}

/** Places matching a search, named like "Springfield, MO" (US) or "Toronto, Ontario, Canada". */
export function parseGeocode(json: string, query: string): WeatherPlace[] {
  const out: WeatherPlace[] = []
  for (const r of arr(obj(JSON.parse(json)).results).map(obj)) {
    const lat = r.latitude, lon = r.longitude, name = str(r.name)
    if (typeof lat !== 'number' || typeof lon !== 'number' || !name) continue
    const admin = str(r.admin1)
    const label = r.country_code === 'US' ? [name, admin && (STATES[admin] ?? admin)].filter(Boolean).join(', ')
      : Array.from(new Set([name, admin, str(r.country)].filter(Boolean))).join(', ')
    if (!out.some(p => p.name === label)) out.push({ name: label, lat, lon, query: query.trim() })
  }
  return out
}
