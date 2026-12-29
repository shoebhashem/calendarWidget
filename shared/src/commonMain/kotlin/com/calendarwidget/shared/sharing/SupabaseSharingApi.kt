package com.calendarwidget.shared.sharing

import com.calendarwidget.shared.model.Birthday
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

/** The API returns at most this many rows per request. */
private const val PAGE_SIZE = 1000

/** Ids go into the URL when deleting, so keep each request short. */
private const val DELETE_BATCH = 100
private const val UPSERT_BATCH = 500

class SupabaseSharingApi(private val client: SupabaseClient) : SharingApi {
    private val db get() = client.postgrest

    override suspend fun ensureProfile() {
        db.rpc("ensure_profile")
    }

    override suspend fun displayName(userId: String): String =
        db.from("profiles").select(Columns.list("display_name")) {
            filter { eq("id", userId) }
        }.decodeSingleOrNull<ProfileName>()?.displayName.orEmpty()

    override suspend fun setDisplayName(userId: String, name: String) {
        db.from("profiles").update(ProfileName(name)) { filter { eq("id", userId) } }
    }

    override suspend fun connections(): List<Connection> =
        db.rpc("get_connections").decodeList()

    override suspend fun requestConnection(email: String) {
        db.rpc("request_connection", buildJsonObject { put("target_email", email) })
    }

    override suspend fun acceptConnection(connectionId: String) {
        db.rpc("accept_connection", buildJsonObject { put("connection_id", connectionId) })
    }

    override suspend fun removeConnection(connectionId: String) {
        db.from("connections").delete { filter { eq("id", connectionId) } }
    }

    override suspend fun block(userId: String, reason: ReportReason?, note: String) {
        db.rpc(
            "block_user",
            buildJsonObject {
                put("target", userId)
                if (reason != null) {
                    put("report_reason", reason.key)
                    put("report_note", note)
                }
            },
        )
    }

    override suspend fun unblock(userId: String) {
        db.rpc("unblock_user", buildJsonObject { put("target", userId) })
    }

    override suspend fun blocked(): List<BlockedPerson> = db.rpc("get_blocked").decodeList()

    override suspend fun ownShares(userId: String): List<Share> =
        db.from("shares").select(Columns.list("id", "viewer_id", "kind", "calendar_key", "detail")) {
            filter { eq("owner_id", userId) }
        }.decodeList()

    override suspend fun addShare(
        userId: String,
        viewerId: String,
        kind: ShareKind,
        calendarKey: String?,
        detail: ShareDetail,
    ) {
        db.from("shares").insert(NewShare(userId, viewerId, kind, calendarKey, detail))
    }

    override suspend fun updateShare(shareId: String, detail: ShareDetail) {
        db.from("shares").update(ShareDetailUpdate(detail)) { filter { eq("id", shareId) } }
    }

    override suspend fun removeShare(shareId: String) {
        db.from("shares").delete { filter { eq("id", shareId) } }
    }

    override suspend fun ownEvents(userId: String): List<StoredEvent> = allPages { from, to ->
        db.from("events").select(
            Columns.list(
                "id", "calendar_key", "calendar_name", "external_id",
                "title", "location", "starts_at", "ends_at", "all_day",
            ),
        ) {
            filter { eq("owner_id", userId) }
            order("id", Order.ASCENDING)
            range(from, to)
        }.decodeList<EventRow>()
    }.map { row ->
        StoredEvent(
            row.id,
            UploadedEvent(
                row.calendarKey, row.calendarName, row.externalId,
                row.title, row.location, row.startsAt, row.endsAt, row.allDay,
            ),
        )
    }

    override suspend fun upsertEvents(userId: String, events: List<UploadedEvent>) {
        events.chunked(UPSERT_BATCH).forEach { batch ->
            db.from("events").upsert(batch.map { it.toRow(userId) }) {
                onConflict = "owner_id,calendar_key,external_id"
            }
        }
    }

    override suspend fun deleteEvents(ids: List<String>) = deleteByIds("events", ids)

