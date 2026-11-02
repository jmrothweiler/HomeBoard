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

val AISLES = listOf("Produce", "Dairy", "Meat & Fish", "Bakery", "Pantry", "Frozen", "Drinks", "Household", "Personal care")

class HomeViewModel(app: Application) : AndroidViewModel(app) {
    private val zone: ZoneId get() = ZoneId.systemDefault()
    private val prefs get() = Repo.prefs

    var signedIn by mutableStateOf(prefs.signedIn)
    var calendars by mutableStateOf<List<CalendarInfo>>(emptyList())
    var todayEvents by mutableStateOf<List<CalEvent>>(emptyList())
    var month by mutableStateOf(YearMonth.now())
    var monthEvents by mutableStateOf<List<CalEvent>>(emptyList())
    var weekView by mutableStateOf(Repo.prefs.calendarWeek)
    var weekStart by mutableStateOf(sundayOf(LocalDate.now()))
    var weekEvents by mutableStateOf<List<CalEvent>>(emptyList())
    var todos by mutableStateOf<List<TaskItem>>(emptyList())
    var groceries by mutableStateOf<List<TaskItem>>(emptyList())
    var house by mutableStateOf(Repo.cachedHouse())
    var now by mutableStateOf(LocalDateTime.now())
    var loading by mutableStateOf(false)
    var lastSync by mutableStateOf<LocalDateTime?>(null)
    var problem by mutableStateOf<String?>(null)        // persistent sync problem, shown as a banner
    var message by mutableStateOf<String?>(null)        // one-off snackbar text
    var settingsVersion by mutableStateOf(0)             // bumps when device settings change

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
                loadLists()
                val stale = eventsLoadedAt?.let { it.plusMinutes(5) < LocalDateTime.now() || it.toLocalDate() != LocalDate.now() } ?: true
                if (force || stale) {
                    loadToday()
                    loadMonth()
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
        return first.minusDays((first.dayOfWeek.value % 7).toLong())   // weeks start on Sunday
    }

    fun sundayOf(d: LocalDate): LocalDate = d.minusDays((d.dayOfWeek.value % 7).toLong())

    /** Loads both the visible month and the visible week. */
    private suspend fun loadMonth() {
        val start = monthGridStart(month)
        monthEvents = loadEvents(start, start.plusDays(42))
        weekEvents = loadEvents(weekStart, weekStart.plusDays(7))
    }

    fun showWeek(start: LocalDate) {
        weekStart = sundayOf(start)
        viewModelScope.launch {
            try { weekEvents = loadEvents(weekStart, weekStart.plusDays(7)) } catch (e: Exception) { message = e.message }
        }
    }

    fun chooseWeekView(on: Boolean) {
        weekView = on
        Repo.prefs.calendarWeek = on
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
    fun storeOf(t: TaskItem): org.rothweiler.homeboard.core.Store? = t.categories.firstNotNullOfOrNull { house.storeByName(it) }
    fun aisleOf(t: TaskItem): String? = t.categories.firstOrNull { c -> house.memberByName(c) == null && house.storeByName(c) == null }

    private fun replaceIn(kind: ListKind, t: TaskItem) {
        if (kind == ListKind.TODO) todos = todos.map { if (it.href == t.href) t else it }
        else groceries = groceries.map { if (it.href == t.href) t else it }
    }

    /* ---------------------------------------------------------------- events */

    fun writableEventCalendars() = calendars.filter { it.hasEvents && !it.readOnly }

    fun addEvent(cal: CalendarInfo, title: String, start: LocalDateTime, end: LocalDateTime, allDay: Boolean, location: String?, notes: String?) =
        act("Event added") {
            Repo.io { Repo.dav.createEvent(cal, title.trim(), start, end, allDay, location?.ifBlank { null }, notes?.ifBlank { null }, zone) }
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

    fun addGrocery(text: String, aisle: String?, store: org.rothweiler.homeboard.core.Store?, qty: String? = null) = act {
        val cal = listCal(ListKind.GROCERY) ?: error("Choose a shopping list in Settings first.")
        val clean = text.trim()
        if (groceries.any { !it.done && it.summary.equals(clean, ignoreCase = true) && storeOf(it)?.id == store?.id }) return@act
        val a = aisle ?: house.groceryHistory[clean.lowercase()]?.aisle
        val t = Repo.io { Repo.dav.createTask(cal, clean, null, listOfNotNull(a, store?.name), qty?.ifBlank { null }) }
        groceries = groceries + t
        runCatching { house = Repo.updateHouse { it.recordGrocery(clean, a, LocalDateTime.now(), store?.name) } }
    }

    fun editGrocery(t: TaskItem, text: String, qty: String?, aisle: String?, store: org.rothweiler.homeboard.core.Store?) = act {
        val updated = Repo.io {
            Repo.dav.updateTask(t) { v ->
                v.setText("SUMMARY", text.trim())
                v.setText("DESCRIPTION", qty?.ifBlank { null })
                val keep = t.categories.filter { it !in AISLES && it != aisleOf(t) && house.storeByName(it) == null }
                setCategories(v, keep + listOfNotNull(aisle, store?.name))
            }
        }
        replaceIn(ListKind.GROCERY, updated)
        runCatching { house = Repo.updateHouse { it.recordGrocery(text, aisle, LocalDateTime.now(), store?.name) } }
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

    fun chooseList(kind: ListKind, cal: CalendarInfo) {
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

    fun deleteMed(m: Med) = act("Medication deleted") {
        house = Repo.updateHouse { h -> h.copy(meds = h.meds.filter { it.id != m.id }) }
        MedCheck.runInBackground(getApplication<Application>(), house)
    }

    fun logDose(d: Dose, state: DoseState?, minutes: Long = 10) = act(
        when (state) { DoseState.TAKEN -> "Marked as taken"; DoseState.SKIPPED -> "Skipped"; DoseState.SNOOZED -> "Snoozed $minutes min"; null -> null }
    ) {
        house = MedCheck.log(getApplication<Application>(), d.med.id, d.day, d.slot, state, minutes)
        now = LocalDateTime.now()
    }

    fun dosesToday(): List<Dose> = Doses.forDay(house, now.toLocalDate(), now)
    fun dueForThisDevice(): List<Dose> = Doses.due(house, now).filter { followsMed(it.med) }
    fun dueAll(): List<Dose> = Doses.due(house, now)

    /* ---------------------------------------------------------------- settings */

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
        calendars = emptyList(); todayEvents = emptyList(); monthEvents = emptyList(); weekEvents = emptyList()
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
}
