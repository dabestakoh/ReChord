package com.music.bitchord

import com.music.bitchord.data.settings.AppSettings
import com.music.bitchord.data.settings.LibraryViewType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryViewTypePersistenceTest {

    @Test
    fun defaultsMatchUserDecision_libraryListAndArtistGrid() {
        assertEquals(LibraryViewType.LIST, AppSettings.libraryViewType.value)
        assertEquals(LibraryViewType.GRID, AppSettings.artistShelfViewType.value)
    }

    @Test
    fun shelfViewTypesRoundTripAndIgnoreInvalidEntries() {
        val map = mapOf(
            "Playlists" to LibraryViewType.GRID,
            "Albums" to LibraryViewType.LIST,
            "Artists" to LibraryViewType.GRID,
        )
        val raw = AppSettings.serializeLibraryShelfViewTypes(map)
        assertEquals(map, AppSettings.parseLibraryShelfViewTypes(raw))

        val withJunk = """{"Playlists":"GRID","Bad":"UNKNOWN","":"LIST"}"""
        assertEquals(
            mapOf("Playlists" to LibraryViewType.GRID),
            AppSettings.parseLibraryShelfViewTypes(withJunk),
        )
        assertTrue(AppSettings.parseLibraryShelfViewTypes(null).isEmpty())
        assertTrue(AppSettings.parseLibraryShelfViewTypes("not-json").isEmpty())
    }
}
