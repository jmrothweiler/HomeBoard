package org.rothweiler.homeboard.ui

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.rothweiler.homeboard.core.CalEvent
import org.rothweiler.homeboard.core.FolderListing
import org.rothweiler.homeboard.core.PhotoDeck
import org.rothweiler.homeboard.core.Photos
import org.rothweiler.homeboard.data.Repo
import java.time.LocalDateTime

/* ------------------------------------------------------------------ the screensaver */

/** Whether the wall display should show photos now (it has been left alone long enough and nothing needs attention). */
fun photoSaverDue(idleMs: Long): Boolean {
    val p = Repo.prefs
    return p.wallMode && p.photoSaver && p.photoFolder != null && idleMs >= p.photoStartMin * 60_000L
}

private val shade = Shadow(Color(0x99000000), blurRadius = 12f)

/** Full-screen random photos from the chosen folder, cross-fading, with the clock and what's next on top. A tap ends it. */
@Composable
fun PhotoScreensaver(vm: HomeViewModel, onWake: () -> Unit) {
    val prefs = Repo.prefs
    val deck = remember { PhotoDeck() }
    var current by remember { mutableStateOf<ImageBitmap?>(null) }
    var hint by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { vm.loadPhotos(); delay(8_000); hint = false }
    LaunchedEffect(vm.photos) { deck.setPhotos(vm.photos) }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(Color.Black)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onWake)
    ) {
        val w = constraints.maxWidth.coerceIn(320, 2560)
        val h = constraints.maxHeight.coerceIn(320, 2560)
        LaunchedEffect(w, h) {
            var shownAt = 0L
            var misses = 0
            while (true) {
                val p = deck.next()
                if (p == null) { delay(3_000); continue }
                val bmp = Repo.photo(p, w, h)
                if (bmp == null) {
                    misses++
                    delay(if (misses >= deck.size) 30_000 else 300)   // every photo failed: wait before trying again
                    continue
                }
                misses = 0
                val wait = prefs.photoEverySec * 1000L - (System.currentTimeMillis() - shownAt)
                if (wait > 0) delay(wait)
                current = bmp.asImageBitmap()
                shownAt = System.currentTimeMillis()
                vm.loadPhotos()   // picks up new photos about once an hour
            }
        }

        Crossfade(current, animationSpec = tween(1500), label = "photo") { img ->
            if (img != null) Box(Modifier.fillMaxSize()) {
                if (prefs.photoFit == "whole") {
                    // The whole photo, on a blurred, darkened copy of itself instead of black bars.
                    Image(img, null, Modifier.fillMaxSize().then(if (Build.VERSION.SDK_INT >= 31) Modifier.blur(40.dp) else Modifier),
                        contentScale = ContentScale.Crop)
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (Build.VERSION.SDK_INT >= 31) 0.35f else 0.7f)))
                    Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                } else {
                    Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
            }
        }

        if (current == null) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            if (vm.photosProblem != null && vm.photos.isEmpty()) Text(vm.photosProblem!!, color = Color.White.copy(alpha = 0.8f), fontSize = 18.sp)
            else CircularProgressIndicator(color = Color.White.copy(alpha = 0.6f))
        }

        AnimatedVisibility(hint, exit = fadeOut(tween(800)), modifier = Modifier.align(Alignment.TopStart).padding(24.dp)) {
            Text("Tap to return", color = Color.White.copy(alpha = 0.85f), fontSize = 15.sp,
                modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(Color.Black.copy(alpha = 0.3f)).padding(horizontal = 14.dp, vertical = 6.dp))
        }
        if (prefs.photoOverlay) SaverOverlay(vm)
    }
}

