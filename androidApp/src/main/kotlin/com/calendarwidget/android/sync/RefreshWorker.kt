package com.calendarwidget.android.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.calendarwidget.android.calendarCore
import com.calendarwidget.android.widget.UpcomingWidget
import com.calendarwidget.shared.calendar.nextChange
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.TimeZone
import java.time.Duration
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.toJavaDuration

/** Syncs sharing and redraws the widget, without the app being open. */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val trigger = inputData.getString(TRIGGER)
        if (trigger != TRIGGER_NEXT_CHANGE) syncQuietly()
        UpcomingWidget.refreshAll(applicationContext)
        when (trigger) {
            // This run is still the unique work, so replacing it would cancel ourselves.
            TRIGGER_NEXT_CHANGE -> scheduleNextChange(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
            else -> scheduleNextChange(applicationContext, ExistingWorkPolicy.REPLACE)
        }
        if (trigger == TRIGGER_CALENDAR) watchCalendar(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    /** Offline is normal here. The widget still shows the last synced dates, and the next run tries again. */
    private suspend fun syncQuietly() {
        try {
            applicationContext.calendarCore.syncSharing()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w("RefreshWorker", "Sharing sync failed, will retry on the next run", e)
        }
    }

    companion object {
        private const val TRIGGER = "trigger"
        private const val TRIGGER_PERIODIC = "periodic"
        private const val TRIGGER_CALENDAR = "calendar"
        private const val TRIGGER_NEXT_CHANGE = "next-change"

        fun scheduleAll(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                TRIGGER_PERIODIC,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<RefreshWorker>(Duration.ofHours(1))
                    .setInputData(workDataOf(TRIGGER to TRIGGER_PERIODIC))
                    .build(),
            )
            watchCalendar(context, ExistingWorkPolicy.KEEP)
        }

        /** Runs once after the phone's calendar changes, so it is queued again after each run. */
        private fun watchCalendar(context: Context, policy: ExistingWorkPolicy) {
            val constraints = Constraints.Builder()
                .addContentUriTrigger(CalendarContract.CONTENT_URI, true)
                .setTriggerContentUpdateDelay(Duration.ofSeconds(5))
                .setTriggerContentMaxDelay(Duration.ofMinutes(1))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                TRIGGER_CALENDAR,
                policy,
                OneTimeWorkRequestBuilder<RefreshWorker>()
                    .setConstraints(constraints)
                    .setInputData(workDataOf(TRIGGER to TRIGGER_CALENDAR))
                    .build(),
            )
        }

        /** Redraws the widget when an event ends or the day changes. */
        private suspend fun scheduleNextChange(context: Context, policy: ExistingWorkPolicy) {
            val now = Clock.System.now()
            val next = nextChange(context.calendarCore.upcoming(), now, TimeZone.currentSystemDefault())
            WorkManager.getInstance(context).enqueueUniqueWork(
                TRIGGER_NEXT_CHANGE,
                policy,
                OneTimeWorkRequestBuilder<RefreshWorker>()
                    .setInitialDelay((next - now).coerceAtLeast(1.minutes).toJavaDuration())
                    .setInputData(workDataOf(TRIGGER to TRIGGER_NEXT_CHANGE))
                    .build(),
            )
        }

        /** Syncs and redraws the widget as soon as the system allows. */
        fun redrawSoon(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "redraw",
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<RefreshWorker>().build(),
            )
        }
    }
}

class ClockChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_TIME_CHANGED || intent.action == Intent.ACTION_TIMEZONE_CHANGED) {
            RefreshWorker.redrawSoon(context)
        }
    }
}
