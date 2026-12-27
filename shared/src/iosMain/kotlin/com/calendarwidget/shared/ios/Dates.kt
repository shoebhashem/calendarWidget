package com.calendarwidget.shared.ios

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import platform.Foundation.NSDate
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.timeIntervalSince1970
import kotlin.math.roundToLong
import kotlin.time.Instant

internal fun NSDate.toInstant(): Instant = Instant.fromEpochMilliseconds((timeIntervalSince1970 * 1000).roundToLong())
internal fun Instant.toNSDate(): NSDate = NSDate.dateWithTimeIntervalSince1970(toEpochMilliseconds() / 1000.0)

internal fun NSDate.toLocal(zone: TimeZone = TimeZone.currentSystemDefault()): LocalDateTime = toInstant().toLocalDateTime(zone)
internal fun LocalDate.toNSDate(zone: TimeZone = TimeZone.currentSystemDefault()): NSDate = atStartOfDayIn(zone).toNSDate()
internal fun LocalDate.at(time: LocalTime, zone: TimeZone = TimeZone.currentSystemDefault()): NSDate =
    LocalDateTime(this, time).toInstant(zone).toNSDate()
