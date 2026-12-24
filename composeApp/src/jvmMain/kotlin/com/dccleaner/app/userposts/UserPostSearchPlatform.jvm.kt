package com.dccleaner.app.userposts

import kotlinx.datetime.toKotlinLocalDate
import com.dccleaner.app.ranking.GalleryRankingCrawler
import com.dccleaner.app.runtime.KeepAwake

internal actual fun userPostSearchSource(): UserPostSearchSource = UserPostSearchCrawler()
internal actual fun holdAwakeWhileSearching(): AutoCloseable = KeepAwake.hold()
internal actual fun isGalleryInput(input: String): Boolean = GalleryRankingCrawler.parseGalleryInput(input) != null
internal actual fun resultFilesReady(): Boolean = com.dccleaner.app.runtime.ResultFiles.dir != null

internal actual fun todayInKorea(): kotlinx.datetime.LocalDate = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).toKotlinLocalDate()
