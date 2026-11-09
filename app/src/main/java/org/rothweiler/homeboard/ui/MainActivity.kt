package org.rothweiler.homeboard.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.Medication
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.rothweiler.homeboard.core.CalEvent
import org.rothweiler.homeboard.core.Dose
import org.rothweiler.homeboard.core.DoseState
import org.rothweiler.homeboard.data.Repo
import java.time.LocalDate
import java.time.LocalTime

/** Navigation sections. Most icons are small multi-color drawings; Settings is a line icon tinted in its color. */
enum class Screen(val label: String, @androidx.annotation.DrawableRes val icon: Int, val tinted: Boolean = false) {
    TODAY("Today", org.rothweiler.homeboard.R.drawable.nav_today),
    CALENDAR("Calendar", org.rothweiler.homeboard.R.drawable.nav_calendar),
    WEATHER("Weather", org.rothweiler.homeboard.R.drawable.nav_weather),
    TODO("To-Do", org.rothweiler.homeboard.R.drawable.nav_todo),
    GROCERY("Shopping", org.rothweiler.homeboard.R.drawable.nav_grocery),
    MEALS("Meals", org.rothweiler.homeboard.R.drawable.nav_meals),
    CHORES("Chores", org.rothweiler.homeboard.R.drawable.nav_chores),
    BOARD("Board", org.rothweiler.homeboard.R.drawable.nav_board),
    MEDS("Meds", org.rothweiler.homeboard.R.drawable.nav_meds),
    SETTINGS("Settings", org.rothweiler.homeboard.R.drawable.nav_settings, tinted = true);

    /** Each section has its own color in the current light or dark palette. */
    val color: androidx.compose.ui.graphics.Color
        get() = when (this) {
            TODAY -> HB.today; CALENDAR -> HB.calendar; WEATHER -> HB.weather; TODO -> HB.todo
            GROCERY -> HB.grocery; MEALS -> HB.meal; CHORES -> HB.chore; BOARD -> HB.board; MEDS -> HB.meds; SETTINGS -> HB.settings
        }
}

class MainActivity : ComponentActivity() {
    companion object {
        @Volatile var visible = false
    }

    private val vm: HomeViewModel by viewModels()
    private val openRequest = mutableStateOf<String?>(null)
    private val wallMode = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val night = (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        HB.p = if (night) DarkPalette else LightPalette
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(HB.bg.toArgbInt()))
        Repo.init(this)
        openRequest.value = intent?.getStringExtra("open")
        applyWallMode()
        askForNotifications()

        setContent {
            HomeBoardTheme {
                // Display size: shrink everything (spacing, text, icons) together by scaling the screen density.
                val scale = when (vm.displaySize) { "small" -> 0.67f; "medium" -> 0.78f; else -> 0.89f }
                val base = androidx.compose.ui.platform.LocalDensity.current
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(base.density * scale, base.fontScale)
                ) {
                    if (!vm.signedIn) LoginScreen(vm)
                    else HomeBoardUi(vm, wallMode.value, openRequest, onWallModeChanged = { applyWallMode() }, setDim = ::setDim)
                }
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) { vm.refresh(); delay(45_000) }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) { vm.tick(); delay(15_000) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openRequest.value = intent.getStringExtra("open")
    }

    override fun onResume() { super.onResume(); visible = true; applyWallMode(); vm.nudgeLogin() }
    override fun onPause() { super.onPause(); visible = false }

    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    private fun applyWallMode() {
        val on = Repo.prefs.wallMode
        wallMode.value = on
        val ctl = WindowCompat.getInsetsController(window, window.decorView)
        // A wall display shows over the lock screen and wakes for medication alerts.
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(on)
            setTurnScreenOn(on)
        }
        if (on) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctl.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            ctl.show(WindowInsetsCompat.Type.systemBars())
            ctl.isAppearanceLightStatusBars = !HB.dark
            ctl.isAppearanceLightNavigationBars = !HB.dark
            setDim(false)
        }
    }

    private fun setDim(dim: Boolean) {
        val lp = window.attributes
        val want = if (dim) 0.02f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        if (lp.screenBrightness != want) {
            lp.screenBrightness = want
            window.attributes = lp
        }
    }
}

