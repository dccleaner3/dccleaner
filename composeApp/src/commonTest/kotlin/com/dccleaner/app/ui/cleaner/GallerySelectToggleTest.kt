package com.dccleaner.app.ui.cleaner

import kotlin.test.Test
import kotlin.test.assertEquals

class GallerySelectToggleTest {
    @Test fun addsOnlyMissingResultsAndKeepsOtherSelection() =
        assertEquals(listOf("x", "a", "b"), toggleGalleries(listOf("x", "a"), listOf("a", "b")))

    @Test fun clearsOnlyResultsWhenAllAreSelected() =
        assertEquals(listOf("x"), toggleGalleries(listOf("a", "x", "b"), listOf("a", "b")))
}
