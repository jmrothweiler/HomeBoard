package org.rothweiler.homeboard.core

import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalDateTime

/*
 * Weather from Open-Meteo (open-meteo.com): free, no account or key. The household's place is kept in
 * the shared house file, so every device shows the same forecast.
 */

/** Where the forecast is for. [query] is what was typed (a ZIP or town), [name] is what's shown. */
data class WeatherPlace(val name: String, val lat: Double, val lon: Double, val query: String? = null)

/** Starting place until someone picks another in Settings: ZIP 65806, Springfield, Missouri. */
val DEFAULT_WEATHER_PLACE = WeatherPlace("Springfield, MO", 37.2153, -93.2982, "65806")

/** Icon names match the drawables wx_<name> and the web's weather icons. */
enum class Sky(val label: String, val icon: String, val wet: Boolean = false) {
    CLEAR("Clear", "clear"), MOSTLY_CLEAR("Mostly clear", "partly"), PARTLY("Partly cloudy", "partly"),
    CLOUDY("Cloudy", "cloudy"), FOG("Fog", "fog"), DRIZZLE("Drizzle", "drizzle", true), RAIN("Rain", "rain", true),
    FREEZING("Freezing rain", "rain", true), SNOW("Snow", "snow", true), SHOWERS("Showers", "rain", true),
    SNOW_SHOWERS("Snow showers", "snow", true), STORM("Thunderstorms", "storm", true);

    /** At night, clear and partly-cloudy skies show the moon. */
    fun icon(day: Boolean) = if (!day && (icon == "clear" || icon == "partly")) icon + "_night" else icon
    fun labelFor(day: Boolean) = if (this == CLEAR && day) "Sunny" else label

    companion object {
        /** WMO weather interpretation codes, as Open-Meteo reports them. */
        fun of(code: Int): Sky = when (code) {
            0 -> CLEAR; 1 -> MOSTLY_CLEAR; 2 -> PARTLY; 3 -> CLOUDY
            45, 48 -> FOG
            51, 53, 55 -> DRIZZLE; 56, 57, 66, 67 -> FREEZING
            61, 63, 65 -> RAIN
            71, 73, 75, 77 -> SNOW
            80, 81, 82 -> SHOWERS; 85, 86 -> SNOW_SHOWERS
            95, 96, 99 -> STORM
            else -> CLOUDY
        }
    }
}

data class WeatherNow(val time: LocalDateTime, val temp: Int, val feels: Int, val sky: Sky, val wind: Int, val day: Boolean)
data class WeatherHour(val time: LocalDateTime, val temp: Int, val sky: Sky, val rain: Int, val day: Boolean)
data class WeatherDay(val date: LocalDate, val sky: Sky, val high: Int, val low: Int, val rain: Int,
                      val sunrise: LocalDateTime?, val sunset: LocalDateTime?, val wind: Int)

data class Forecast(val now: WeatherNow, val hours: List<WeatherHour>, val days: List<WeatherDay>) {
    /** The next 12 hours starting with the current one. */
    fun nextHours(from: LocalDateTime, n: Int = 12): List<WeatherHour> =
        hours.filter { !it.time.isBefore(from.withMinute(0).withSecond(0).withNano(0)) }.take(n)

    fun today(d: LocalDate): WeatherDay? = days.firstOrNull { it.date == d }

    /**
     * One line about what's coming in the next three days that's worth knowing (for the small Today card):
     * rain or snow, a storm, very hot or cold days, or strong wind. Null when nothing stands out.
     */
    fun heads(from: LocalDate): String? {
        for (d in days.filter { !it.date.isBefore(from) }.take(3)) {
            val whenText = Weather.dayWord(d.date, from)
            val temps = "${d.high}° / ${d.low}°"
            when {
                d.sky == Sky.STORM && d.rain >= 30 -> return "⛈️ Storms $whenText (${d.rain}%) · $temps"
                d.sky in setOf(Sky.SNOW, Sky.SNOW_SHOWERS) && d.rain >= 40 -> return "❄️ Snow $whenText (${d.rain}%) · $temps"
                d.sky.wet && d.rain >= 50 -> return "🌧️ Rain $whenText (${d.rain}%) · $temps"
                d.high >= 95 -> return "🥵 Hot $whenText · high of ${d.high}°"
                d.low <= 15 -> return "🥶 Very cold $whenText · low of ${d.low}°"
                d.wind >= 30 -> return "💨 Windy $whenText · gusts near ${d.wind} mph"
            }
        }
        return null
    }
}

object Weather {
    const val FORECAST = "https://api.open-meteo.com/v1/forecast"
    const val GEOCODE = "https://geocoding-api.open-meteo.com/v1/search"

    fun forecastUrl(p: WeatherPlace): String =
        "$FORECAST?latitude=${"%.4f".format(java.util.Locale.ROOT, p.lat)}&longitude=${"%.4f".format(java.util.Locale.ROOT, p.lon)}" +
            "&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m,is_day" +
            "&hourly=temperature_2m,weather_code,precipitation_probability,is_day" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset,wind_speed_10m_max" +
            "&temperature_unit=fahrenheit&wind_speed_unit=mph&precipitation_unit=inch&timezone=auto&forecast_days=7"

