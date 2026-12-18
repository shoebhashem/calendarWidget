package com.calendarwidget.shared.backend

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.AuthConfig
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest

/**
 * The calendar backend lives in the `calendar` schema of a Supabase project
 * shared with other apps. The publishable key is safe to ship in the app:
 * row level security decides what each user can read and write.
 */
object BackendConfig {
    const val URL = "https://udqkjkwwwfcfofnvuibc.supabase.co"
    const val PUBLISHABLE_KEY = "sb_publishable_uGSXPBpAQcpTNZzC-J1iWA_x4SFxlle"
    const val SCHEMA = "calendar"
}

fun createBackendClient(
    url: String = BackendConfig.URL,
    key: String = BackendConfig.PUBLISHABLE_KEY,
    authConfig: AuthConfig.() -> Unit = {},
): SupabaseClient = createSupabaseClient(supabaseUrl = url, supabaseKey = key) {
    install(Auth, authConfig)
    install(Postgrest) {
        // Every table and rpc() call goes to the calendar schema, never public.
        defaultSchema = BackendConfig.SCHEMA
    }
}
