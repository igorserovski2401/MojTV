package app.tiviate.ui

import app.tiviate.data.db.ChannelEntity
import app.tiviate.ui.components.OnlineLogos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** TV-05c: Balkan channels missing from tv-logos get their logo from the bundled iptv-org list. */
class OnlineLogosTest {
    private fun channel(name: String, group: String? = null) = ChannelEntity(
        playlistId = 1, stableKey = name, number = 1, name = name, groupName = group, logoUrl = null, streamUrl = "http://x/1",
        tvgId = null, tvgName = null, userAgent = null, referrer = null, epgRef = null, logoFallback = null,
        catchupDays = null, sortIndex = 1, syncStamp = 1,
    )

    private val own = listOf("countries/serbia/rts-1-rs.png", "countries/croatia/hrt-1-hr.png")
    private val extra = listOf(
        "# header",
        "north-macedonia\thttps://example.org/mrt1.png\tMRT 1|МРТ 1",
        "bosnia-and-herzegovina\thttps://example.org/bht1.png\tBHT 1",
        "montenegro\thttps://example.org/rtcg1.png\tTVCG 1|RTCG 1",
        "serbia\thttps://example.org/rts1-db.png\tRTS 1",
        "bosnia-and-herzegovina\thttps://example.org/arena-ba.png\tArena Sport 1",
        "croatia\thttps://example.org/arena-hr.png\tArena Sport 1",
    )
    private val index = OnlineLogos.build(own, extra)

    @Test fun macedonianChannelFoundInLatinAndCyrillic() {
        assertEquals("https://example.org/mrt1.png", OnlineLogos.find(channel("MK: MRT 1 HD"), index))
        assertEquals("https://example.org/mrt1.png", OnlineLogos.find(channel("МРТ 1"), index))
    }

    @Test fun bosnianAndMontenegrinChannelsFound() {
        assertEquals("https://example.org/bht1.png", OnlineLogos.find(channel("BIH | BHT 1 FHD"), index))
        assertEquals("https://example.org/rtcg1.png", OnlineLogos.find(channel("CG: RTCG 1"), index))
    }

    @Test fun tvLogosFirstThenTheDatabaseAsSecondTry() {
        val all = OnlineLogos.findAll(channel("RS: RTS 1 HD"), index)
        assertTrue(all.first().endsWith("countries/serbia/rts-1-rs.png"))
        assertEquals("https://example.org/rts1-db.png", all[1])
    }

    @Test fun countryOfTheGroupPicksTheVersion() {
        assertEquals("https://example.org/arena-hr.png", OnlineLogos.find(channel("Arena Sport 1", "HR | Sport"), index))
        assertEquals("https://example.org/arena-ba.png", OnlineLogos.find(channel("Arena Sport 1", "BIH Sport"), index))
    }

    @Test fun bundledListIsWellFormed() {
        val file = listOf("src/main/assets/logos/iptvorg.tsv", "app/src/main/assets/logos/iptvorg.tsv").map(::File).first { it.exists() }
        val rows = file.readLines().filter { !it.startsWith("#") && it.isNotBlank() }
        assertTrue(rows.size > 1000)
        rows.forEach { row ->
            val parts = row.split('\t')
            assertEquals(row, 3, parts.size)
            assertTrue(row, parts[1].startsWith("https://"))
        }
        val built = OnlineLogos.build(emptyList(), file.readLines())
        assertTrue(OnlineLogos.find(channel("MRT 1"), built) != null)
    }
}
