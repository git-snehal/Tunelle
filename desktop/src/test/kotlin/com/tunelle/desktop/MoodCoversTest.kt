package com.tunelle.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoodCoversTest {
    @Test fun moodsSharingAPlaylistTakeDifferentCovers() {
        assertEquals("b", MoodCovers.pick(listOf("a", "b"), setOf("a")))
        assertEquals("a", MoodCovers.pick(listOf("a"), setOf("a")))
        assertNull(MoodCovers.pick(emptyList(), emptySet()))
    }

    @Test fun chillAndFocusNoLongerShareAColour() =
        assertNotEquals(MoodCovers.colour("Chill"), MoodCovers.colour("Focus"))
}