private const val IDLE_MS = 3 * 60_000L
private const val WAKE_MS = 2 * 60_000L

@Composable
fun HomeBoardUi(vm: HomeViewModel, wall: Boolean, openRequest: MutableState<String?>, onWallModeChanged: () -> Unit, setDim: (Boolean) -> Unit) {
    var screen by rememberSaveable { mutableStateOf(Screen.TODAY) }
    var openEvent by remember { mutableStateOf<CalEvent?>(null) }
    var addEventDay by remember { mutableStateOf<LocalDate?>(null) }
    var lastTouch by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var wakeUntil by remember { mutableLongStateOf(0L) }
    var hiddenAlerts by remember { mutableStateOf(setOf<String>()) }
    val snack = remember { SnackbarHostState() }
    val scroll = rememberScrollState()

    LaunchedEffect(openRequest.value) {
        if (openRequest.value == "meds") { screen = Screen.MEDS; hiddenAlerts = emptySet() }
        openRequest.value = null
    }
    LaunchedEffect(vm.message) {
        vm.message?.let { snack.showSnackbar(it); vm.message = null }
    }
    LaunchedEffect(screen) { scroll.scrollTo(0) }
    BackHandler(enabled = screen != Screen.TODAY) { screen = Screen.TODAY }

    // Wall display: return to Today when nobody has touched the screen for a while.
    LaunchedEffect(vm.now, wall) {
        if (wall && System.currentTimeMillis() - lastTouch > IDLE_MS && (screen != Screen.TODAY || openEvent != null || addEventDay != null)) {
            screen = Screen.TODAY; openEvent = null; addEventDay = null
        }
    }

    val due: List<Dose> = if (wall) vm.dueAll() else vm.dueForThisDevice().filter { it.key !in hiddenAlerts }
    val night = wall && Repo.prefs.nightDim && inWindow(vm.now.toLocalTime(), Repo.prefs.nightStart, Repo.prefs.nightEnd)
    val dimmed = night && System.currentTimeMillis() > wakeUntil && due.isEmpty()
    LaunchedEffect(dimmed) { setDim(dimmed) }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(HB.bg)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) { awaitPointerEvent(PointerEventPass.Initial); lastTouch = System.currentTimeMillis() }
                }
            }
    ) {
        val wide = maxWidth >= 840.dp
        val rail = maxWidth >= 600.dp
        // Tabs the household switched off are left out of the navigation.
        val tabKey = mapOf(Screen.WEATHER to "weather", Screen.TODO to "todo", Screen.GROCERY to "shopping", Screen.MEALS to "meals", Screen.CHORES to "chores", Screen.BOARD to "board", Screen.MEDS to "meds")
        val shown = Screen.values().filter { s -> tabKey[s]?.let { vm.tabVisible(it) } ?: true }
        LaunchedEffect(shown) { if (screen !in shown) screen = Screen.TODAY }
        val bottomTabs = shown.filter { it != Screen.SETTINGS }
        val counts = mapOf(
            Screen.CHORES to vm.choresLeftToday(),
            Screen.TODO to vm.todos.count { !it.done },
            Screen.GROCERY to vm.groceries.count { !it.done },
            Screen.MEDS to (if (wall) vm.dueAll() else vm.dueForThisDevice()).size,
        )

        val content: @Composable (Modifier) -> Unit = { mod ->
            Column(mod.fillMaxSize()) {
                if (vm.loading && vm.lastSync == null) LinearProgressIndicator(Modifier.fillMaxWidth(), color = HB.accent)
                Column(
                    Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = if (rail) 28.dp else 14.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (!rail) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        // On phones Settings lives behind a gear so the bottom bar has room for the other tabs.
                        androidx.compose.material3.IconButton(onClick = { screen = Screen.SETTINGS }, modifier = Modifier.size(44.dp)) {
                            Icon(androidx.compose.ui.res.painterResource(Screen.SETTINGS.icon), "Settings", Modifier.size(28.dp),
                                tint = if (screen == Screen.SETTINGS) HB.settings else HB.muted)
                        }
                    }
                    vm.problem?.let { ProblemBanner(it) { vm.refresh(force = true) } }
                    when (screen) {
                        Screen.TODAY -> TodayScreen(vm, wide, go = { screen = it }, openEvent = { openEvent = it }, addEvent = { addEventDay = it })
                        Screen.CALENDAR -> CalendarScreen(vm, wide, openEvent = { openEvent = it }, addEvent = { addEventDay = it })
                        Screen.TODO -> TodoScreen(vm)
                        Screen.GROCERY -> GroceryScreen(vm)
                        Screen.MEDS -> MedsScreen(vm, wide)
                        Screen.MEALS -> MealsScreen(vm, wide)
                        Screen.CHORES -> ChoresScreen(vm, wide)
                        Screen.BOARD -> BoardScreen(vm, wide)
                        Screen.WEATHER -> WeatherScreen(vm, wide)
                        Screen.SETTINGS -> SettingsScreen(vm, wide, onWallModeChanged)
                    }
                    Spacer(Modifier.height(40.dp))
                }
            }
        }

        if (rail) {
            Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                NavigationRail(containerColor = HB.rail, modifier = Modifier.fillMaxHeight().widthIn(min = 112.dp)) {
                    Clock(vm)
                    shown.forEach { s ->
                        if (s == Screen.SETTINGS) Spacer(Modifier.weight(1f))
                        NavigationRailItem(
                            selected = screen == s, onClick = { screen = s },
                            icon = { NavIcon(s, counts[s] ?: 0) },
                            label = { Text(s.label, fontSize = 14.sp) },
                            colors = NavigationRailItemDefaults.colors(selectedIconColor = s.color, selectedTextColor = s.color,
                                indicatorColor = s.color.copy(alpha = 0.16f), unselectedIconColor = s.color.copy(alpha = 0.75f), unselectedTextColor = HB.muted),
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    }
                }
                Scaffold(snackbarHost = { SnackbarHost(snack) }, containerColor = HB.bg, contentWindowInsets = WindowInsets(0, 0, 0, 0)) { pad ->
                    content(Modifier.padding(pad))
                }
            }
        } else {
            Scaffold(
                snackbarHost = { SnackbarHost(snack) },
                containerColor = HB.bg,
                bottomBar = {
                    NavigationBar(containerColor = HB.rail) {
                        bottomTabs.forEach { s ->
                            NavigationBarItem(
                                selected = screen == s, onClick = { screen = s },
                                icon = { NavIcon(s, counts[s] ?: 0) },
                                // With many tabs, only the selected one shows its name so labels aren't cut off.
                                label = { Text(s.label, fontSize = 11.sp, maxLines = 1, softWrap = false) },
                                alwaysShowLabel = bottomTabs.size <= 6,
                                colors = NavigationBarItemDefaults.colors(selectedIconColor = s.color, selectedTextColor = s.color,
                                    indicatorColor = s.color.copy(alpha = 0.16f), unselectedIconColor = s.color.copy(alpha = 0.75f), unselectedTextColor = HB.muted),
                            )
                        }
                    }
                },
            ) { pad -> content(Modifier.padding(pad)) }
        }

        // Photo screensaver: only when nobody has touched the screen for a while, no dose is due and it isn't night.
        val saver = wall && !night && due.isEmpty() && openEvent == null && addEventDay == null &&
            photoSaverDue(System.currentTimeMillis() - lastTouch)
        if (saver) PhotoScreensaver(vm) { lastTouch = System.currentTimeMillis() }
        if (due.isNotEmpty()) MedAlert(vm, due, wall, onHide = { hiddenAlerts = hiddenAlerts + due.map { it.key } })
        if (dimmed) Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.8f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    wakeUntil = System.currentTimeMillis() + WAKE_MS; setDim(false)
                }
        )
    }

    openEvent?.let { e -> EventDetailDialog(vm, e) { openEvent = null } }
    addEventDay?.let { d -> AddEventDialog(vm, d) { addEventDay = null } }
}

