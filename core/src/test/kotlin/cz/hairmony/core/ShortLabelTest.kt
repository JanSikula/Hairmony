package cz.hairmony.core

import kotlin.test.Test
import kotlin.test.assertEquals

class ShortLabelTest {
    @Test
    fun `jen barveni melir strih`() {
        assertEquals(
            "barvení, melír, střih",
            ShortLabel.of(listOf("dobarveni_odrostu", "melir_barevny", "myti", "strih", "foukana", RMS)),
        )
    }

    @Test
    fun `dobarveni melíru je melir`() {
        assertEquals("melír", ShortLabel.of(listOf("dobarveni_meliru", "myti", "foukana")))
    }

    @Test
    fun `foukana sama nema popis`() {
        assertEquals("", ShortLabel.of(listOf("myti", "foukana")))
    }
}
