package com.calendarwidget.android.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import kotlin.time.Duration.Companion.minutes

private val RETURN_AFTER = 1.minutes

/**
 * Brings the widget's timeline back to now, some time after the last tap on its arrows.
 * The alarm doesn't wake the phone: what comes due while it sleeps runs once it wakes up.
 */
class ReturnToNow : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = inBackground { UpcomingWidget.returnToNow(context) }

    companion object {
        /** Replaces the alarm that was set before. */
        fun schedule(context: Context) {
            val at = SystemClock.elapsedRealtime() + RETURN_AFTER.inWholeMilliseconds
            context.getSystemService(AlarmManager::class.java).set(AlarmManager.ELAPSED_REALTIME, at, alarm(context))
        }

        fun cancel(context: Context) = context.getSystemService(AlarmManager::class.java).cancel(alarm(context))

        private fun alarm(context: Context) =
            PendingIntent.getBroadcast(context, 0, Intent(context, ReturnToNow::class.java), PendingIntent.FLAG_IMMUTABLE)
    }
}
