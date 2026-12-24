package com.calendarwidget.shared.backend

import io.github.jan.supabase.auth.MemoryCodeVerifierCache
import io.github.jan.supabase.auth.MemorySessionManager
import io.github.jan.supabase.postgrest.postgrest
import kotlin.test.Test
import kotlin.test.assertEquals

class BackendTest {
    @Test
    fun postgrestUsesCalendarSchema() {
        val client = createBackendClient {
            // The JVM test host has no Android lifecycle, and no storage for sessions.
            enableLifecycleCallbacks = false
            sessionManager = MemorySessionManager()
            codeVerifierCache = MemoryCodeVerifierCache()
        }
        assertEquals("calendar", client.postgrest.config.defaultSchema)
    }
}
