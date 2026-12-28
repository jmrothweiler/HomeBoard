package org.rothweiler.homeboard.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.rothweiler.homeboard.core.CalEvent
import org.rothweiler.homeboard.core.CalendarInfo
import org.rothweiler.homeboard.core.DavClient
import org.rothweiler.homeboard.core.Dose
import org.rothweiler.homeboard.core.DoseState
import org.rothweiler.homeboard.core.Doses
import org.rothweiler.homeboard.core.House
import org.rothweiler.homeboard.core.ICal
import org.rothweiler.homeboard.core.Med
import org.rothweiler.homeboard.core.Member
import org.rothweiler.homeboard.core.TaskItem
import org.rothweiler.homeboard.data.Repo
import org.rothweiler.homeboard.meds.MedCheck
import org.rothweiler.homeboard.meds.followsMed
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

enum class ListKind { TODO, GROCERY }


class HomeViewModel(app: Application) : AndroidViewModel(app) {
    private val zone: ZoneId get() = ZoneId.systemDefault()
    private val prefs get() = Repo.prefs

    var signedIn by mutableStateOf(prefs.signedIn)
    var calendars by mutableStateOf<List<CalendarInfo>>(emptyList())
    var todayEvents by mutableStateOf<List<CalEvent>>(emptyList())
    var month by mutableStateOf(YearMonth.now())
    var monthEvents by mutableStateOf<List<CalEvent>>(emptyList())
    /** "month", "week" or "day". */
    var calendarView by mutableStateOf(Repo.prefs.calendarView)
    val weekView get() = calendarView == "week"
    var day by mutableStateOf(LocalDate.now())
    var dayEvents by mutableStateOf<List<CalEvent>>(emptyList())
    var weekStart by mutableStateOf(weekStartOf(LocalDate.now()))
    var weekEvents by mutableStateOf<List<CalEvent>>(emptyList())
    var todos by mutableStateOf<List<TaskItem>>(emptyList())
    var groceries by mutableStateOf<List<TaskItem>>(emptyList())
    var house by mutableStateOf(Repo.cachedHouse())
    var now by mutableStateOf(LocalDateTime.now())
    var loading by mutableStateOf(false)
    var lastSync by mutableStateOf<LocalDateTime?>(null)
    var problem by mutableStateOf<String?>(null)        // persistent sync problem, shown as a banner
    /** The Devices card in Settings: null until loaded. */
    var devices by mutableStateOf<List<org.rothweiler.homeboard.core.DeviceInfo>?>(null)
    var devicesProblem by mutableStateOf<String?>(null)
    private var checkedInAt: LocalDateTime? = null
    var message by mutableStateOf<String?>(null)        // one-off snackbar text
    var settingsVersion by mutableStateOf(0)             // bumps when device settings change
    var displaySize by mutableStateOf(prefs.displaySize)

    fun chooseDisplaySize(size: String) {
        prefs.displaySize = size
        displaySize = size
    }

    var weatherCard by mutableStateOf(prefs.weatherCard)
    fun chooseWeatherCard(style: String) {
        prefs.weatherCard = style
        weatherCard = style
    }

    private var eventsLoadedAt: LocalDateTime? = null
    private var refreshJob: Job? = null

    /* ---------------------------------------------------------------- loading */

    fun refresh(force: Boolean = false) {
        if (!prefs.signedIn) return
        if (refreshJob?.isActive == true) return
        refreshJob = viewModelScope.launch {
            loading = true
            try {
                val cals = Repo.io { Repo.dav.listCalendars() }
                calendars = cals
                house = Repo.loadHouse()
                runCatching { checkIn() }   // the Devices card; never holds up syncing
                if (tabVisible("weather")) loadWeather()
                loadLists()
                val stale = eventsLoadedAt?.let { it.plusMinutes(5) < LocalDateTime.now() || it.toLocalDate() != LocalDate.now() } ?: true
                if (force || stale) {
                    loadToday()
                    loadMonth()
                    runCatching { loadMeals() }
                    eventsLoadedAt = LocalDateTime.now()
                }
                lastSync = LocalDateTime.now()
                problem = null
                MedCheck.runInBackground(getApplication<Application>(), house)
            } catch (e: Exception) {
                problem = e.message ?: e.toString()
            } finally {
                loading = false
                now = LocalDateTime.now()
            }
        }
    }

    fun tick() { now = LocalDateTime.now() }

    private fun visibleEventCalendars(): List<CalendarInfo> {
        val chosen = prefs.visibleCalendars
        return calendars.filter { it.hasEvents && (chosen == null || it.href in chosen) }
    }

    private suspend fun loadEvents(from: LocalDate, to: LocalDate): List<CalEvent> {
        val cals = visibleEventCalendars()
        val a = from.atStartOfDay(zone).toInstant()
        val b = to.atStartOfDay(zone).toInstant()
        return Repo.io {
            cals.flatMap { c -> runCatching { Repo.dav.events(c, a, b, zone) }.getOrElse { emptyList() } }
        }.sortedWith(compareBy({ !it.allDay }, { it.start }))
    }

    private suspend fun loadToday() {
        val t = LocalDate.now()
        todayEvents = loadEvents(t, t.plusDays(2))
    }

    fun monthGridStart(m: YearMonth): LocalDate {
        val first = m.atDay(1)
        return startOfWeek(first, prefs.monthFirstDay)
    }

    /** The first day of the week containing [d], when weeks begin on ISO weekday [first]. */
    fun startOfWeek(d: LocalDate, first: Int): LocalDate = d.minusDays(((d.dayOfWeek.value - first + 7) % 7).toLong())

    /** Start of [d]'s week for the week views (Calendar week, Meals). */
    fun weekStartOf(d: LocalDate): LocalDate = startOfWeek(d, prefs.weekFirstDay)

