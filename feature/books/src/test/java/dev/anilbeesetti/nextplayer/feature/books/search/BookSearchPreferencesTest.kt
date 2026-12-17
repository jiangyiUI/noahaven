package dev.anilbeesetti.nextplayer.feature.books.search

import dev.anilbeesetti.nextplayer.core.model.ApplicationPreferences
import dev.anilbeesetti.nextplayer.core.model.ImageLayoutMode
import dev.anilbeesetti.nextplayer.feature.books.shelf.toBookPreferences
import dev.anilbeesetti.nextplayer.feature.books.shelf.toShelfPreferences
import org.junit.Assert.assertEquals
import org.junit.Test

class BookSearchPreferencesTest {

    @Test
    fun `shelf search uses shelf result layout instead of browse layout`() {
        val preferences = ApplicationPreferences(
            bookLayoutMode = ImageLayoutMode.LIST,
            shelfLayoutMode = ImageLayoutMode.NINE_GRID,
        )

        val searchPreferences = preferences.toShelfPreferences()

        assertEquals(ImageLayoutMode.NINE_GRID, searchPreferences.imageLayoutMode)
    }

    @Test
    fun `browse search keeps browse result layout`() {
        val preferences = ApplicationPreferences(
            bookLayoutMode = ImageLayoutMode.LIST,
            shelfLayoutMode = ImageLayoutMode.NINE_GRID,
        )

        assertEquals(ImageLayoutMode.LIST, preferences.toBookPreferences().imageLayoutMode)
    }
}
