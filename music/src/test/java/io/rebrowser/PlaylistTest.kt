package io.rebrowser

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistTest {
    private val selection = listOf("n:4", "f:a", "n:2", "n:4", "n:3", "f:a")

    @Test fun mixedSourcesOnlyAddEligibleMissingTracksInOrder() {
        val existing = listOf("n:2")
        assertEquals(listOf("n:4", "n:3"), additions("saved", existing, selection))
        assertEquals(listOf("n:4", "n:3"), additions("cloud:12", existing, selection))
        assertEquals(listOf("f:a"), additions("local", emptyList(), selection))
        for (target in listOf("likes", "mine:road")) {
            val delta = additions(target, existing, selection)
            assertEquals(listOf("n:4", "f:a", "n:3"), delta)
            assertEquals(emptyList<String>(), additions(target, existing + delta, selection))
        }
    }

    @Test fun localTracksNeverTriggerCloudOrDownload() {
        for (target in listOf("saved", "cloud:2", "history", "sessions"))
            assertEquals(emptyList<String>(), additions(target, emptyList(), listOf("f:local", "s:0")))
        assertEquals(emptyList<String>(), additions("saved", listOf("n:3"), listOf("n:3", "n:3")))
        assertEquals(emptyList<String>(), additions("local", emptyList(), listOf("n:2")))
    }

    @Test fun translationIsAlignedByTimestampNotLineNumber() {
        val original = "[00:00.500]first\n[00:02]second\n[00:04]end"
        val translated = "[00:02.0]第二句\n[00:04]end"
        assertEquals(listOf("first", "second\n第二句", "end"), Lyrics(original, translated).verses().map { it.text })
        assertEquals(listOf("first", "second", "end"), Lyrics(original).verses().map { it.text })
    }
}
