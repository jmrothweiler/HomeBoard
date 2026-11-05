package org.rothweiler.homeboard.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.rothweiler.homeboard.R
import org.rothweiler.homeboard.core.Forecast
import org.rothweiler.homeboard.core.WeatherDay
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val RAIN_BLUE = Color(0xFF3B82F6)

/** The drawable for a weather icon name (see scripts/weather_icons.py). */
fun weatherIconRes(name: String): Int = when (name) {
    "clear" -> R.drawable.wx_clear
    "clear_night" -> R.drawable.wx_clear_night
    "partly" -> R.drawable.wx_partly
    "partly_night" -> R.drawable.wx_partly_night
    "fog" -> R.drawable.wx_fog
    "drizzle" -> R.drawable.wx_drizzle
    "rain" -> R.drawable.wx_rain
    "snow" -> R.drawable.wx_snow
    "storm" -> R.drawable.wx_storm
    else -> R.drawable.wx_cloudy
}

@Composable
fun WeatherIcon(name: String, size: Dp) = Image(painterResource(weatherIconRes(name)), contentDescription = null, modifier = Modifier.size(size))

private val HOUR_FMT = DateTimeFormatter.ofPattern("h a")
private fun dayLabel(d: WeatherDay, today: LocalDate) = if (d.date == today) "Today" else d.date.format(DateTimeFormatter.ofPattern("EEE"))
private fun placeToday(f: Forecast) = f.now.time.toLocalDate()

@Composable
private fun WeatherProblem(vm: HomeViewModel) {
    val text = vm.weatherProblem
    if (text == null) Empty("Getting the forecast…")
    else Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = HB.faint, modifier = Modifier.weight(1f))
        TextButton(onClick = { vm.loadWeather(force = true) }) { Text("Try again", color = HB.weather) }
    }
}

/** Current conditions: icon, big temperature, sky; details on the right (or below, on narrow screens). */
@Composable
private fun NowBlock(f: Forecast, iconSize: Dp, tempSize: Int, details: List<String>, stacked: Boolean) {
    val head: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            WeatherIcon(f.now.sky.icon(f.now.day), iconSize)
            Column {
                Text("${f.now.temp}°", color = HB.text, fontSize = tempSize.sp, fontWeight = FontWeight.Bold, lineHeight = tempSize.sp)
                Text(f.now.sky.labelFor(f.now.day), color = HB.muted, fontSize = 17.sp)
            }
        }
    }
    val meta: @Composable (Alignment.Horizontal) -> Unit = { align ->
        Column(horizontalAlignment = align, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            details.forEach { Text(it, color = HB.muted, fontSize = 15.sp) }
        }
    }
    if (stacked) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { head(); meta(Alignment.Start) }
    else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        head(); Spacer(Modifier.weight(1f)); meta(Alignment.End)
    }
}

