package com.calendarwidget.shared.sharing

import com.calendarwidget.shared.model.Birthday
import kotlin.time.Instant

/** Backend operations for the signed-in user. */
interface SharingApi {
    suspend fun ensureProfile()
    suspend fun displayName(userId: String): String
    suspend fun setDisplayName(userId: String, name: String)

    suspend fun connections(): List<Connection>
    suspend fun requestConnection(email: String)
    suspend fun acceptConnection(connectionId: String)

    /** Also declines a request. Removes everything shared in both directions. */
    suspend fun removeConnection(connectionId: String)

    /**
     * Removes the connection or request and stops new ones. With a [reason] the person is also
     * reported to the developer. They aren't told about either.
     */
    suspend fun block(userId: String, reason: ReportReason?, note: String)
    suspend fun unblock(userId: String)
    suspend fun blocked(): List<BlockedPerson>

    suspend fun ownShares(userId: String): List<Share>
    suspend fun addShare(userId: String, viewerId: String, kind: ShareKind, calendarKey: String?, detail: ShareDetail)
    suspend fun updateShare(shareId: String, detail: ShareDetail)
    suspend fun removeShare(shareId: String)

    suspend fun ownEvents(userId: String): List<StoredEvent>
    suspend fun upsertEvents(userId: String, events: List<UploadedEvent>)
    suspend fun deleteEvents(ids: List<String>)

    suspend fun ownBirthdays(userId: String): List<Birthday>
    suspend fun upsertBirthdays(userId: String, birthdays: List<Birthday>)
    suspend fun deleteBirthdays(ids: List<String>)

    suspend fun sharedEvents(from: Instant, to: Instant): List<SharedEvent>
    suspend fun sharedBirthdays(): List<SharedBirthday>

    suspend fun deleteAccount()
}
