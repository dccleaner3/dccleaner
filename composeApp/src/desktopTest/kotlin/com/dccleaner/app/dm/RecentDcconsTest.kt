package com.dccleaner.app.dm

import kotlin.test.*

class RecentDcconsTest {
    private fun sent(path: String?, at: Long, mine: Boolean = true) = DmMessage("$at", mine, "디시콘", at, dccon = path)

    @Test fun myDcconsFromEveryChatNewestFirstWithoutRepeats() {
        val chats = listOf(
            DmChat("bob", messages = listOf(sent("a", 1), sent("b", 2), sent(null, 7), sent("a", 5))),
            DmChat("carol", messages = listOf(sent("c", 3), sent("받은콘", 6, mine = false), sent("없어진콘", 8))))
        assertEquals(listOf("a", "c", "b"), recentDccons(chats, listOf(DmDcconPack("1", listOf("a", "b")), DmDcconPack("2", listOf("c", "받은콘")))))
    }

    @Test fun onlyFortyAreKept() {
        val paths = (1..50).map { "p$it" }
        assertEquals(paths.reversed().take(40), recentDccons(listOf(DmChat("bob", messages = paths.mapIndexed { i, p -> sent(p, i.toLong()) })), listOf(DmDcconPack("1", paths))))
    }

    @Test fun dcconsUsedOnTheSiteFollowTheOnesSentHere() {
        val chats = listOf(DmChat("bob", messages = listOf(sent("a", 1))))
        assertEquals(listOf("a", "c", "b"), recentDccons(chats, listOf(DmDcconPack("1", listOf("a", "b", "c"))), listOf("c", "a", "없는콘", "b")))
    }
}
