package app.tiviate.ui.components

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.tiviate.data.db.ChannelEntity

/**
 * MojTv: channel logos for channels whose playlist and TV guide have none (or broken ones). The free
 * tv-logo/tv-logos collection (Serbia, Croatia, Slovenia, Albania, Germany, Austria, Switzerland, UK, international…)
 * is listed in assets/logos/index.txt; a channel's name is matched to a file name ("RS: RTS 1 HD" → rts1-rs.png)
 * and the picture comes from the jsDelivr CDN. Tried last, after the playlist's and the guide's own logos.
 *
 * TV-05c: tv-logos has no Bosnia, Montenegro, North Macedonia or Kosovo, and misses many Serbian and Croatian
 * channels. assets/logos/iptvorg.tsv adds the iptv-org database (public domain) for the Balkans and German-speaking
 * countries: names and alternative names with each channel's logo link. Its entries come after tv-logos' own.
 */
object OnlineLogos {
    private const val BASE = "https://cdn.jsdelivr.net/gh/tv-logo/tv-logos@main/"

    /** Name key → logo paths, best first (the country's own folder first, a square "-icon" version last). */
    var byKey by mutableStateOf<Map<String, List<String>>>(emptyMap())
        private set

    /** Settings → Appearance → "Find missing channel logos online". */
    @Volatile var enabled = true

    @Volatile private var started = false

    fun init(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        Thread {
            runCatching {
                val lines = app.assets.open("logos/index.txt").bufferedReader().use { r -> r.readLines() }.map { it.trim() }.filter { it.endsWith(".png") }
                val extra = runCatching { app.assets.open("logos/iptvorg.tsv").bufferedReader().use { r -> r.readLines() } }.getOrDefault(emptyList())
                byKey = build(lines, extra)
            }
        }.apply { isDaemon = true; name = "MojTv-logos" }.start()
    }

    fun build(lines: List<String>, extra: List<String> = emptyList()): Map<String, List<String>> {
        val map = LinkedHashMap<String, MutableList<String>>()
        for (iconPass in listOf(false, true)) {
            for (path in lines) {
                val (icon, keys) = fileKeys(path)
                if (icon != iconPass) continue
                for (k in keys) map.getOrPut(k) { mutableListOf() }.add(path)
            }
        }
        // "folder<TAB>link<TAB>name|other name": kept as countries/<folder>/|<link>, so the country hint still picks.
        for (line in extra) {
            if (line.startsWith("#")) continue
            val parts = line.split('\t')
            if (parts.size < 3 || !parts[1].startsWith("https://")) continue
            val entry = "countries/${parts[0]}/|${parts[1]}"
            for (name in parts[2].split('|')) for (k in channelKeys(name).take(2)) {
                val list = map.getOrPut(k) { mutableListOf() }
                if (entry !in list) list.add(entry)
            }
        }
        return map
    }

    private fun link(path: String): String = if (path.contains("/|")) path.substringAfter("/|") else BASE + path

    /** The logo link for [channel], or null when the collection has none. */
    fun find(channel: ChannelEntity, index: Map<String, List<String>> = byKey): String? = findAll(channel, index).firstOrNull()

    /** Up to two links for [channel], best first: a second source is tried when the first doesn't load (TV-05c). */
    fun findAll(channel: ChannelEntity, index: Map<String, List<String>> = byKey): List<String> {
        if (!enabled || index.isEmpty()) return emptyList()
        val names = listOfNotNull(channel.name, channel.tvgName).filter { it.isNotBlank() }
        val country = countryHint(listOfNotNull(channel.name, channel.tvgName, channel.groupName).joinToString(" "))
        for (name in names) {
            for (key in channelKeys(name)) {
                val paths = index[key] ?: continue
                val ordered = country?.let { c -> paths.sortedBy { !it.startsWith("countries/$c/") } } ?: paths
                // One from tv-logos and one from the database, when both have the channel.
                val firstOwn = ordered.firstOrNull { !it.contains("/|") }
                val firstDb = ordered.firstOrNull { it.contains("/|") }
                return listOfNotNull(ordered.first(), firstOwn, firstDb).distinct().take(2).map(::link)
            }
        }
        return emptyList()
    }