@Composable
private fun SaverOverlay(vm: HomeViewModel) {
    val now = vm.now
    Box(Modifier.fillMaxSize()) {
        vm.forecast?.let { f ->
            Row(Modifier.align(Alignment.TopEnd).padding(24.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WeatherIcon(f.now.sky.icon(f.now.day), 36.dp)
                Text("${f.now.temp}°", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.SemiBold, style = TextStyle(shadow = shade))
            }
        }
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f))))
                .padding(start = 36.dp, end = 36.dp, top = 90.dp, bottom = 28.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(Modifier.weight(1f)) {
                Text(fmtTime(now.toLocalTime()).replace(Regex("\\s?[AaPp][Mm]$"), ""), color = Color.White, fontSize = 92.sp,
                    fontWeight = FontWeight.Light, lineHeight = 92.sp, style = TextStyle(shadow = shade))
                Text(fmtDate(now.toLocalDate()), color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, style = TextStyle(shadow = shade))
            }
            val next = nextEvents(vm, now)
            if (next.isNotEmpty()) Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(start = 24.dp)) {
                Text("NEXT", color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.5.sp,
                    style = TextStyle(shadow = shade))
                next.forEachIndexed { i, (whenText, e) ->
                    Text("$whenText · ${e.title}", color = Color.White.copy(alpha = if (i == 0) 1f else 0.85f),
                        fontSize = if (i == 0) 21.sp else 19.sp, fontWeight = if (i == 0) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1, style = TextStyle(shadow = shade))
                }
            }
        }
    }
}

/** The next two events today or tomorrow (dinner plans left out), labelled "4:30 PM", "Tomorrow 10:15 AM", "Today". */
private fun nextEvents(vm: HomeViewModel, now: LocalDateTime): List<Pair<String, CalEvent>> {
    val today = now.toLocalDate()
    val meals = Repo.prefs.mealsCalendar
    return vm.todayEvents.asSequence()
        .filter { it.calendarHref != meals && it.end > now && it.start.toLocalDate() <= today.plusDays(1) }
        .sortedWith(compareBy({ maxOf(it.start, today.atStartOfDay()) }, { !it.allDay }))
        .take(2)
        .map { e ->
            val day = if (e.start.toLocalDate() <= today) "Today" else "Tomorrow"
            val text = when {
                e.allDay -> day
                e.start.toLocalDate() < today || (e.start <= now) -> "Now"
                day == "Today" -> fmtTime(e.start.toLocalTime())
                else -> "Tomorrow ${fmtTime(e.start.toLocalTime())}"
            }
            text to e
        }.toList()
}

/* ------------------------------------------------------------------ settings */

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhotoSaverSettings(vm: HomeViewModel) {
    val prefs = Repo.prefs
    @Suppress("UNUSED_VARIABLE") val v = vm.settingsVersion
    var picking by remember { mutableStateOf(false) }
    fun changed() { vm.settingsChanged() }
    LaunchedEffect(prefs.photoSaver, prefs.photoFolder, prefs.photoSubfolders) { if (prefs.photoSaver) vm.loadPhotos() }

    Section("Photo screensaver", tint = HB.settings) {
        SaverSwitch("Show photos when idle", "Random photos from a Nextcloud folder after the screen is left alone.", prefs.photoSaver) {
            prefs.photoSaver = it; changed()
            if (it && prefs.photoFolder == null) picking = true
        }
        if (prefs.photoSaver) {
            Divider()
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Folder", fontSize = 18.sp)
                    val f = prefs.photoFolder
                    val detail = when {
                        f == null -> "None chosen yet"
                        vm.photosLoading && vm.photos.isEmpty() -> "${f.ifEmpty { "All files" }} · looking for photos…"
                        vm.photosProblem != null -> vm.photosProblem!!
                        else -> "${f.ifEmpty { "All files" }} · ${Photos.countText(vm.photos.size, 0)}" +
                            if (prefs.photoSubfolders) ", including subfolders" else ""
                    }
                    Text(detail, color = if (vm.photosProblem != null && f != null) HB.warn else HB.muted, fontSize = 14.sp)
                }
                TextButton(onClick = { picking = true }) { Text("Change…", color = HB.accent) }
            }
            Divider()
            SaverSwitch("Include subfolders", null, prefs.photoSubfolders) { prefs.photoSubfolders = it; changed() }
            Divider()
            Text("Start after", fontSize = 18.sp, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                listOf(1, 3, 5, 10).forEach { m -> ChipButton("$m min", on = prefs.photoStartMin == m, color = HB.settings) { prefs.photoStartMin = m; changed() } }
            }
            Divider()
            Text("Change photo every", fontSize = 18.sp, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                listOf(10 to "10 s", 20 to "20 s", 60 to "1 min", 300 to "5 min").forEach { (s, l) ->
                    ChipButton(l, on = prefs.photoEverySec == s, color = HB.settings) { prefs.photoEverySec = s; changed() }
                }
            }
            Divider()
            SaverSwitch("Show clock, next event and weather", null, prefs.photoOverlay) { prefs.photoOverlay = it; changed() }
            Divider()
            Text("Photo fit", fontSize = 18.sp, modifier = Modifier.padding(top = 10.dp))
            Text("Fill screen crops the edges; Whole photo shows all of it on a blurred border.", color = HB.muted, fontSize = 14.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                ChipButton("Fill screen", on = prefs.photoFit == "fill", color = HB.settings) { prefs.photoFit = "fill"; changed() }
                ChipButton("Whole photo", on = prefs.photoFit == "whole", color = HB.settings) { prefs.photoFit = "whole"; changed() }
            }
        }
    }

    if (picking) PhotoFolderDialog(prefs.photoFolder ?: "Photos", onClose = { picking = false }) { f ->
        prefs.photoFolder = f; picking = false; changed(); vm.loadPhotos(force = true)
    }
}

