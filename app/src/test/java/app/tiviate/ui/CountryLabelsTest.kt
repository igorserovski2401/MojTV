package app.tiviate.ui

import app.tiviate.core.match.GroupCountry
import org.junit.Assert.assertEquals
import org.junit.Test

class CountryLabelsTest {
    @Test fun displayAndImport() {
        for (prefix in listOf("Mazedonien", "Nordmazedonien", "North Macedonia", "MKD", "MK")) {
            assertEquals("MK", GroupCountry.of("$prefix | Sport"))
        }
        assertEquals("Mazedonien", countryLabel("MK", "de-DE"))
        assertEquals("Македонија", countryLabel("MKD", "mk"))
        assertEquals("Mazedonien | Sport", groupLabel("Nordmazedonien | Sport", "de"))
        assertEquals("HRT | Sport", groupLabel("HRT | Sport", "de"))
    }
}
