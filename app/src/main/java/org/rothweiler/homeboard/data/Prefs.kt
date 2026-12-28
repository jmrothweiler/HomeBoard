package org.rothweiler.homeboard.data

import android.content.Context
import android.os.Build

/** Per-device settings. Shared data lives in Nextcloud, not here. */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("homeboard", Context.MODE_PRIVATE)

    private fun str(k: String) = sp.getString(k, null)
    private fun put(k: String, v: String?) = sp.edit().apply { if (v == null) remove(k) else putString(k, v) }.apply()
    private fun set(k: String): Set<String>? = sp.getStringSet(k, null)?.toSet()
    private fun putSet(k: String, v: Set<String>?) = sp.edit().apply { if (v == null) remove(k) else putStringSet(k, v) }.apply()

    var server: String? get() = str("server"); set(v) = put("server", v)
    var login: String? get() = str("login"); set(v) = put("login", v)
    var appPassword: String? get() = str("appPassword"); set(v) = put("appPassword", v)
    val signedIn get() = !server.isNullOrBlank() && !login.isNullOrBlank() && !appPassword.isNullOrBlank()

    /** Calendar hrefs to show. Null means every calendar that holds events. */
    var visibleCalendars: Set<String>? get() = set("visibleCalendars"); set(v) = putSet("visibleCalendars", v)
    var todoList: String? get() = str("todoList"); set(v) = put("todoList", v)
    var groceryList: String? get() = str("groceryList"); set(v) = put("groceryList", v)
    var houseFolder: String get() = str("houseFolder") ?: "HomeBoard"; set(v) = put("houseFolder", v.trim('/').ifBlank { "HomeBoard" })

    /** Wall display: keeps the screen on, alerts for everyone, chimes, dims at night. */
    var wallMode: Boolean get() = sp.getBoolean("wallMode", false); set(v) = sp.edit().putBoolean("wallMode", v).apply()
    /** On a phone: whose medication reminders this device should show. */
    var remindMembers: Set<String> get() = set("remindMembers") ?: emptySet(); set(v) = putSet("remindMembers", v)
    var nightDim: Boolean get() = sp.getBoolean("nightDim", true); set(v) = sp.edit().putBoolean("nightDim", v).apply()
    var nightStart: String get() = str("nightStart") ?: "22:00"; set(v) = put("nightStart", v)
    var nightEnd: String get() = str("nightEnd") ?: "06:30"; set(v) = put("nightEnd", v)
    /** Wall display photo screensaver: random photos from a Nextcloud folder ("" = all files) after the screen is idle. */
    var photoSaver: Boolean get() = sp.getBoolean("photoSaver", false); set(v) = sp.edit().putBoolean("photoSaver", v).apply()
    var photoFolder: String? get() = str("photoFolder"); set(v) = put("photoFolder", v?.trim('/'))
    var photoSubfolders: Boolean get() = sp.getBoolean("photoSubfolders", true); set(v) = sp.edit().putBoolean("photoSubfolders", v).apply()
    var photoStartMin: Int get() = sp.getInt("photoStartMin", 3); set(v) = sp.edit().putInt("photoStartMin", v).apply()
    var photoEverySec: Int get() = sp.getInt("photoEverySec", 20); set(v) = sp.edit().putInt("photoEverySec", v).apply()
    var photoOverlay: Boolean get() = sp.getBoolean("photoOverlay", true); set(v) = sp.edit().putBoolean("photoOverlay", v).apply()
    /** "fill" crops to fill the screen; "whole" shows the whole photo on a blurred copy of itself. */
    var photoFit: String get() = str("photoFit") ?: "fill"; set(v) = put("photoFit", v)
    /** Calendar shows a week instead of a month (remembered per device). */
    var calendarWeek: Boolean get() = sp.getBoolean("calendarWeek", false); set(v) = sp.edit().putBoolean("calendarWeek", v).apply()
    /** Calendar view: "month", "week" or "day" (remembered per device; older versions only saved Week on or off). */
    var calendarView: String get() = str("calendarView") ?: if (calendarWeek) "week" else "month"; set(v) = put("calendarView", v)
    /** First day of the week (ISO: 1 = Monday … 7 = Sunday) for the month grid and for week views. */
    var monthFirstDay: Int get() = sp.getInt("monthFirstDay", 7); set(v) = sp.edit().putInt("monthFirstDay", v).apply()
    var weekFirstDay: Int get() = sp.getInt("weekFirstDay", 7); set(v) = sp.edit().putInt("weekFirstDay", v).apply()

    /**
     * Display size on this device: "large" (default), "medium" or "small". Up to 1.0.20 the sizes were a step bigger
     * and saved as "displaySize": that Medium is now Large, that Small is now Medium, and that Large is gone.
     */
    var displaySize: String
        get() = str("uiSize") ?: when (str("displaySize")) { "small" -> "medium"; else -> "large" }
        set(v) = put("uiSize", v)

    /** Nextcloud calendar that holds the dinner plan. */
    var mealsCalendar: String? get() = str("mealsCalendar"); set(v) = put("mealsCalendar", v)
    /** Weather card on the Today screen on this device: "full" (default) or "compact". */
    var weatherCard: String get() = str("weatherCard") ?: "full"; set(v) = put("weatherCard", v)
    /** This device's id for the Devices card in Settings (made the first time it checks in). */
    val deviceId: String get() = str("deviceId") ?: java.util.UUID.randomUUID().toString().also { put("deviceId", it) }
    var deviceName: String get() = str("deviceName") ?: (Build.MODEL ?: "Android"); set(v) = put("deviceName", v)

    fun signOut() {
        sp.edit().clear().apply()
    }
}