    /** Changes the first day of the week for the month grid or the week views. */
    fun setFirstDay(forMonth: Boolean, isoDay: Int) {
        if (forMonth) prefs.monthFirstDay = isoDay else prefs.weekFirstDay = isoDay
        weekStart = weekStartOf(weekStart.plusDays(3))
        mealsWeekStart = weekStartOf(mealsWeekStart.plusDays(3))
        settingsVersion++
        act { loadMonth(); runCatching { loadMeals() } }
    }

    /** Loads both the visible month and the visible week. */
    private suspend fun loadMonth() {
        val start = monthGridStart(month)
        monthEvents = loadEvents(start, start.plusDays(42))
        weekEvents = loadEvents(weekStart, weekStart.plusDays(7))
        dayEvents = loadEvents(day, day.plusDays(1))
    }

    fun showDay(d: LocalDate) {
        day = d
        viewModelScope.launch {
            try { dayEvents = loadEvents(d, d.plusDays(1)) } catch (e: Exception) { message = e.message }
        }
    }

    fun showWeek(start: LocalDate) {
        weekStart = weekStartOf(start)
        viewModelScope.launch {
            try { weekEvents = loadEvents(weekStart, weekStart.plusDays(7)) } catch (e: Exception) { message = e.message }
        }
    }

    fun chooseCalendarView(v: String) {
        calendarView = v
        Repo.prefs.calendarView = v
    }

    fun showMonth(m: YearMonth) {
        month = m
        viewModelScope.launch {
            try { loadMonth() } catch (e: Exception) { message = e.message }
        }
    }

    private suspend fun loadLists() {
        val td = listCal(ListKind.TODO)
        val gr = listCal(ListKind.GROCERY)
        val cutoff = LocalDateTime.now().minusDays(2)
        fun recent(t: TaskItem) = !t.done || (t.completedAt(zone)?.let { it > cutoff } ?: false)
        todos = if (td == null) emptyList() else Repo.io { Repo.dav.tasks(td) }.filter(::recent)
        groceries = if (gr == null) emptyList() else Repo.io { Repo.dav.tasks(gr) }.filter(::recent)
    }

    fun listCal(kind: ListKind): CalendarInfo? {
        val href = if (kind == ListKind.TODO) prefs.todoList else prefs.groceryList
        return calendars.firstOrNull { it.href == href }
    }

    /* ---------------------------------------------------------------- helpers */