    override suspend fun ownBirthdays(userId: String): List<Birthday> = allPages { from, to ->
        db.from("birthdays").select(Columns.list("id", "name", "month", "day", "birth_year")) {
            filter { eq("owner_id", userId) }
            order("id", Order.ASCENDING)
            range(from, to)
        }.decodeList<BirthdayRow>()
    }.map { Birthday(it.id, it.name, it.month, it.day, it.birthYear) }

    override suspend fun upsertBirthdays(userId: String, birthdays: List<Birthday>) {
        birthdays.chunked(UPSERT_BATCH).forEach { batch ->
            db.from("birthdays").upsert(
                batch.map { NewBirthdayRow(it.id, userId, it.name, it.month, it.day, it.birthYear) },
            ) { onConflict = "id" }
        }
    }

    override suspend fun deleteBirthdays(ids: List<String>) = deleteByIds("birthdays", ids)

    override suspend fun sharedEvents(from: Instant, to: Instant): List<SharedEvent> = allPages { first, last ->
        db.rpc(
            "get_shared_events",
            buildJsonObject {
                put("from_ts", from.toString())
                put("to_ts", to.toString())
            },
        ) {
            order("id", Order.ASCENDING)
            range(first, last)
        }.decodeList()
    }

    override suspend fun sharedBirthdays(): List<SharedBirthday> = allPages { from, to ->
        db.rpc("get_shared_birthdays") {
            order("id", Order.ASCENDING)
            range(from, to)
        }.decodeList()
    }

    override suspend fun deleteAccount() {
        db.rpc("delete_my_account")
    }

    private suspend fun deleteByIds(table: String, ids: List<String>) {
        ids.chunked(DELETE_BATCH).forEach { batch ->
            db.from(table).delete { filter { isIn("id", batch) } }
        }
    }

    private suspend fun <T> allPages(load: suspend (from: Long, to: Long) -> List<T>): List<T> {
        val all = mutableListOf<T>()
        while (true) {
            val page = load(all.size.toLong(), all.size.toLong() + PAGE_SIZE - 1)
            all += page
            if (page.size < PAGE_SIZE) return all
        }
    }
}

@Serializable
private data class ProfileName(@SerialName("display_name") val displayName: String)

@Serializable
private data class NewShare(
    @SerialName("owner_id") val ownerId: String,
    @SerialName("viewer_id") val viewerId: String,
    val kind: ShareKind,
    @SerialName("calendar_key") val calendarKey: String?,
    val detail: ShareDetail,
)

@Serializable
private data class ShareDetailUpdate(val detail: ShareDetail)

@Serializable
private data class EventRow(
    val id: String,
    @SerialName("calendar_key") val calendarKey: String,
    @SerialName("calendar_name") val calendarName: String,
    @SerialName("external_id") val externalId: String,
    val title: String,
    val location: String? = null,
    @SerialName("starts_at") val startsAt: Instant,
    @SerialName("ends_at") val endsAt: Instant,
    @SerialName("all_day") val allDay: Boolean,
)

@Serializable
private data class NewEventRow(
    @SerialName("owner_id") val ownerId: String,
    @SerialName("calendar_key") val calendarKey: String,
    @SerialName("calendar_name") val calendarName: String,
    @SerialName("external_id") val externalId: String,
    val title: String,
    val location: String?,
    @SerialName("starts_at") val startsAt: Instant,
    @SerialName("ends_at") val endsAt: Instant,
    @SerialName("all_day") val allDay: Boolean,
)

private fun UploadedEvent.toRow(ownerId: String) = NewEventRow(
    ownerId, calendarKey, calendarName, externalId, title, location, startsAt, endsAt, allDay,
)

@Serializable
private data class BirthdayRow(
    val id: String,
    val name: String,
    val month: Int,
    val day: Int,
    @SerialName("birth_year") val birthYear: Int? = null,
)

@Serializable
private data class NewBirthdayRow(
    val id: String,
    @SerialName("owner_id") val ownerId: String,
    val name: String,
    val month: Int,
    val day: Int,
    @SerialName("birth_year") val birthYear: Int?,
)