/** The weather card on the Today screen: "full" (with a 5-day strip) or "compact" (one heads-up line). */
@Composable
fun TodayWeatherCard(vm: HomeViewModel, open: () -> Unit) {
    LaunchedEffect(Unit) { vm.loadWeather() }
    val f = vm.forecast
    val action: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = { TextButton(onClick = open) { Text("7-day", color = HB.weather) } }
    Section("Weather · ${vm.weatherPlace().name}", tint = HB.weather, action = action) {
        if (f == null) { WeatherProblem(vm); return@Section }
        val today = placeToday(f)
        val d0 = f.today(today) ?: f.days.first()
        if (vm.weatherCard == "compact") {
            NowBlock(f, 60.dp, 40, listOf("H ${d0.high}° · L ${d0.low}°", "💧 ${d0.rain}%"), stacked = false)
            f.heads(today)?.let { tip ->
                Divider()
                Text(tip, color = HB.muted, fontSize = 15.sp, modifier = Modifier.padding(top = 8.dp))
            }
        } else {
            NowBlock(f, 76.dp, 50, listOf("High ${d0.high}° · Low ${d0.low}°", "💧 ${d0.rain}% rain · 💨 ${f.now.wind} mph", "Feels like ${f.now.feels}°"), stacked = false)
            Divider()
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                f.days.filter { !it.date.isBefore(today) }.take(5).forEach { d ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(dayLabel(d, today), color = HB.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        WeatherIcon(d.sky.icon, 30.dp)
                        Text("${d.high}°", color = HB.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text("${d.low}°", color = HB.faint, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun WeatherScreen(vm: HomeViewModel, wide: Boolean) {
    LaunchedEffect(Unit) { vm.loadWeather() }
    val f = vm.forecast
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Weather · ${vm.weatherPlace().name}", style = androidx.compose.material3.MaterialTheme.typography.headlineMedium, color = HB.text)
                vm.forecastAt?.let { Text("Updated ${fmtTime(it.toLocalTime())}", color = HB.muted, fontSize = 14.sp) }
            }
            PlainButton("Refresh") { vm.loadWeather(force = true) }
        }
        if (f == null) { Section("Forecast", tint = HB.weather) { WeatherProblem(vm) }; return@Column }
        vm.weatherProblem?.let { ProblemBanner("$it Showing the last forecast.") { vm.loadWeather(force = true) } }
        val today = placeToday(f)
        val days = f.days.filter { !it.date.isBefore(today) }.take(7)
        val d0 = days.first()
        val sun = listOfNotNull(d0.sunrise?.let { "🌅 " + fmtTime(it.toLocalTime()) }, d0.sunset?.let { "🌇 " + fmtTime(it.toLocalTime()) }).joinToString(" · ")

        Section("Right now", tint = HB.weather) {
            NowBlock(f, if (wide) 110.dp else 84.dp, if (wide) 64 else 52,
                listOf("High ${d0.high}° · Low ${d0.low}°", "Feels like ${f.now.feels}°", "💧 Rain ${d0.rain}% · 💨 Wind ${f.now.wind} mph", sun),
                stacked = !wide)
        }

        Section("Next 12 hours", tint = HB.weather) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                f.nextHours(f.now.time).forEachIndexed { i, h ->
                    Column(
                        Modifier.widthIn(min = 64.dp).clip(RoundedCornerShape(12.dp))
                            .background(if (i == 0) HB.weather.copy(alpha = 0.12f) else Color.Transparent).padding(vertical = 8.dp, horizontal = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(if (i == 0) "Now" else h.time.format(HOUR_FMT), color = HB.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        WeatherIcon(h.sky.icon(h.day), 34.dp)
                        Text("${if (i == 0) f.now.temp else h.temp}°", color = HB.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        Text(if (h.rain >= 20) "💧${h.rain}%" else "", color = RAIN_BLUE, fontSize = 12.sp)
                    }
                }
            }
        }

        val lo = days.minOf { it.low }
        val hi = days.maxOf { it.high }
        val span = maxOf(1, hi - lo).toFloat()
        Section("${days.size} days", tint = HB.weather) {
            days.forEachIndexed { i, d ->
                if (i > 0) Divider()
                val bold = if (d.date == today) FontWeight.ExtraBold else FontWeight.Normal
                Row(Modifier.fillMaxWidth().height(58.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (wide) 14.dp else 8.dp)) {
                    Text(dayLabel(d, today), color = HB.text, fontSize = 18.sp, fontWeight = bold, modifier = Modifier.width(if (wide) 70.dp else 54.dp))
                    WeatherIcon(d.sky.icon, 40.dp)
                    Text(if (d.rain >= 20) "💧${d.rain}%" else "", color = RAIN_BLUE, fontSize = 14.sp, maxLines = 1, modifier = Modifier.width(54.dp))
                    Text("${d.low}°", color = HB.muted, fontSize = 16.sp, textAlign = TextAlign.End, modifier = Modifier.width(38.dp))
                    TempBar((d.low - lo) / span, (d.high - d.low) / span, Modifier.weight(1f))
                    Text("${d.high}°", color = HB.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(38.dp))
                    if (wide) Text(d.sky.labelFor(true), color = HB.muted, fontSize = 15.sp, modifier = Modifier.width(130.dp))
                }
            }
        }
        Text("Forecast from Open-Meteo. Change the place in Settings → Weather.", color = HB.faint, fontSize = 13.sp)
    }
}

/** A low-to-high bar for one day, placed on the week's overall range. */
@Composable
private fun TempBar(start: Float, length: Float, modifier: Modifier) {
    val track = HB.panel2
    Box(modifier.height(10.dp)) {
        Canvas(Modifier.fillMaxWidth().height(10.dp)) {
            val r = CornerRadius(size.height / 2, size.height / 2)
            drawRoundRect(track, cornerRadius = r)
            val x = size.width * start.coerceIn(0f, 1f)
            val w = maxOf(size.width * length, size.height)
            drawRoundRect(
                Brush.horizontalGradient(listOf(Color(0xFF60A5FA), Color(0xFFFBBF24), Color(0xFFFB923C)), startX = x, endX = x + w),
                topLeft = Offset(x, 0f), size = Size(minOf(w, size.width - x), size.height), cornerRadius = r,
            )
        }
    }
}
