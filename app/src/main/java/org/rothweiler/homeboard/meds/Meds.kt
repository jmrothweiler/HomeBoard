package org.rothweiler.homeboard.meds

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.rothweiler.homeboard.R
import org.rothweiler.homeboard.core.Dose
import org.rothweiler.homeboard.core.DoseLog
import org.rothweiler.homeboard.core.DoseState
import org.rothweiler.homeboard.core.Doses
import org.rothweiler.homeboard.core.House
import org.rothweiler.homeboard.core.Med
import org.rothweiler.homeboard.data.Repo
import org.rothweiler.homeboard.ui.MainActivity
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.concurrent.TimeUnit

/** Which doses this device reminds about: everyone's on a wall display, chosen people on a phone. */
fun followsMed(m: Med): Boolean {
    val p = Repo.prefs
    if (p.wallMode) return true
    val who = p.remindMembers
    if (who.isEmpty()) return false
    return m.memberId == null || m.memberId in who
}

fun followedMembers(): Set<String>? = if (Repo.prefs.wallMode) null else Repo.prefs.remindMembers

private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
private val checkLock = Mutex()

object MedCheck {
    /** Refreshes from Nextcloud (or the cached copy when offline), updates notifications, sets the next alarm. */
    suspend fun run(ctx: Context, fresh: House? = null) = checkLock.withLock {
        if (!Repo.prefs.signedIn) return@withLock
        val house = fresh ?: runCatching { Repo.loadHouse() }.getOrElse { Repo.cachedHouse() }
        val now = LocalDateTime.now()
        val due = Doses.due(house, now).filter { followsMed(it.med) }
        Notifier.show(ctx, house, due)
        schedule(ctx, house, due.isNotEmpty())
    }

    fun runInBackground(ctx: Context, fresh: House? = null) {
        val app = ctx.applicationContext
        bgScope.launch { runCatching { run(app, fresh) } }
    }

    private const val REPEAT_MINUTES = 15L

