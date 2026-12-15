package com.dccleaner.app.userposts

import com.dccleaner.app.ranking.GalleryRankingCrawler
import com.dccleaner.app.runtime.KeepAwake

internal actual fun userPostSearchSource(): UserPostSearchSource = UserPostSearchCrawler()
internal actual fun holdAwakeWhileSearching(): AutoCloseable = KeepAwake.hold()
internal actual fun isGalleryInput(input: String): Boolean = GalleryRankingCrawler.parseGalleryInput(input) != null
internal actual fun resultFilesReady(): Boolean = com.dccleaner.app.runtime.ResultFiles.dir != null