    private fun act(success: String? = null, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
                if (success != null) message = success
            } catch (e: Exception) {
                message = e.message ?: "Something went wrong."
            }
        }
    }

    fun memberOf(t: TaskItem): Member? = t.categories.firstNotNullOfOrNull { house.memberByName(it) }
    /** A shopping item's color: its store's color, or Shopping green when it has no store. */
    fun itemColor(t: TaskItem): androidx.compose.ui.graphics.Color = storeOf(t)?.let { hexColor(it.color) } ?: HB.grocery
    fun storeColor(storeName: String?): androidx.compose.ui.graphics.Color =
        storeName?.let { house.storeByName(it) }?.let { hexColor(it.color) } ?: HB.grocery

    fun storeOf(t: TaskItem): org.rothweiler.homeboard.core.Store? = t.categories.firstNotNullOfOrNull { house.storeByName(it) }

    private fun replaceIn(kind: ListKind, t: TaskItem) {
        if (kind == ListKind.TODO) todos = todos.map { if (it.href == t.href) t else it }
        else groceries = groceries.map { if (it.href == t.href) t else it }
    }

    /* ---------------------------------------------------------------- events */

    fun writableEventCalendars() = calendars.filter { it.hasEvents && !it.readOnly }

    fun addEvent(cal: CalendarInfo, title: String, start: LocalDateTime, end: LocalDateTime, allDay: Boolean, location: String?, notes: String?,
                 repeat: org.rothweiler.homeboard.core.Repeat? = null, color: String? = null) =
        act("Event added") {
            Repo.io { Repo.dav.createEvent(cal, title.trim(), start, end, allDay, location?.ifBlank { null }, notes?.ifBlank { null }, zone, repeat = repeat, color = color) }
            loadToday(); loadMonth()
        }

    /** The color an event shows in: its own, or else its calendar's. */
    fun eventColor(e: CalEvent): String? = e.color ?: calendarFor(e)?.color

    /** Gives an event (every occurrence, if it repeats) its own color; null goes back to the calendar's. */
    fun setEventColor(e: CalEvent, color: String?) = act {
        Repo.io { Repo.dav.setEventColor(e.href, color) }
        loadToday(); loadMonth()
    }

    fun deleteEvent(e: CalEvent) = act("Event deleted") {
        Repo.io { Repo.dav.delete(e.href) }
        loadToday(); loadMonth()
    }

    fun calendarFor(e: CalEvent) = calendars.firstOrNull { it.href == e.calendarHref }

    /* ---------------------------------------------------------------- tasks */

    fun toggle(kind: ListKind, t: TaskItem) = act {
        val updated = Repo.io { Repo.dav.setTaskDone(t, !t.done) }
        replaceIn(kind, updated)
    }

    fun addTodo(text: String, member: Member?, due: LocalDate?) = act {
        val cal = listCal(ListKind.TODO) ?: error("Choose a to-do list in Settings first.")
        val t = Repo.io { Repo.dav.createTask(cal, text.trim(), due, listOfNotNull(member?.name), null) }
        todos = todos + t
    }

    fun editTodo(t: TaskItem, text: String, member: Member?, due: LocalDate?) = act {
        val updated = Repo.io {
            Repo.dav.updateTask(t) { v ->
                v.setText("SUMMARY", text.trim())
                if (due == null) v.remove("DUE") else v.set("DUE", ICal.date(due), mapOf("VALUE" to "DATE"))
                val others = t.categories.filter { house.memberByName(it) == null }
                setCategories(v, others + listOfNotNull(member?.name))
            }
        }
        replaceIn(ListKind.TODO, updated)
    }

    fun addGrocery(text: String, store: org.rothweiler.homeboard.core.Store?, qty: String? = null) = act {
        val cal = listCal(ListKind.GROCERY) ?: error("Choose a shopping list in Settings first.")
        val clean = text.trim()
        if (groceries.any { !it.done && it.summary.equals(clean, ignoreCase = true) && storeOf(it)?.id == store?.id }) return@act
        val t = Repo.io { Repo.dav.createTask(cal, clean, null, listOfNotNull(store?.name), qty?.ifBlank { null }) }
        groceries = groceries + t
        runCatching { house = Repo.updateHouse { it.recordGrocery(clean, null, LocalDateTime.now(), store?.name) } }
    }

    fun editGrocery(t: TaskItem, text: String, qty: String?, store: org.rothweiler.homeboard.core.Store?) = act {
        val updated = Repo.io {
            Repo.dav.updateTask(t) { v ->
                v.setText("SUMMARY", text.trim())
                v.setText("DESCRIPTION", qty?.ifBlank { null })
                // Only the store is HomeBoard's; any other categories (e.g. old aisles) are left as they are.
                val keep = t.categories.filter { house.storeByName(it) == null }
                setCategories(v, keep + listOfNotNull(store?.name))
            }
        }
        replaceIn(ListKind.GROCERY, updated)
        runCatching { house = Repo.updateHouse { it.recordGrocery(text, null, LocalDateTime.now(), store?.name) } }
    }

    /* ---------------------------------------------------------------- stores */

    /** Re-tags shopping items when a store is renamed (newName) or removed (null). */
    private suspend fun retagStore(oldName: String, newName: String?) {
        val tagged = groceries.filter { t -> t.categories.any { it.equals(oldName, ignoreCase = true) } }
        val updated = Repo.io {
            tagged.map { t ->
                Repo.dav.updateTask(t) { v ->
                    setCategories(v, t.categories.mapNotNull { if (it.equals(oldName, ignoreCase = true)) newName else it })
                }
            }
        }
        updated.forEach { replaceIn(ListKind.GROCERY, it) }
    }

    fun saveStore(st: org.rothweiler.homeboard.core.Store) = act {
        val old = house.stores.firstOrNull { it.id == st.id }
        if (house.stores.any { it.id != st.id && it.name.equals(st.name, ignoreCase = true) }) error("There's already a store called ${st.name}.")
        house = Repo.updateHouse { h ->
            if (h.stores.any { it.id == st.id }) h.copy(stores = h.stores.map { if (it.id == st.id) st else it })
            else h.copy(stores = h.stores + st)
        }
        if (old != null && old.name != st.name) retagStore(old.name, st.name)
    }

    /** Address of a store's icon in Nextcloud (needs the sign-in), or null if it has none. */
    fun storeIconUrl(st: org.rothweiler.homeboard.core.Store?): String? =
        st?.icon?.let { runCatching { Repo.dav.fileUrl("${prefs.houseFolder}/$it") }.getOrNull() }

    /** The main color of a store's icon, as "#rrggbb" (null if it has no icon). */
    suspend fun iconColor(st: org.rothweiler.homeboard.core.Store): String? {
        val url = storeIconUrl(st) ?: return null
        val bmp = Repo.image(url) ?: return null
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val px = IntArray(bmp.width * bmp.height)
            bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
            org.rothweiler.homeboard.core.DominantColor.of(px)
        }
    }

    /** Downloads the website's icon, saves it in HomeBoard/store-icons/ and hands back the store with it set. */
    fun fetchStoreIcon(st: org.rothweiler.homeboard.core.Store, website: String, onDone: (org.rothweiler.homeboard.core.Store) -> Unit) = act("Icon found") {
        val png = Repo.fetchFavicon(website)
        val rel = "store-icons/${st.id}-${System.currentTimeMillis() / 1000}.png"
        Repo.putBytes("${prefs.houseFolder}/$rel", png, "image/png")
        onDone(st.copy(website = website.trim(), icon = rel))
    }

    fun deleteStore(st: org.rothweiler.homeboard.core.Store) = act("Store removed") {
        house = Repo.updateHouse { h -> h.copy(stores = h.stores.filter { it.id != st.id }) }
        retagStore(st.name, null)   // its items stay on the list as "Any store"
    }

    fun forgetSuggestion(key: String) = act {
        house = Repo.updateHouse { it.copy(groceryHistory = it.groceryHistory - key) }
    }

    private fun setCategories(v: org.rothweiler.homeboard.core.ICalComponent, cats: List<String>) {
        v.remove("CATEGORIES")
        val c = cats.filter { it.isNotBlank() }.distinct()
        if (c.isNotEmpty()) v.set("CATEGORIES", c.joinToString(",") { ICal.escape(it) })
    }

    fun deleteTask(kind: ListKind, t: TaskItem) = act {
        Repo.io { Repo.dav.delete(t.href, t.etag) }
        if (kind == ListKind.TODO) todos = todos.filter { it.href != t.href } else groceries = groceries.filter { it.href != t.href }
    }

    fun clearDone(kind: ListKind) = act {
        val list = if (kind == ListKind.TODO) todos else groceries
        val done = list.filter { it.done }
        Repo.io { done.forEach { Repo.dav.delete(it.href, it.etag) } }
        if (kind == ListKind.TODO) todos = todos.filter { !it.done } else groceries = groceries.filter { !it.done }
    }

    /** True when To-Do and Shopping point at the same Nextcloud list (they'd show the same items). */
    fun listsShared(): Boolean = prefs.todoList != null && prefs.todoList == prefs.groceryList

    fun chooseList(kind: ListKind, cal: CalendarInfo) {
        val other = if (kind == ListKind.TODO) prefs.groceryList else prefs.todoList
        if (cal.href == other) {
            message = "\"${cal.name}\" is already used for ${if (kind == ListKind.TODO) "Shopping" else "To-Do"}. Pick or create a different list."
            return
        }
        if (kind == ListKind.TODO) prefs.todoList = cal.href else prefs.groceryList = cal.href
        settingsVersion++
        act { loadLists() }
    }

    fun clearList(kind: ListKind) {
        if (kind == ListKind.TODO) { prefs.todoList = null; todos = emptyList() } else { prefs.groceryList = null; groceries = emptyList() }
        settingsVersion++
    }

    fun createList(kind: ListKind, name: String) = act("List created") {
        val cal = Repo.io { Repo.dav.makeCalendar(name.trim(), listOf("VTODO"), if (kind == ListKind.TODO) "#5aa9f2" else "#6cc08b") }
        calendars = Repo.io { Repo.dav.listCalendars() }
        val real = calendars.firstOrNull { it.href.trimEnd('/') == cal.href.trimEnd('/') } ?: cal
        if (kind == ListKind.TODO) prefs.todoList = real.href else prefs.groceryList = real.href
        settingsVersion++
        loadLists()
    }

    /* ---------------------------------------------------------------- house: members & meds */

    fun saveMember(m: Member) = act {
        val old = house.member(m.id)
        house = Repo.updateHouse { h ->
            if (h.members.any { it.id == m.id }) h.copy(members = h.members.map { if (it.id == m.id) m else it })
            else h.copy(members = h.members + m)
        }
        // Tasks are tagged with the person's name, so carry the tag over on a rename.
        if (old != null && old.name != m.name) {
            val tagged = todos.filter { t -> t.categories.any { it.equals(old.name, ignoreCase = true) } }
            val updated = Repo.io {
                tagged.map { t ->
                    Repo.dav.updateTask(t) { v ->
                        setCategories(v, t.categories.map { if (it.equals(old.name, ignoreCase = true)) m.name else it })
                    }
                }
            }
            updated.forEach { replaceIn(ListKind.TODO, it) }
        }
    }

    fun deleteMember(m: Member) = act {
        house = Repo.updateHouse { h ->
            h.copy(members = h.members.filter { it.id != m.id },
                meds = h.meds.map { if (it.memberId == m.id) it.copy(memberId = null) else it })
        }
        prefs.remindMembers = prefs.remindMembers - m.id
    }

    fun saveMed(m: Med) = act("Saved") {
        house = Repo.updateHouse { h ->
            if (h.meds.any { it.id == m.id }) h.copy(meds = h.meds.map { if (it.id == m.id) m.copy(created = it.created) else it })
            else h.copy(meds = h.meds + m)
        }
        MedCheck.runInBackground(getApplication<Application>(), house)
    }

    /* ---- as-needed medicines */

    fun savePrnMed(m: org.rothweiler.homeboard.core.PrnMed) = act("Saved") {
        house = Repo.updateHouse { h -> h.copy(prnMeds = if (h.prnMeds.any { it.id == m.id }) h.prnMeds.map { if (it.id == m.id) m else it } else h.prnMeds + m) }
    }

    fun deletePrnMed(m: org.rothweiler.homeboard.core.PrnMed) = act("Removed") {
        house = Repo.updateHouse { h -> h.copy(prnMeds = h.prnMeds.filter { it.id != m.id }) }
    }

    /** Records (or corrects) an as-needed dose. */
    fun savePrnDose(d: org.rothweiler.homeboard.core.PrnDose, editing: Boolean) = act(if (editing) "Dose updated" else "Dose recorded") {
        house = Repo.updateHouse { h -> h.withPrnDose(d.copy(by = d.by ?: prefs.deviceName)) }
    }

    fun deletePrnDose(d: org.rothweiler.homeboard.core.PrnDose) = act("Dose removed") {
        house = Repo.updateHouse { h -> h.withPrnDose(d, remove = true) }
    }

    fun deleteMed(m: Med) = act("Medication deleted") {
        house = Repo.updateHouse { h -> h.copy(meds = h.meds.filter { it.id != m.id }) }
        MedCheck.runInBackground(getApplication<Application>(), house)
    }

    /** Records a dose. [at] is when it was given, for a missed dose marked given later; otherwise now. */
    fun logDose(d: Dose, state: DoseState?, minutes: Long = 10, at: LocalDateTime? = null) = act(
        when (state) { DoseState.TAKEN -> "Marked as given"; DoseState.SKIPPED -> "Skipped"; DoseState.SNOOZED -> "Snoozed $minutes min"; null -> null }
    ) {
        house = MedCheck.log(getApplication<Application>(), d.med.id, d.day, d.slot, state, minutes, at)
        now = LocalDateTime.now()
    }

    fun dosesToday(): List<Dose> = Doses.forDay(house, now.toLocalDate(), now)
    fun dueForThisDevice(): List<Dose> = Doses.due(house, now).filter { followsMed(it.med) }
    fun dueAll(): List<Dose> = Doses.due(house, now)

    /* ---------------------------------------------------------------- settings */

    /** Saves a calendar's colour in Nextcloud, so it matches everywhere that account is used. */
    fun setCalendarColor(cal: CalendarInfo, color: String) = act("Colour saved") {
        Repo.io { Repo.dav.setCalendarColor(cal, color) }
        calendars = calendars.map { if (it.href == cal.href) it.copy(color = color) else it }
    }

    fun setCalendarVisible(cal: CalendarInfo, show: Boolean) {
        val all = calendars.filter { it.hasEvents }.map { it.href }.toSet()
        val cur = prefs.visibleCalendars ?: all
        val next = if (show) cur + cal.href else cur - cal.href
        prefs.visibleCalendars = if (next == all) null else next
        settingsVersion++
        act { loadToday(); loadMonth() }
    }

    fun isCalendarVisible(cal: CalendarInfo) = prefs.visibleCalendars?.contains(cal.href) ?: true

    fun settingsChanged() {
        settingsVersion++
        MedCheck.runInBackground(getApplication<Application>(), house)
    }

    fun changeFolder(folder: String) {
        prefs.houseFolder = folder
        settingsVersion++
        refresh(force = true)
    }

    fun signIn(server: String, login: String, password: String) {
        prefs.server = server
        prefs.login = login
        prefs.appPassword = password
        signedIn = true
        refresh(force = true)
    }

    fun signOut() {
        Repo.signOut()
        signedIn = false
        calendars = emptyList(); todayEvents = emptyList(); monthEvents = emptyList(); weekEvents = emptyList(); dayEvents = emptyList()
        todos = emptyList(); groceries = emptyList(); house = House()
        MedCheck.runInBackground(getApplication<Application>())
    }

    /* ---------------------------------------------------------------- sign-in */

    var loginBusy by mutableStateOf<String?>(null)
    var loginError by mutableStateOf<String?>(null)
    private var loginJob: Job? = null
    private val loginNudge = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)

    /** Called when the app comes back to the screen, so a browser approval is picked up right away. */
    fun nudgeLogin() { loginNudge.trySend(Unit) }

    fun cancelLogin() { loginJob?.cancel(); loginJob = null; loginBusy = null }

    /** Nextcloud Login Flow v2. Runs in the ViewModel so leaving for the browser can't interrupt it. */
    fun browserLogin(input: String, openBrowser: (String) -> Unit) {
        if (loginJob?.isActive == true) return
        loginError = null
        loginJob = viewModelScope.launch {
            try {
                val base = org.rothweiler.homeboard.data.LoginFlow.normalizeServer(input)
                loginBusy = "Contacting Nextcloud…"
                val start = Repo.io { org.rothweiler.homeboard.data.LoginFlow.start(base) }
                loginBusy = "Approve HomeBoard in the browser, then come back here."
                openBrowser(start.loginUrl)
                while (loginNudge.tryReceive().isSuccess) { /* drop stale nudges */ }
                val r = org.rothweiler.homeboard.data.LoginFlow.await(start, base, loginNudge)
                loginBusy = "Checking your calendars…"
                testLogin(r.server, r.login, r.appPassword)?.let { problem ->
                    // The address Nextcloud reports can differ from the one typed; try the typed one too.
                    if (r.server != base && testLogin(base, r.login, r.appPassword) == null) {
                        signIn(base, r.login, r.appPassword); return@launch
                    }
                    throw Exception(problem)
                }
                signIn(r.server, r.login, r.appPassword)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                loginError = e.message ?: "Sign-in failed (${e.javaClass.simpleName})."
            } finally {
                loginBusy = null
            }
        }
    }

    fun manualLogin(input: String, user: String, password: String) {
        if (loginJob?.isActive == true) return
        loginError = null
        loginJob = viewModelScope.launch {
            try {
                loginBusy = "Checking…"
                val base = org.rothweiler.homeboard.data.LoginFlow.normalizeServer(input)
                val problem = testLogin(base, user.trim(), password.trim())
                if (problem == null) signIn(base, user.trim(), password.trim()) else loginError = problem
            } finally {
                loginBusy = null
            }
        }
    }

    /** Checks the credentials before saving them. */
    suspend fun testLogin(server: String, login: String, password: String): String? = try {
        Repo.io {
            val c = DavClient(org.rothweiler.homeboard.data.OkHttpTransport(login, password), server)
            c.listCalendars()
        }
        null
    } catch (e: Exception) {
        e.message ?: "Couldn't connect (${e.javaClass.simpleName})."
    }

    /* ================================================================ meals (dinners) */

    var recipes by mutableStateOf<List<org.rothweiler.homeboard.core.RecipeStub>>(emptyList())
    var recipesLoaded by mutableStateOf(false)
    var cookbookProblem by mutableStateOf<String?>(null)
    val recipeCache = androidx.compose.runtime.mutableStateMapOf<String, org.rothweiler.homeboard.core.Recipe>()
    var mealsWeekStart by mutableStateOf(weekStartOf(LocalDate.now()))
    var mealEvents by mutableStateOf<List<CalEvent>>(emptyList())
    var todayDinners by mutableStateOf<List<CalEvent>>(emptyList())

    /** The calendar that holds dinners: the one chosen on this device, else any writable one named like "Meals". */
    fun mealsCal(): CalendarInfo? {
        val chosen = prefs.mealsCalendar
        return calendars.firstOrNull { it.href == chosen }
            ?: calendars.firstOrNull { it.hasEvents && !it.readOnly && it.name.contains("meal", ignoreCase = true) }
            ?: calendars.firstOrNull { it.hasEvents && !it.readOnly && it.name.contains("dinner", ignoreCase = true) }
    }

    private suspend fun loadMeals() {
        val cal = mealsCal() ?: run { mealEvents = emptyList(); todayDinners = emptyList(); return }
        val a = mealsWeekStart
        mealEvents = Repo.io { Repo.dav.events(cal, a.atStartOfDay(zone).toInstant(), a.plusDays(7).atStartOfDay(zone).toInstant(), zone) }
        val t = LocalDate.now()
        todayDinners = if (t >= a && t < a.plusDays(7)) mealEvents.filter { it.overlaps(t) }
            else Repo.io { Repo.dav.events(cal, t.atStartOfDay(zone).toInstant(), t.plusDays(1).atStartOfDay(zone).toInstant(), zone) }
    }

    fun showMealsWeek(start: LocalDate) {
        mealsWeekStart = weekStartOf(start)
        act { loadMeals() }
    }

    fun dinnersOn(d: LocalDate) = mealEvents.filter { it.overlaps(d) }

    fun loadRecipes(force: Boolean = false) {
        if (recipesLoaded && !force) return
        viewModelScope.launch {
            try {
                recipes = Repo.io { Repo.cookbook.list() }
                cookbookProblem = null
            } catch (e: Exception) {
                cookbookProblem = e.message
            } finally {
                recipesLoaded = true
            }
        }
    }

    // Bumped when a recipe is saved, so a changed picture or recipe shows straight away.
    private val imageVersion = mutableMapOf<String, Long>()
    var recipeVersion by mutableStateOf(0)
        private set

    fun recipeImage(id: String, full: Boolean = false) = Repo.cookbook.imageUrl(id, full) + (imageVersion[id]?.let { "&v=$it" } ?: "")

    /** A recipe as Cookbook stores it, plus the editor's view of it. */
    suspend fun recipeForEditing(id: String): Pair<Map<String, Any?>, org.rothweiler.homeboard.core.RecipeDraft> =
        Repo.io { Repo.cookbook.raw(id).let { it to org.rothweiler.homeboard.core.Cookbook.draftFrom(it) } }

    /** Saves a new recipe ([id] null) or changes to one in Nextcloud Cookbook; [onDone] gets its id. */
    fun saveRecipe(id: String?, raw: Map<String, Any?>?, draft: org.rothweiler.homeboard.core.RecipeDraft, onDone: (String) -> Unit) =
        act(if (id != null) "Recipe saved" else "Recipe added to your cookbook") {
            val newId = Repo.io { Repo.cookbook.save(id, org.rothweiler.homeboard.core.Cookbook.applyDraft(raw ?: emptyMap(), draft)) }
            imageVersion[newId] = System.currentTimeMillis()
            recipeCache.remove(newId)
            recipes = Repo.io { Repo.cookbook.list() }
            recipeVersion++
            onDone(newId)
        }

    fun deleteRecipe(id: String, onDone: () -> Unit) = act("Recipe deleted") {
        Repo.io { Repo.cookbook.delete(id) }
        recipeCache.remove(id)
        recipes = Repo.io { Repo.cookbook.list() }
        onDone()
    }

    suspend fun recipe(id: String): org.rothweiler.homeboard.core.Recipe {
        recipeCache[id]?.let { return it }
        val r = Repo.io { Repo.cookbook.recipe(id) }
        recipeCache[id] = r
        return r
    }

    fun openRecipe(id: String) = act { recipe(id) }

    fun importRecipe(url: String, onDone: (String) -> Unit) = act("Recipe added to your cookbook") {
        val id = Repo.io { Repo.cookbook.import(url) }
        recipes = Repo.io { Repo.cookbook.list() }
        if (id.isNotEmpty()) onDone(id)
    }

    fun chooseMealsCalendar(cal: CalendarInfo) {
        prefs.mealsCalendar = cal.href
        settingsVersion++
        act { loadMeals() }
    }

    fun createMealsCalendar() = act("Meals calendar created") {
        val cal = Repo.io { Repo.dav.makeCalendar("Meals", listOf("VEVENT"), "#e8a100") }
        calendars = Repo.io { Repo.dav.listCalendars() }
        prefs.mealsCalendar = (calendars.firstOrNull { it.href.trimEnd('/') == cal.href.trimEnd('/') } ?: cal).href
        settingsVersion++
        loadMeals()
    }

    /** Puts a dinner on the plan: a 6–7 PM event in the Meals calendar, linked to the recipe. */
    fun planDinner(day: LocalDate, recipe: org.rothweiler.homeboard.core.RecipeStub?, text: String?) = act("Dinner planned") {
        val cal = mealsCal() ?: error("Set up a Meals calendar first.")
        val title = recipe?.name ?: text?.trim()?.ifEmpty { null } ?: error("Pick a recipe or type a dinner.")
        val extra = if (recipe != null) mapOf("X-HOMEBOARD-RECIPE" to recipe.id) else emptyMap()
        Repo.io { Repo.dav.createEvent(cal, title, day.atTime(18, 0), day.atTime(19, 0), false, null, "Dinner", zone, extra) }
        loadMeals()
    }

    fun removeDinner(e: CalEvent) = act("Removed from the plan") {
        Repo.io { Repo.dav.delete(e.href) }
        loadMeals()
    }

    private fun openShoppingNames() = groceries.filter { !it.done }.map { it.summary }

    fun ingredientOnList(i: org.rothweiler.homeboard.core.Ingredient) = org.rothweiler.homeboard.core.Ingredients.onList(i.item, openShoppingNames())

    /** Adds ingredients to the shopping list (amount goes in the item's quantity). */
    fun addIngredients(items: List<org.rothweiler.homeboard.core.Ingredient>, store: org.rothweiler.homeboard.core.Store?, done: () -> Unit = {}) =
        act(if (items.size == 1) "Added 1 item to Shopping" else "Added ${items.size} items to Shopping") {
            val cal = listCal(ListKind.GROCERY) ?: error("Choose a shopping list first (Shopping tab).")
            val added = Repo.io {
                items.map { i -> Repo.dav.createTask(cal, i.item.replaceFirstChar { it.uppercase() }, null, listOfNotNull(store?.name), i.amount) }
            }
            groceries = groceries + added
            runCatching {
                house = Repo.updateHouse { h -> items.fold(h) { acc, i -> acc.recordGrocery(i.item.replaceFirstChar { it.uppercase() }, null, LocalDateTime.now(), store?.name) } }
            }
            done()
        }

    /** Every ingredient of this week's planned dinners that isn't on the shopping list yet (no duplicates). */
    suspend fun weekIngredientsNeeded(): List<org.rothweiler.homeboard.core.Ingredient> {
        val ids = mealEvents.mapNotNull { it.recipeId }.distinct()
        val out = mutableListOf<org.rothweiler.homeboard.core.Ingredient>()
        for (id in ids) {
            val r = runCatching { recipe(id) }.getOrNull() ?: continue
            for (line in r.ingredients) {
                val i = org.rothweiler.homeboard.core.Ingredients.parse(line)
                if (ingredientOnList(i)) continue
                if (out.any { org.rothweiler.homeboard.core.Ingredients.onList(i.item, listOf(it.item)) }) continue
                out.add(i)
            }
        }
        return out
    }

    /* ================================================================ chores */

    fun choresOn(d: LocalDate) = org.rothweiler.homeboard.core.Chores.forDay(house, d)
    fun choresLeftToday() = if (tabVisible("chores")) choresOn(now.toLocalDate()).count { it.done == null } else 0

    fun toggleChore(t: org.rothweiler.homeboard.core.ChoreTask) = act {
        val done = if (t.done == null) org.rothweiler.homeboard.core.ChoreDone(LocalDateTime.now(), prefs.deviceName) else null
        house = Repo.updateHouse { it.withChoreDone(t.key, done) }
    }

    fun saveChore(c: org.rothweiler.homeboard.core.Chore) = act("Saved") {
        house = Repo.updateHouse { h ->
            if (h.chores.any { it.id == c.id }) h.copy(chores = h.chores.map { if (it.id == c.id) c else it }) else h.copy(chores = h.chores + c)
        }
    }

    fun deleteChore(c: org.rothweiler.homeboard.core.Chore) = act("Chore deleted") {
        house = Repo.updateHouse { h -> h.copy(chores = h.chores.filter { it.id != c.id }) }
    }

    /* ================================================================ tabs */

    fun tabVisible(name: String) = name !in house.hiddenTabs

    /* ================================================================ photo screensaver */

    var photos by mutableStateOf<List<org.rothweiler.homeboard.core.PhotoFile>>(emptyList())
    var photosProblem by mutableStateOf<String?>(null)
    var photosLoading by mutableStateOf(false)
    private var photosKey: String? = null
    private var photosAt = 0L

    /** Finds the photos in the chosen folder: at most once an hour, or at once when the folder changes. */
    fun loadPhotos(force: Boolean = false) {
        val folder = prefs.photoFolder ?: run { photos = emptyList(); return }
        val sub = prefs.photoSubfolders
        val key = "$folder|$sub"
        if (photosLoading || (!force && key == photosKey && System.currentTimeMillis() - photosAt < 60 * 60_000L)) return
        if (key != photosKey) photos = emptyList()
        photosKey = key
        photosLoading = true
        viewModelScope.launch {
            try {
                val d = Repo.dav
                photos = Repo.io { org.rothweiler.homeboard.core.Photos.collect(d::listFolder, folder, sub) }
                photosProblem = if (photos.isEmpty()) "No photos in ${org.rothweiler.homeboard.core.Photos.folderName(folder)}." else null
                photosAt = System.currentTimeMillis()
            } catch (e: Exception) {
                photosProblem = if (e is org.rothweiler.homeboard.core.DavException && e.code == 404)
                    "The folder ${org.rothweiler.homeboard.core.Photos.folderName(folder)} wasn't found in Nextcloud."
                    else e.message ?: e.toString()
                photosAt = System.currentTimeMillis() - 55 * 60_000L   // try again in about 5 minutes
            } finally {
                photosLoading = false
            }
        }
    }

    /* ================================================================ weather */

    var forecast by mutableStateOf<org.rothweiler.homeboard.core.Forecast?>(null)
    var forecastAt by mutableStateOf<LocalDateTime?>(null)
    var weatherProblem by mutableStateOf<String?>(null)
    private var forecastFor: org.rothweiler.homeboard.core.WeatherPlace? = null
    private var weatherJob: Job? = null

    fun weatherPlace() = house.weather ?: org.rothweiler.homeboard.core.DEFAULT_WEATHER_PLACE

    /** Gets the forecast from Open-Meteo, at most every 30 minutes unless forced. */
    fun loadWeather(force: Boolean = false) {
        val p = weatherPlace()
        val fresh = forecastAt?.let { it.plusMinutes(30) > LocalDateTime.now() } == true && forecastFor == p
        if ((fresh && !force) || weatherJob?.isActive == true) return
        weatherJob = viewModelScope.launch {
            try {
                val text = Repo.fetchText(org.rothweiler.homeboard.core.Weather.forecastUrl(p))
                forecast = Repo.io { org.rothweiler.homeboard.core.Weather.parseForecast(text) }
                forecastFor = p
                forecastAt = LocalDateTime.now()
                weatherProblem = null
            } catch (e: Exception) {
                weatherProblem = e.message ?: "Couldn't get the forecast."
            }
        }
    }

    /** Towns or ZIP codes matching a search. */
    suspend fun searchPlaces(q: String): List<org.rothweiler.homeboard.core.WeatherPlace> {
        val text = Repo.fetchText(org.rothweiler.homeboard.core.Weather.geocodeUrl(q))
        return org.rothweiler.homeboard.core.Weather.parseGeocode(text, q)
    }

    fun setWeatherPlace(p: org.rothweiler.homeboard.core.WeatherPlace) = act("Weather is now for ${p.name}") {
        house = Repo.updateHouse { h -> h.copy(weather = p) }
        forecast = null
        forecastAt = null
        loadWeather(force = true)
    }

    fun setTabVisible(name: String, on: Boolean) = act {
        house = Repo.updateHouse { h -> h.copy(hiddenTabs = if (on) h.hiddenTabs - name else h.hiddenTabs + name) }
    }

    /* ================================================================ trash & recycling */

    fun trashAlert() = house.trash.alert(now)

    fun binsOut(day: LocalDate) = act("Thanks!") {
        house = Repo.updateHouse { h -> h.copy(trash = h.trash.copy(done = h.trash.done + day).pruned(LocalDate.now())) }
    }

    fun saveTrash(plan: org.rothweiler.homeboard.core.TrashPlan) = act {
        house = Repo.updateHouse { h -> h.copy(trash = plan.pruned(LocalDate.now())) }
    }

    /** The regular pickup date this week (today or later) that a holiday could push back. */
    fun thisWeeksRegularPickup(): LocalDate? {
        val t = house.trash
        val today = LocalDate.now()
        return (0L..6L).map { today.plusDays(it) }.firstOrNull { d -> (t.trash?.scheduled(d) == true) || (t.recycling?.scheduled(d) == true) }
    }

    fun toggleDelay() = act {
        val d = thisWeeksRegularPickup() ?: error("No pickup is scheduled this week.")
        house = Repo.updateHouse { h ->
            val delayed = if (d in h.trash.delayed) h.trash.delayed - d else h.trash.delayed + d
            h.copy(trash = h.trash.copy(delayed = delayed).pruned(LocalDate.now()))
        }
    }

    /* ================================================================ whiteboards */

    val boardContents = androidx.compose.runtime.mutableStateMapOf<String, org.rothweiler.homeboard.core.Board>()
    private val myStrokes = HashMap<String, ArrayDeque<String>>()   // this device's strokes, for Undo
    private val boardLock = kotlinx.coroutines.sync.Mutex()

    /** Name shown on notes and strokes: the device name (e.g. "Kitchen tablet"). */
    fun noteAuthor(): String = prefs.deviceName

    fun boardList(): List<org.rothweiler.homeboard.core.BoardInfo> =
        house.boards.ifEmpty { listOf(org.rothweiler.homeboard.core.BoardInfo("family", "Family board")) }

    fun loadBoard(id: String) {
        viewModelScope.launch {
            if (boardLock.isLocked) return@launch     // a save is in flight; it brings the latest copy back
            try { boardContents[id] = Repo.io { Repo.boards.load(id) } } catch (e: Exception) { message = e.message }
        }
    }

    /** Shows the change at once, then saves it on top of the latest copy in Nextcloud. */
    fun changeBoard(id: String, vararg ops: org.rothweiler.homeboard.core.BoardOp) {
        val local = ops.fold(boardContents[id] ?: org.rothweiler.homeboard.core.Board()) { b, op -> op.apply(b) }
        boardContents[id] = local
        for (op in ops) if (op is org.rothweiler.homeboard.core.BoardOp.AddStroke) myStrokes.getOrPut(id) { ArrayDeque() }.addLast(op.stroke.id)
        viewModelScope.launch {
            boardLock.lock()
            try {
                boardContents[id] = Repo.io { Repo.boards.apply(id, ops.toList(), prefs.deviceName) }
            } catch (e: Exception) {
                message = e.message ?: "Couldn't save the board."
            } finally { boardLock.unlock() }
        }
    }

    fun canUndo(id: String) = myStrokes[id]?.any { sid -> boardContents[id]?.strokes?.any { it.id == sid } == true } == true

    fun undo(id: String) {
        val q = myStrokes[id] ?: return
        while (q.isNotEmpty()) {
            val sid = q.removeLast()
            if (boardContents[id]?.strokes?.any { it.id == sid } == true) {
                changeBoard(id, org.rothweiler.homeboard.core.BoardOp.RemoveStrokes(setOf(sid)))
                return
            }
        }
    }

    fun addBoard(name: String, onCreated: (String) -> Unit) = act {
        val info = org.rothweiler.homeboard.core.BoardInfo(org.rothweiler.homeboard.core.Board.newId(), name.trim())
        house = Repo.updateHouse { h ->
            val base = h.boards.ifEmpty { listOf(org.rothweiler.homeboard.core.BoardInfo("family", "Family board")) }
            h.copy(boards = base + info)
        }
        onCreated(info.id)
    }

    fun renameBoard(id: String, name: String) = act {
        house = Repo.updateHouse { h ->
            val base = h.boards.ifEmpty { listOf(org.rothweiler.homeboard.core.BoardInfo("family", "Family board")) }
            h.copy(boards = base.map { if (it.id == id) it.copy(name = name.trim()) else it })
        }
    }

    fun deleteBoard(id: String) = act("Board deleted") {
        house = Repo.updateHouse { h ->
            val base = h.boards.ifEmpty { listOf(org.rothweiler.homeboard.core.BoardInfo("family", "Family board")) }
            h.copy(boards = base.filter { it.id != id })
        }
        Repo.io { Repo.boards.delete(id) }
        boardContents.remove(id)
    }

    /** Saves a PNG of the board to HomeBoard/Board pictures/ in Nextcloud. */
    fun saveBoardPicture(id: String) = act {
        val b = boardContents[id] ?: Repo.io { Repo.boards.load(id) }
        val name = boardList().firstOrNull { it.id == id }?.name ?: "Board"
        val png = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { BoardRender.png(b, 2000) }
        val stamp = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm"))
        val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "-")
        val path = "${prefs.houseFolder}/Board pictures/$safe $stamp.png"
        Repo.putBytes(path, png, "image/png")
        message = "Saved to Nextcloud: ${path.substringAfter('/')}"
    }

    /* ---------------------------------------------------------------- devices (Settings) */

    /** Saves this device's check-in file (name, version, account, time), at most every 15 minutes. */
    private suspend fun checkIn(force: Boolean = false) {
        val last = checkedInAt
        if (!force && last != null && last.plusMinutes(org.rothweiler.homeboard.core.Devices.CHECK_IN_MINUTES) > LocalDateTime.now()) return
        checkedInAt = LocalDateTime.now()
        val app = getApplication<Application>()
        val version = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull() ?: ""
        val kind = if (app.resources.configuration.smallestScreenWidthDp >= 600) "tablet" else "phone"
        val id = prefs.deviceId
        Repo.io {
            val me = org.rothweiler.homeboard.core.DeviceInfo(id, prefs.deviceName, "android", kind, version, Repo.dav.userId(), LocalDateTime.now())
            Repo.dav.putFile(org.rothweiler.homeboard.core.Devices.path(prefs.houseFolder, id), org.rothweiler.homeboard.core.Devices.toJson(me), null, false)
        }
    }

    /** Reads every device's check-in file for the Devices card. */
    fun loadDevices() {
        viewModelScope.launch {
            try {
                checkIn(force = true)
                val dir = org.rothweiler.homeboard.core.Devices.dir(prefs.houseFolder)
                devices = Repo.io {
                    Repo.dav.jsonFiles(dir).mapNotNull { n ->
                        runCatching { Repo.dav.getFile("$dir/$n") }.getOrNull()?.let { org.rothweiler.homeboard.core.Devices.fromJson(it.first) }
                    }
                }
                devicesProblem = null
                now = LocalDateTime.now()
            } catch (e: Exception) {
                devicesProblem = e.message ?: e.toString()
            }
        }
    }

    /** Takes a device off the list (it comes back if it checks in again). */
    fun removeDevice(d: org.rothweiler.homeboard.core.DeviceInfo) = act("Removed from the list") {
        Repo.io { Repo.dav.deleteFile(org.rothweiler.homeboard.core.Devices.path(prefs.houseFolder, d.id)) }
        devices = devices?.filter { it.id != d.id }
    }
}
