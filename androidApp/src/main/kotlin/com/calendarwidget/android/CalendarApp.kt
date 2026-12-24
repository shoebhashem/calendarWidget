package com.calendarwidget.android

import android.app.Application
import android.content.Context
import com.calendarwidget.android.data.AndroidDeviceCalendars
import com.calendarwidget.android.data.PrivateTextFile
import com.calendarwidget.android.sync.RefreshWorker
import com.calendarwidget.shared.CalendarCore
import com.calendarwidget.shared.backend.BackendConfig
import com.calendarwidget.shared.backend.createBackendClient
import com.calendarwidget.shared.data.LocalStore
import com.calendarwidget.shared.sharing.SupabaseSharingApi

open class CalendarApp : Application() {
    /** One instance for the app, the widget and background work, which share a process. */
    val core: CalendarCore by lazy {
        val supabase = createBackendClient {
            scheme = BackendConfig.REDIRECT_SCHEME
            host = BackendConfig.REDIRECT_HOST
        }
        CalendarCore(
            device = AndroidDeviceCalendars(this),
            store = LocalStore(PrivateTextFile(this, "calendar.json")),
            supabase = supabase,
            sharing = SupabaseSharingApi(supabase),
        )
    }

    override fun onCreate() {
        super.onCreate()
        RefreshWorker.scheduleAll(this)
    }
}

val Context.calendarCore: CalendarCore get() = (applicationContext as CalendarApp).core
