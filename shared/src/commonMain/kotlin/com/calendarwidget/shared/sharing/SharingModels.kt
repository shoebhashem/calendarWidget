package com.calendarwidget.shared.sharing

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

/** How much a connection is allowed to see of what you share with them. */
enum class ShareLevel { NONE, BUSY_FREE, FULL }

@Serializable
enum class ConnectionStatus {
    @SerialName("pending") PENDING,
    @SerialName("accepted") ACCEPTED,
}

/** Another user: either connected, or waiting for our answer to their request. */
@Serializable
data class Connection(
    val id: String,
    @SerialName("user_id") val userId: String,
    @SerialName("display_name") val displayName: String,
    val email: String? = null,
    val status: ConnectionStatus,
) {
    val name: String get() = displayName.ifBlank { email.orEmpty() }
}

/** Someone the user has blocked. Neither can send the other a request. */
@Serializable
data class BlockedPerson(
    @SerialName("user_id") val userId: String,
    @SerialName("display_name") val displayName: String,
    val email: String? = null,
) {
    val name: String get() = displayName.ifBlank { email.orEmpty() }
}

/** Why someone is reported. The backend knows them by [key]. */
enum class ReportReason(val key: String) {
    OFFENSIVE("offensive"),
    HARASSMENT("harassment"),
    SPAM("spam"),
    OTHER("other"),
}

@Serializable
enum class ShareKind {
    @SerialName("events") EVENTS,
    @SerialName("birthdays") BIRTHDAYS,
}

@Serializable
enum class ShareDetail {
    @SerialName("full") FULL,
    @SerialName("busy") BUSY,
}

/** Something the signed-in user shares with one connection. */
@Serializable
data class Share(
    val id: String,
    @SerialName("viewer_id") val viewerId: String,
    val kind: ShareKind,
    @SerialName("calendar_key") val calendarKey: String? = null,
    val detail: ShareDetail,
)

/** The uploaded copy of one event occurrence. */
data class UploadedEvent(
    val calendarKey: String,
    val calendarName: String,
    val externalId: String,
    val title: String,
    val location: String?,
    val startsAt: Instant,
    val endsAt: Instant,
    val allDay: Boolean,
)

data class StoredEvent(val id: String, val event: UploadedEvent)

@Serializable
data class SharedEvent(
    val id: String,
    @SerialName("owner_id") val ownerId: String,
    val title: String,
    val location: String? = null,
    @SerialName("starts_at") val startsAt: Instant,
    @SerialName("ends_at") val endsAt: Instant,
    @SerialName("all_day") val allDay: Boolean,
    @SerialName("busy_only") val busyOnly: Boolean,
)

@Serializable
data class SharedBirthday(
    val id: String,
    @SerialName("owner_id") val ownerId: String,
    val name: String,
    val month: Int,
    val day: Int,
    @SerialName("birth_year") val birthYear: Int? = null,
)

/** What connections share with the user, kept on the phone so the widget works offline. */
@Serializable
data class SharedData(
    val connections: List<Connection> = emptyList(),
    val events: List<SharedEvent> = emptyList(),
    val birthdays: List<SharedBirthday> = emptyList(),
) {
    fun nameOf(userId: String): String = connections.firstOrNull { it.userId == userId }?.name.orEmpty()
}