private fun inWindow(t: LocalTime, start: String, end: String): Boolean {
    val s = LocalTime.parse(start)
    val e = LocalTime.parse(end)
    return if (s <= e) t >= s && t < e else t >= s || t < e
}

@Composable
private fun NavIcon(s: Screen, count: Int) {
    val icon: @Composable () -> Unit = {
        Icon(androidx.compose.ui.res.painterResource(s.icon), s.label, Modifier.size(30.dp),
            tint = if (s.tinted) s.color else androidx.compose.ui.graphics.Color.Unspecified)
    }
    if (count > 0) {
        BadgedBox(badge = {
            Badge(containerColor = if (s == Screen.MEDS) HB.bad else s.color, contentColor = androidx.compose.ui.graphics.Color.White) { Text("$count") }
        }) { icon() }
    } else icon()
}

@Composable
private fun Clock(vm: HomeViewModel) {
    val now = vm.now
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(top = 12.dp, bottom = 16.dp)) {
        Text(fmtTime(now.toLocalTime()).replace(Regex("\\s?[AaPp][Mm]$"), ""), fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
        Text(fmtDate(now.toLocalDate(), "EEE, MMM d"), color = HB.muted, fontSize = 14.sp)
    }
}

/** Full-screen "Medication time" alert. Chimes every 45 s on a wall display until handled. */
@Composable
private fun MedAlert(vm: HomeViewModel, due: List<Dose>, wall: Boolean, onHide: () -> Unit) {
    val ctx = LocalContext.current
    if (wall) {
        val keys = due.joinToString { it.key }
        DisposableEffect(keys) {
            var tone: Ringtone? = null
            val job = kotlinx.coroutines.MainScope().launch {
                while (true) {
                    runCatching {
                        tone?.stop()
                        tone = RingtoneManager.getRingtone(ctx, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
                        tone?.play()
                    }
                    delay(45_000)
                }
            }
            onDispose { job.cancel(); runCatching { tone?.stop() } }
        }
    }
    Box(
        Modifier.fillMaxSize().background(HB.bg.copy(alpha = 0.97f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 760.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(androidx.compose.ui.res.painterResource(org.rothweiler.homeboard.R.drawable.nav_meds), null, tint = androidx.compose.ui.graphics.Color.Unspecified, modifier = Modifier.size(48.dp))
                Text("  Medication time", fontSize = 34.sp, fontWeight = FontWeight.SemiBold)
            }
            Text("Tap Taken once the dose is done.", color = HB.muted, fontSize = 18.sp)
            due.forEach { d ->
                Column(
                    Modifier.fillMaxWidth().background(HB.panel, RoundedCornerShape(18.dp)).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    MemberTag(vm.house.member(d.med.memberId))
                    Text(d.med.name + (d.med.dose?.let { " · $it" } ?: ""), fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
                    Text("Scheduled ${fmtSlot(d.slot)}" + (d.med.notes?.let { " — $it" } ?: ""), color = HB.muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 12.dp)) {
                        GoodButton("✓  Taken", Modifier.weight(1f).heightIn(min = 68.dp)) { vm.logDose(d, DoseState.TAKEN) }
                        PlainButton("Snooze 10 min", Modifier.weight(1f).heightIn(min = 68.dp)) { vm.logDose(d, DoseState.SNOOZED, 10) }
                        PlainButton("Skip", Modifier.weight(1f).heightIn(min = 68.dp), color = HB.muted) { vm.logDose(d, DoseState.SKIPPED) }
                    }
                }
            }
            if (!wall) TextButton(onClick = onHide, modifier = Modifier.fillMaxWidth()) { Text("Not now", color = HB.muted) }
        }
    }
}

private fun androidx.compose.ui.graphics.Color.toArgbInt(): Int =
    android.graphics.Color.argb((alpha * 255).toInt(), (red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt())