    private fun schedule(ctx: Context, house: House, anyDue: Boolean) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(ctx, 0, Intent(ctx, MedAlarmReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val now = LocalDateTime.now()
        var next = Doses.nextChange(house, now, followedMembers())
        // While something is still due, remind again every 15 minutes (and pick up changes made elsewhere).
        if (anyDue) {
            val again = now.plusMinutes(REPEAT_MINUTES)
            if (next == null || again < next) next = again
        }
        if (next == null) { am.cancel(pi); return }
        val at = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        try {
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    /** Records Taken / Skipped / Snoozed in Nextcloud. */
    suspend fun log(ctx: Context, medId: String, day: LocalDate, slot: String, state: DoseState?, snoozeMinutes: Long = 10, at: LocalDateTime? = null): House {
        val now = LocalDateTime.now()
        val entry = state?.let {
            DoseLog(it, if (it == DoseState.TAKEN && at != null) at else now, Repo.prefs.deviceName, if (it == DoseState.SNOOZED) now.plusMinutes(snoozeMinutes) else null)
        }
        val h = Repo.updateHouse { it.withLog(medId, day, slot, entry) }
        run(ctx, h)
        return h
    }
}

object Notifier {
    const val CHANNEL = "meds"
    private const val TAG = "dose"

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val ch = NotificationChannel(CHANNEL, "Medication reminders", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Alerts when a medication dose is due"
            enableVibration(true)
            setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        }
        nm.createNotificationChannel(ch)
    }

    fun canNotify(ctx: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(ctx).areNotificationsEnabled()

    private val TIME = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)

    @SuppressLint("MissingPermission")
    fun show(ctx: Context, house: House, due: List<Dose>) {
        val nm = NotificationManagerCompat.from(ctx)
        val sys = ctx.getSystemService(NotificationManager::class.java)
        val wanted = due.map { it.key }.toSet()
        // Remove reminders that were handled (here or on another device).
        for (sb in sys.activeNotifications) if (sb.tag?.startsWith("$TAG:") == true && sb.tag.removePrefix("$TAG:") !in wanted) {
            nm.cancel(sb.tag, sb.id)
        }
        // A wall display that is showing HomeBoard already has the big on-screen alert.
        if (MainActivity.visible && Repo.prefs.wallMode) return
        if (!canNotify(ctx)) return
        val already = sys.activeNotifications.mapNotNull { it.tag }.toSet()
        for (d in due) {
            val who = house.member(d.med.memberId)?.name
            val title = listOfNotNull(who, d.med.name).joinToString(": ")
            val text = buildString {
                append(d.med.dose ?: "Dose")
                append(" · due ").append(d.at.toLocalTime().format(TIME))
                d.med.notes?.let { append(" · ").append(it) }
            }
            val b = NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle(title)
                .setContentText(text)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setOnlyAlertOnce(("$TAG:${d.key}") in already)
                .setOngoing(Repo.prefs.wallMode)
                .setAutoCancel(false)
                .setContentIntent(openApp(ctx, d.key.hashCode()))
                .addAction(0, "Taken", action(ctx, d, "taken"))
                .addAction(0, "Snooze 10 min", action(ctx, d, "snoozed"))
                .addAction(0, "Skip", action(ctx, d, "skipped"))
            if (Repo.prefs.wallMode) {
                b.setCategory(NotificationCompat.CATEGORY_ALARM)
                b.setFullScreenIntent(openApp(ctx, d.key.hashCode() + 1), true)
            }
            try { nm.notify("$TAG:${d.key}", 1, b.build()) } catch (_: SecurityException) { }
        }
    }

    fun cancel(ctx: Context, key: String) = NotificationManagerCompat.from(ctx).cancel("$TAG:$key", 1)

    private fun openApp(ctx: Context, code: Int): PendingIntent =
        PendingIntent.getActivity(ctx, code, Intent(ctx, MainActivity::class.java).putExtra("open", "meds")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun action(ctx: Context, d: Dose, what: String): PendingIntent {
        val i = Intent(ctx, MedActionReceiver::class.java)
            .setAction("org.rothweiler.homeboard.DOSE_$what")
            .putExtra("med", d.med.id).putExtra("day", d.day.toString()).putExtra("slot", d.slot).putExtra("what", what)
        return PendingIntent.getBroadcast(ctx, (d.key + what).hashCode(), i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    @SuppressLint("MissingPermission")
    fun showError(ctx: Context, key: String, message: String) {
        if (!canNotify(ctx)) return
        val b = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle("Couldn't save to Nextcloud")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$message Open HomeBoard to try again."))
            .setContentIntent(openApp(ctx, key.hashCode() + 2))
            .setAutoCancel(true)
        try { NotificationManagerCompat.from(ctx).notify("$TAG:$key", 1, b.build()) } catch (_: SecurityException) { }
    }
}

class MedAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Repo.init(ctx)
        val pending = goAsync()
        bgScope.launch {
            try { MedCheck.run(ctx.applicationContext) } catch (_: Exception) { } finally { pending.finish() }
        }
    }
}

class MedActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Repo.init(ctx)
        val med = intent.getStringExtra("med") ?: return
        val day = intent.getStringExtra("day")?.let { LocalDate.parse(it) } ?: return
        val slot = intent.getStringExtra("slot") ?: return
        val state = when (intent.getStringExtra("what")) {
            "taken" -> DoseState.TAKEN
            "skipped" -> DoseState.SKIPPED
            "snoozed" -> DoseState.SNOOZED
            else -> return
        }
        val key = House.logKey(med, day, slot)
        Notifier.cancel(ctx, key)
        val pending = goAsync()
        bgScope.launch {
            try {
                MedCheck.log(ctx.applicationContext, med, day, slot, state)
            } catch (e: Exception) {
                Notifier.showError(ctx.applicationContext, key, e.message ?: "Unknown error.")
            } finally { pending.finish() }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Repo.init(ctx)
        val pending = goAsync()
        bgScope.launch {
            try { MedCheck.run(ctx.applicationContext) } catch (_: Exception) { } finally { pending.finish() }
        }
    }
}

/** Hourly safety net: picks up schedule changes made on other devices and re-arms the alarm. */
class MedSyncWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        Repo.init(applicationContext)
        return try { MedCheck.run(applicationContext); Result.success() } catch (e: Exception) { Result.retry() }
    }

    companion object {
        fun schedule(ctx: Context) {
            val req = PeriodicWorkRequestBuilder<MedSyncWorker>(1, TimeUnit.HOURS).build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("med-sync", ExistingPeriodicWorkPolicy.KEEP, req)
        }
    }
}