    private val QUALITY = setOf("hd", "fhd", "uhd", "sd", "4k", "hevc", "h265", "h264", "720p", "1080p", "50fps", "raw", "backup", "hq", "lq", "vip", "multi")
    private val COUNTRY_WORDS = setOf(
        "rs", "srb", "srbija", "hr", "cro", "hrvatska", "mk", "mkd", "makedonija", "ba", "bih", "si", "slo", "slovenija",
        "de", "ger", "at", "ch", "uk", "gb", "al", "me", "cg", "mne", "exyu", "yu", "balkan", "bosna", "crnagora", "ks", "kos", "rks",
    )
    private val ALIASES = mapOf("sk" to "sportklub", "ask" to "arenasport")
    private val COUNTRY_FOLDERS = listOf(
        setOf("rs", "srb", "srbija") to "serbia", setOf("hr", "cro", "hrvatska") to "croatia", setOf("si", "slo", "slovenija") to "slovenia",
        setOf("al", "alb") to "albania", setOf("de", "ger", "deutschland") to "germany", setOf("at", "austria") to "austria",
        setOf("ch", "swiss") to "switzerland", setOf("uk", "gb") to "united-kingdom",
        setOf("ba", "bih", "bosna") to "bosnia-and-herzegovina", setOf("me", "cg", "mne", "crnagora") to "montenegro",
        setOf("mk", "mkd", "makedonija") to "north-macedonia", setOf("ks", "kos", "rks", "kosovo") to "kosovo",
    )
    private val CYRILLIC = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'ђ' to "dj", 'ѓ' to "gj", 'е' to "e", 'ж' to "z", 'з' to "z",
        'ѕ' to "dz", 'и' to "i", 'ј' to "j", 'к' to "k", 'л' to "l", 'љ' to "lj", 'м' to "m", 'н' to "n", 'њ' to "nj", 'о' to "o",
        'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t", 'ћ' to "c", 'ќ' to "kj", 'у' to "u", 'ф' to "f", 'х' to "h", 'ц' to "c",
        'ч' to "c", 'џ' to "dz", 'ш' to "s",
    )
    private val BRACKETS = Regex("[(\\[{].*?[)\\]}]")
    private val PREFIX = Regex("^\\s*(\\|[^|]*\\||[a-z\\-]{2,6}\\s*[:|]+)\\s*")
    private val SPLIT = Regex("[^a-z0-9]+")

    private fun words(raw: String): List<String> {
        val latin = buildString { raw.lowercase().forEach { ch -> append(CYRILLIC[ch] ?: ch.toString()) } }
        val cleaned = PREFIX.replace(BRACKETS.replace(latin, " "), "")
        return cleaned.split(SPLIT).filter { it.isNotEmpty() }
    }

    /** "RS: RTS 1 HD" → [rts1hd, rts1]; also with and without "tv". */
    fun channelKeys(name: String): List<String> {
        var w = words(name).map { ALIASES[it] ?: it }
        while (w.isNotEmpty() && w.first() in COUNTRY_WORDS) w = w.drop(1)
        while (w.isNotEmpty() && w.last() in COUNTRY_WORDS) w = w.dropLast(1)
        val full = w.joinToString("")
        val bare = w.filter { it !in QUALITY }.joinToString("")
        val keys = listOf(full, bare, bare.removeSuffix("tv"), if (!bare.endsWith("tv")) bare + "tv" else "")
        return keys.filter { it.length >= 2 }.distinct()
    }

    /** countries/serbia/hd/rts-1-hd-rs.png → (false, [rts1hd, rts1]). */
    fun fileKeys(path: String): Pair<Boolean, List<String>> {
        var base = path.substringAfterLast('/').removeSuffix(".png")
        var icon = false
        if (base.endsWith("-icon")) { icon = true; base = base.removeSuffix("-icon") }
        base = base.replace(Regex("-[a-z]{2}$"), "")
        if (base.endsWith("-icon")) { icon = true; base = base.removeSuffix("-icon") }
        val w = base.split('-').filter { it.isNotEmpty() }
        val full = w.joinToString("")
        val bare = w.filter { it !in QUALITY }.joinToString("")
        return icon to listOf(full, bare).filter { it.isNotEmpty() }.distinct()
    }

    private fun countryHint(text: String): String? {
        val w = words(text).toSet()
        return COUNTRY_FOLDERS.firstOrNull { (codes, _) -> codes.any { it in w } }?.second
    }
}
