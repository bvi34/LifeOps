package com.prep.app.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.prep.app.MainActivity
import com.prep.app.PrepApp
import com.prep.app.data.PrepPrefs
import com.prep.app.logic.PrepPlanner
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/**
 * The two notifications Prep can send, both off until switched on in its settings.
 *
 *  - **Evening** ("night before"): tomorrow's plan, one line per person, at the hour chosen — so the
 *    clothes and the bag can be laid out tonight. The plan it described is saved.
 *  - **Morning** ("forecast changed"): at the hour chosen, today's plan is made again from a fresh
 *    forecast and compared with what the evening said. Silent unless something somebody wears or
 *    carries changed — a morning notification that says "same as last night" is one people learn
 *    to swipe away, and then they swipe away the one that mattered too.
 *
 * Each is a one-time job that schedules its own next run, the pattern LifeOps' wellness check-ins
 * use, so changing the hour is a re-enqueue rather than a periodic job's drift.
 */
object PrepReminders {

    const val KIND_EVENING = "evening"
    const val KIND_MORNING = "morning"
    private const val KEY_KIND = "kind"
    private const val WORK_PREFIX = "prep_reminder_"
    private const val CHANNEL_ID = "prep_daily"
    private const val NOTIF_EVENING = 61001
    private const val NOTIF_MORNING = 61002

    /** Make WorkManager's queue match [settings]: enqueue what is on, cancel what is off. */
    fun sync(context: Context, settings: PrepPrefs.Reminders) {
        if (settings.eveningOn) schedule(context, KIND_EVENING, settings.eveningHour)
        else WorkManager.getInstance(context).cancelUniqueWork(WORK_PREFIX + KIND_EVENING)
        if (settings.morningOn) schedule(context, KIND_MORNING, settings.morningHour)
        else WorkManager.getInstance(context).cancelUniqueWork(WORK_PREFIX + KIND_MORNING)
    }

    internal fun schedule(context: Context, kind: String, hour: Int) {
        val now = ZonedDateTime.now()
        var next = now.withHour(hour.coerceIn(0, 23)).withMinute(0).withSecond(0).withNano(0)
        if (!next.isAfter(now)) next = next.plusDays(1)
        val request = OneTimeWorkRequestBuilder<PrepReminderWorker>()
            .setInitialDelay(next.toInstant().toEpochMilli() - System.currentTimeMillis(), TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(KEY_KIND to kind))
            .addTag("prep_reminder")
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK_PREFIX + kind, ExistingWorkPolicy.REPLACE, request)
    }

    internal fun kindOf(params: WorkerParameters): String = params.inputData.getString(KEY_KIND) ?: KIND_EVENING

    internal fun post(context: Context, id: Int, title: String, lines: List<String>) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Prep", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, id,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val style = NotificationCompat.InboxStyle().also { s -> lines.forEach { s.addLine(it) } }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(lines.firstOrNull().orEmpty())
            .setStyle(style)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        // Without the notification permission this is dropped by the platform, not thrown.
        runCatching { nm.notify(id, notification) }
    }

    internal const val EVENING_ID = NOTIF_EVENING
    internal const val MORNING_ID = NOTIF_MORNING
}

class PrepReminderWorker(
    private val context: Context,
    private val params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val prep = PrepApp.get(context)
        val kind = PrepReminders.kindOf(params)
        val settings = prep.prefs.reminders.value
        try {
            when (kind) {
                PrepReminders.KIND_EVENING -> if (settings.eveningOn) evening(prep)
                PrepReminders.KIND_MORNING -> if (settings.morningOn) morning(prep)
            }
        } finally {
            // Queue the next one whatever happened tonight; a failure is one missed evening.
            val hour = if (kind == PrepReminders.KIND_EVENING) settings.eveningHour else settings.morningHour
            val on = if (kind == PrepReminders.KIND_EVENING) settings.eveningOn else settings.morningOn
            if (on) PrepReminders.schedule(context, kind, hour)
        }
        return Result.success()
    }

    private suspend fun evening(prep: PrepApp) {
        prep.sources.refreshWeatherIfStale()
        val tomorrow = LocalDate.now().plusDays(1)
        val loaded = prep.sources.load(tomorrow)
        val plan = PrepPlanner.plan(loaded.input)
        if (plan.people.isEmpty() || plan.people.all { it.outfit == null }) return
        prep.prefs.saveEveningPlan(tomorrow.toString(), plan.people.associate { it.input.id to it.signature() })
        val lines = buildList {
            plan.alerts.firstOrNull()?.let { add("⚠ ${it.event}") }
            plan.people.forEach { add(PrepPlanner.oneLine(it)) }
            plan.people.filter { it.unwell != null }.forEach { add("${it.input.name} is unwell (${it.unwell!!.title}) — check before morning") }
            // Tonight's kitchen jobs: lunches to pack and anything to move from the freezer.
            runCatching { prep.sources.loadMeals(tomorrow, days = 1) }.getOrNull()?.let { meals ->
                meals.days.firstOrNull()?.lunches?.forEach { need ->
                    add("Pack ${need.eater.name}'s lunch" + (need.planned?.let { ": ${it.name}" } ?: " — nothing planned yet"))
                }
                meals.thaw[tomorrow]?.takeIf { it.isNotEmpty() }?.let { add("Thaw: " + it.joinToString(", ")) }
            }
        }
        PrepReminders.post(context, PrepReminders.EVENING_ID, "Lay out for tomorrow", lines)
    }

    private suspend fun morning(prep: PrepApp) {
        val today = LocalDate.now()
        val lastNight = prep.prefs.eveningPlanFor(today.toString()) ?: return
        // The whole point is a fresh forecast, so refresh regardless of the cache's age.
        prep.sources.refreshWeatherIfStale(force = true)
        val plan = PrepPlanner.plan(prep.sources.load(today).input.copy(notBefore = null))
        val changes = PrepPlanner.changes(lastNight, plan)
        if (changes.isEmpty()) return
        PrepReminders.post(context, PrepReminders.MORNING_ID, "Forecast changed overnight", changes)
    }
}
