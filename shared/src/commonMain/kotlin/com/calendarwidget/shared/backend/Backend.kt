package com.calendarwidget.shared.backend

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.AuthConfig
import io.github.jan.supabase.auth.FlowType
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.serializer.KotlinXSerializer
import kotlinx.serialization.json.Json

/**
 * The calendar backend lives in the `calendar` schema of a Supabase project
 * shared with other apps. The publishable key is safe to ship in the app:
 * row level security decides what each user can read and write.
 */
object BackendConfig {
    const val URL = "https://udqkjkwwwfcfofnvuibc.supabase.co"
    const val PUBLISHABLE_KEY = "sb_publishable_uGSXPBpAQcpTNZzC-J1iWA_x4SFxlle"
    const val SCHEMA = "calendar"

    /** Sign-in returns to `calendarwidget://auth`, which must be in Supabase's redirect URLs. */
    const val REDIRECT_SCHEME = "calendarwidget"
    const val REDIRECT_HOST = "auth"
}

/** Ignores columns the app doesn't use, so the backend can add some without breaking old versions. */
internal val backendJson = Json { ignoreUnknownKeys = true }

fun createBackendClient(
    url: String = BackendConfig.URL,
    key: String = BackendConfig.PUBLISHABLE_KEY,
    authConfig: AuthConfig.() -> Unit = {},
): SupabaseClient = createSupabaseClient(supabaseUrl = url, supabaseKey = key) {
    defaultSerializer = KotlinXSerializer(backendJson)
    install(Auth) {
        flowType = FlowType.PKCE
        authConfig()
    }
    install(Postgrest) {
        // Every table and rpc() call goes to the calendar schema, never public.
        defaultSchema = BackendConfig.SCHEMA
    }
}
