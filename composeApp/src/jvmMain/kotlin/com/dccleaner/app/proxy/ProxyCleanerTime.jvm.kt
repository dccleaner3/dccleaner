package com.dccleaner.app.proxy

import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal actual fun isoToEpochMillis(iso: String): Long = OffsetDateTime.parse(iso).toInstant().toEpochMilli()

internal actual fun ledgerTimestamp(iso: String): String = iso.toLocalTimestamp()

private val LEDGER_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm")

internal fun String.toLocalTimestamp(zone: ZoneId = ZoneId.systemDefault()): String =
    runCatching { OffsetDateTime.parse(this).atZoneSameInstant(zone).format(LEDGER_TIME_FORMAT) }.getOrDefault(this)
