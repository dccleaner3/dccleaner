package com.dccleaner.app.ranking

import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toJavaLocalDateTime
import java.time.format.DateTimeFormatter

internal fun LocalDateTime.format(f: DateTimeFormatter): String = toJavaLocalDateTime().format(f)
