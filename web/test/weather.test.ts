import { describe, expect, it } from 'vitest'
import { readFileSync } from 'node:fs'
import {
  DEFAULT_WEATHER_PLACE, SKY, forecastUrl, geocodeUrl, heads, nextHours, parseForecast, parseGeocode, skyIcon, skyLabel, skyOf,
} from '../src/core/weather'
import { emptyHouse, houseFromJson, houseToJson } from '../src/core/house'

const fixture = (n: string) => readFileSync(new URL(`./fixtures/${n}`, import.meta.url), 'utf8')

describe('weather', () => {
  it('reads an Open-Meteo forecast (same checks as the Android app)', () => {
    const f = parseForecast(fixture('forecast.json'))
    expect([f.now.temp, f.now.feels, f.now.day]).toEqual([54, 52, true])
    expect(f.now.sky).toBe(SKY.partly)
    expect(f.days.length).toBe(7)
    expect(f.days[1].sky).toBe(SKY.rain)
    expect([f.days[1].high, f.days[1].low]).toEqual([52, 44])
    expect(f.days[0].sunset).toBe('2026-11-05T16:48')
    const next = nextHours(f, '2026-11-05T10:30')
    expect(next.length).toBe(12)
    expect(next[0].time).toBe('2026-11-05T10:00')
    expect(next[11].time).toBe('2026-11-05T21:00')
    expect(heads(f, '2026-11-05')).toBe('🌧️ Rain tomorrow (80%) · 52° / 44°')
    expect(heads(f, '2026-11-07')).toBe(null)
    expect(heads(f, '2026-11-08')).toBe('⛈️ Storms Tuesday (60%) · 64° / 50°')
    expect(skyIcon(skyOf(0), false)).toBe('clear_night')
    expect(skyLabel(skyOf(0), true)).toBe('Sunny')
    expect(skyOf(86)).toBe(SKY.snowShowers)
    expect(() => parseForecast('{"error": true, "reason": "Latitude out of range"}')).toThrow('Latitude out of range')
  })

  it('finds places and builds addresses', () => {
    const p = parseGeocode(fixture('geocode.json'), ' 65806 ')
    expect(p.map(x => x.name)).toEqual(["Springfield, MO", "Springfield, IL", 'Toronto, Ontario, Canada'])
    expect(p[0].query).toBe('65806')
    expect(geocodeUrl('65806').endsWith('&countryCode=US')).toBe(true)
    expect(geocodeUrl('Paris')).not.toContain('countryCode')
    expect(forecastUrl(DEFAULT_WEATHER_PLACE)).toContain('latitude=37.2153&longitude=-93.2982')
  })

  it('keeps the place in the house file', () => {
    const h = { ...emptyHouse(), weather: { name: "Springfield, MO", lat: 37.22, lon: -93.3, query: '65806' } }
    expect(houseFromJson(houseToJson(h)).weather).toEqual(h.weather)
    expect(houseFromJson('{}').weather).toBe(null)
    expect(houseFromJson('{"weather": {"lat": 200, "lon": 1}}').weather).toBe(null)
  })
})
