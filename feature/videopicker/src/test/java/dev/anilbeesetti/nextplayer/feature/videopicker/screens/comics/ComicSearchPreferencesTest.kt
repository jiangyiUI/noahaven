package dev.anilbeesetti.nextplayer.feature.videopicker.screens.comics

import dev.anilbeesetti.nextplayer.core.model.ApplicationPreferences
import dev.anilbeesetti.nextplayer.core.model.ImageLayoutMode
import org.junit.Assert.assertEquals
import org.junit.Test

class ComicSearchPreferencesTest {

    @Test
    fun `comic search normalizes unsupported nine grid layout`() {
        val preferences = ApplicationPreferences(comicLayoutMode = ImageLayoutMode.NINE_GRID)

        val mapped = preferences.toComicPreferences()

        assertEquals(ImageLayoutMode.GRID, mapped.imageLayoutMode)
    }
}