    /** Search by town or ZIP code; US places first. */
    fun geocodeUrl(query: String): String =
        "$GEOCODE?name=${URLEncoder.encode(query.trim(), "UTF-8")}&count=8&language=en&format=json" +
            (if (query.trim().matches(Regex("\\d{5}"))) "&countryCode=US" else "")

    private fun time(s: String?): LocalDateTime? = s?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
    private fun num(v: Any?): Double? = (v as? Number)?.toDouble()
    private fun round(v: Any?): Int = num(v)?.let { Math.round(it).toInt() } ?: 0

    fun parseForecast(json: String): Forecast {
        val root = Json.parse(json).obj()
        if (root["error"] == true) throw IllegalStateException(root.str("reason") ?: "The weather service refused the request.")
        val c = root["current"].obj()
        val now = WeatherNow(
            time = time(c.str("time")) ?: LocalDateTime.now(),
            temp = round(c["temperature_2m"]), feels = round(c["apparent_temperature"]),
            sky = Sky.of(round(c["weather_code"])), wind = round(c["wind_speed_10m"]), day = round(c["is_day"]) != 0,
        )
        val h = root["hourly"].obj()
        val ht = h["time"].arr()
        val hours = ht.indices.mapNotNull { i ->
            val t = time(ht[i] as? String) ?: return@mapNotNull null
            WeatherHour(t, round(h["temperature_2m"].arr().getOrNull(i)), Sky.of(round(h["weather_code"].arr().getOrNull(i))),
                round(h["precipitation_probability"].arr().getOrNull(i)), round(h["is_day"].arr().getOrNull(i) ?: 1) != 0)
        }
        val d = root["daily"].obj()
        val dt = d["time"].arr()
        val days = dt.indices.mapNotNull { i ->
            val date = (dt[i] as? String)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return@mapNotNull null
            WeatherDay(date, Sky.of(round(d["weather_code"].arr().getOrNull(i))),
                round(d["temperature_2m_max"].arr().getOrNull(i)), round(d["temperature_2m_min"].arr().getOrNull(i)),
                round(d["precipitation_probability_max"].arr().getOrNull(i)),
                time(d["sunrise"].arr().getOrNull(i) as? String), time(d["sunset"].arr().getOrNull(i) as? String),
                round(d["wind_speed_10m_max"].arr().getOrNull(i)))
        }
        if (days.isEmpty()) throw IllegalStateException("The weather service sent an empty forecast.")
        return Forecast(now, hours, days)
    }

    private val STATES = mapOf(
        "Alabama" to "AL", "Alaska" to "AK", "Arizona" to "AZ", "Arkansas" to "AR", "California" to "CA", "Colorado" to "CO",
        "Connecticut" to "CT", "Delaware" to "DE", "District of Columbia" to "DC", "Florida" to "FL", "Georgia" to "GA",
        "Hawaii" to "HI", "Idaho" to "ID", "Illinois" to "IL", "Indiana" to "IN", "Iowa" to "IA", "Kansas" to "KS",
        "Kentucky" to "KY", "Louisiana" to "LA", "Maine" to "ME", "Maryland" to "MD", "Massachusetts" to "MA",
        "Michigan" to "MI", "Minnesota" to "MN", "Mississippi" to "MS", "Missouri" to "MO", "Montana" to "MT",
        "Nebraska" to "NE", "Nevada" to "NV", "New Hampshire" to "NH", "New Jersey" to "NJ", "New Mexico" to "NM",
        "New York" to "NY", "North Carolina" to "NC", "North Dakota" to "ND", "Ohio" to "OH", "Oklahoma" to "OK",
        "Oregon" to "OR", "Pennsylvania" to "PA", "Rhode Island" to "RI", "South Carolina" to "SC", "South Dakota" to "SD",
        "Tennessee" to "TN", "Texas" to "TX", "Utah" to "UT", "Vermont" to "VT", "Virginia" to "VA", "Washington" to "WA",
        "West Virginia" to "WV", "Wisconsin" to "WI", "Wyoming" to "WY",
    )

    /** Places matching a search, named like "Springfield, MO" (US) or "Toronto, Ontario, Canada". */
    fun parseGeocode(json: String, query: String): List<WeatherPlace> =
        Json.parse(json).obj()["results"].arr().map { it.obj() }.mapNotNull { o ->
            val lat = num(o["latitude"]) ?: return@mapNotNull null
            val lon = num(o["longitude"]) ?: return@mapNotNull null
            val name = o.str("name") ?: return@mapNotNull null
            val admin = o.str("admin1")
            val label = if (o.str("country_code") == "US") listOfNotNull(name, admin?.let { STATES[it] ?: it }).joinToString(", ")
                else listOfNotNull(name, admin, o.str("country")).distinct().joinToString(", ")
            WeatherPlace(label, lat, lon, query.trim())
        }.distinctBy { it.name }

    fun dayWord(d: LocalDate, from: LocalDate): String = when (d) {
        from -> "today"
        from.plusDays(1) -> "tomorrow"
        else -> d.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.US)
    }
}
