import { useEffect } from 'preact/hooks'
import { loadWeather, useApp, weatherPlace } from '../app'
import { clock, dayShort, ymd } from '../core/dates'
import { heads, nextHours, skyIcon, skyLabel, type Forecast, type WeatherDay } from '../core/weather'
import { WEATHER_ICONS } from '../weatherIcons'
import { Btn, C, Empty, Link, Section } from './common'

export function WeatherIcon({ name, size }: { name: string; size: number }) {
  return <span class="wx" style={{ width: size + 'rem', height: size + 'rem' }} aria-hidden="true" dangerouslySetInnerHTML={{ __html: WEATHER_ICONS[name] ?? '' }} />
}

/** "2026-11-05T19:00" → "7 PM" */
const hourLabel = (t: string) => {
  const h = Number(t.slice(11, 13))
  return `${h % 12 === 0 ? 12 : h % 12} ${h < 12 ? 'AM' : 'PM'}`
}
/** "2026-11-05T06:31" → "6:31 AM" (the place's own clock) */
const timeOf = (t: string | null) => {
  if (!t) return '—'
  const [h, m] = t.slice(11, 16).split(':').map(Number)
  return clock(new Date(2000, 0, 1, h, m))
}
const placeToday = (f: Forecast) => f.now.time.slice(0, 10) || ymd(new Date())
const dayLabel = (d: WeatherDay, today: string) => (d.date === today ? 'Today' : dayShort(d.date))

function Problem({ text }: { text: string }) {
  return <div class="empty">{text} <Link color={C.weather} onClick={() => loadWeather(true)}>Try again</Link></div>
}

/** The Today screen's weather card: "full" (with a 5-day strip) or "compact" (one heads-up line). */
export function TodayWeatherCard({ go }: { go: () => void }) {
  const s = useApp()
  const f = s.forecast
  const compact = s.prefs.weatherCard === 'compact'
  const title = `Weather · ${weatherPlace().name}`
  const action = <Link color={C.weather} onClick={go}>7-day</Link>
  if (!f) return <Section title={title} color={C.weather} action={action}>{s.weatherProblem ? <Problem text={s.weatherProblem} /> : <Empty>Getting the forecast…</Empty>}</Section>
  const today = placeToday(f)
  const d0 = f.days.find(d => d.date === today) ?? f.days[0]
  const sky = skyLabel(f.now.sky, f.now.day)
  if (compact) {
    const tip = heads(f, today)
    return (
      <Section title={title} color={C.weather} action={action}>
        <div class="wnow">
          <WeatherIcon name={skyIcon(f.now.sky, f.now.day)} size={4} />
          <div><div class="wtemp" style={{ fontSize: '2.5rem' }}>{f.now.temp}°</div><div class="wcond">{sky}</div></div>
          <div class="wmeta"><div>H <b>{d0.high}°</b> · L <b>{d0.low}°</b></div><div>💧 {d0.rain}%</div></div>
        </div>
        {tip && <div class="wtip">{tip}</div>}
      </Section>
    )
  }
  return (
    <Section title={title} color={C.weather} action={action}>
      <div class="wnow">
        <WeatherIcon name={skyIcon(f.now.sky, f.now.day)} size={5.2} />
        <div><div class="wtemp">{f.now.temp}°</div><div class="wcond">{sky}</div></div>
        <div class="wmeta">
          <div>High <b>{d0.high}°</b> · Low <b>{d0.low}°</b></div>
          <div>💧 {d0.rain}% rain · 💨 {f.now.wind} mph</div>
          <div>Feels like {f.now.feels}°</div>
        </div>
      </div>
      <div class="wstrip">
        {f.days.filter(d => d.date >= today).slice(0, 5).map(d => (
          <div key={d.date} class="wh"><span>{dayLabel(d, today)}</span><WeatherIcon name={d.sky.icon} size={1.9} /><b>{d.high}°</b><i>{d.low}°</i></div>
        ))}
      </div>
    </Section>
  )
}

export function WeatherScreen() {
  const s = useApp()
  useEffect(() => { loadWeather() }, [])
  const f = s.forecast
  const place = weatherPlace()
  const head = (
    <div class="page-head">
      <h1>Weather · {place.name}</h1>
      {s.forecastAt && <span style={{ color: 'var(--muted)' }}>Updated {clock(s.forecastAt)}</span>}
      <Btn sm onClick={() => loadWeather(true)}>Refresh</Btn>
    </div>
  )
  if (!f) return <>{head}<Section title="Forecast" color={C.weather}>{s.weatherProblem ? <Problem text={s.weatherProblem} /> : <Empty>Getting the forecast…</Empty>}</Section></>
  const today = placeToday(f)
  const days = f.days.filter(d => d.date >= today).slice(0, 7)
  const d0 = days[0]
  const lo = Math.min(...days.map(d => d.low)), hi = Math.max(...days.map(d => d.high))
  const span = Math.max(1, hi - lo)
  return (
    <>
      {head}
      {s.weatherProblem && <div class="problem"><span>{s.weatherProblem} Showing the last forecast.</span></div>}
      <div class="form" style={{ gap: '1rem' }}>
        <Section title="Right now" color={C.weather}>
          <div class="wnow">
            <WeatherIcon name={skyIcon(f.now.sky, f.now.day)} size={7.5} />
            <div><div class="wtemp" style={{ fontSize: '4.5rem' }}>{f.now.temp}°</div><div class="wcond" style={{ fontSize: '1.3rem' }}>{skyLabel(f.now.sky, f.now.day)}</div></div>
            <div class="wmeta" style={{ fontSize: '1rem' }}>
              <div>High <b>{d0.high}°</b> · Low <b>{d0.low}°</b></div>
              <div>Feels like <b>{f.now.feels}°</b></div>
              <div>💧 Rain <b>{d0.rain}%</b> · 💨 Wind <b>{f.now.wind} mph</b></div>
              <div>🌅 {timeOf(d0.sunrise)} · 🌇 {timeOf(d0.sunset)}</div>
            </div>
          </div>
        </Section>
        <Section title="Next 12 hours" color={C.weather}>
          <div class="hours">
            {nextHours(f, f.now.time || `${today}T00:00`).map((h, i) => (
              <div key={h.time} class="hr"><span>{i === 0 ? 'Now' : hourLabel(h.time)}</span><WeatherIcon name={skyIcon(h.sky, h.day)} size={2.1} />
                <b>{i === 0 ? f.now.temp : h.temp}°</b><i>{h.rain >= 20 ? `💧${h.rain}%` : ''}</i></div>
            ))}
          </div>
        </Section>
        <Section title={`${days.length} days`} color={C.weather}>
          {days.map(d => (
            <div key={d.date} class={d.date === today ? 'row wrow today' : 'row wrow'}>
              <span class="wd">{dayLabel(d, today)}</span>
              <WeatherIcon name={d.sky.icon} size={2.5} />
              <span class="wp">{d.rain >= 20 ? `💧 ${d.rain}%` : ''}</span>
              <span class="wl">{d.low}°</span>
              <span class="wbar"><i style={{ left: `${(d.low - lo) / span * 100}%`, width: `${Math.max(4, (d.high - d.low) / span * 100)}%` }} /></span>
              <span class="whi">{d.high}°</span>
              <span class="wc">{skyLabel(d.sky, true)}</span>
            </div>
          ))}
        </Section>
        <div style={{ color: 'var(--faint)', fontSize: '.82rem' }}>
          Forecast from <a href="https://open-meteo.com/" target="_blank" rel="noopener noreferrer">Open-Meteo</a>. Change the place in Settings → Weather.
        </div>
      </div>
    </>
  )
}