@Composable
private fun SaverSwitch(title: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 18.sp)
            if (sub != null) Text(sub, color = HB.muted, fontSize = 14.sp)
        }
        Switch(checked, onChange)
    }
}

/* ------------------------------------------------------------------ folder picker */

private sealed class Listing {
    data object Loading : Listing()
    data class Ok(val l: FolderListing) : Listing()
    data class Failed(val why: String) : Listing()
}

/** Browses the user's Nextcloud folders (shared ones included) to choose where the screensaver's photos come from. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhotoFolderDialog(start: String, onClose: () -> Unit, onPick: (String) -> Unit) {
    var cur by remember { mutableStateOf(start.trim('/')) }
    val listing by produceState<Listing>(Listing.Loading, cur) {
        value = Listing.Loading
        value = try { Listing.Ok(Repo.io { Repo.dav.listFolder(cur) }) } catch (e: Exception) {
            // A folder that's gone (e.g. the default "Photos"): start from the top instead.
            if (cur.isNotEmpty() && e is org.rothweiler.homeboard.core.DavException && e.code == 404) { cur = ""; Listing.Loading }
            else Listing.Failed(e.message ?: e.toString())
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Photo folder") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FlowRow(modifier = Modifier.padding(bottom = 6.dp)) {
                    Photos.crumbs(cur).forEachIndexed { i, c ->
                        if (i > 0) Text(" › ", color = HB.faint)
                        Text(if (c.isEmpty()) "Nextcloud" else c.substringAfterLast('/'),
                            color = if (c == cur) HB.text else HB.muted, fontWeight = if (c == cur) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.clickable(enabled = c != cur) { cur = c })
                    }
                }
                when (val l = listing) {
                    is Listing.Loading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    is Listing.Failed -> Text(l.why, color = HB.bad)
                    is Listing.Ok -> {
                        if (cur.isNotEmpty()) FolderRow("..", null) { cur = cur.substringBeforeLast('/', "") }
                        l.l.folders.forEach { f -> FolderRow(f.substringAfterLast('/'), f) { cur = f } }
                        if (l.l.folders.isEmpty() && cur.isEmpty()) Empty("No folders.")
                        Text("${Photos.countText(l.l.photos.size, l.l.folders.size)} here", color = HB.muted, fontSize = 14.sp,
                            modifier = Modifier.padding(top = 12.dp))
                        if (l.l.photos.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                            l.l.photos.take(5).forEach { p -> Thumb(p) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onPick(cur) }, enabled = listing is Listing.Ok) { Text("Use “${Photos.folderName(cur)}”", color = HB.accent) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel", color = HB.muted) } },
    )
}

@Composable
private fun FolderRow(name: String, path: String?, onClick: () -> Unit) {
    // How many photos and folders a subfolder holds, looked up once it's on screen.
    val count by produceState<String?>(null, path) {
        value = path?.let { runCatching { Repo.io { Repo.dav.listFolder(it) } }.getOrNull() }?.let { Photos.countText(it.photos.size, it.folders.size) }
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("📁", fontSize = 20.sp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            if (count != null) Text(count!!, color = HB.muted, fontSize = 13.sp)
        }
        if (path != null) Text("›", color = HB.muted, fontSize = 20.sp)
    }
}

@Composable
private fun Thumb(p: org.rothweiler.homeboard.core.PhotoFile) {
    val bmp by produceState<ImageBitmap?>(null, p) {
        value = Repo.photo(p, 160, 120)?.asImageBitmap()
    }
    Box(Modifier.size(56.dp, 44.dp).clip(RoundedCornerShape(7.dp)).background(HB.line)) {
        bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}
