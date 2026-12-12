package app.tiviate.core.match

/**
 * The country a playlist group's name starts with ("UK | SPORTS", "|DE| News", "[FR] Cinéma"), for Choose countries
 * (an imd-tv idea, 0.7.4). Two letters count, three only when they are a country's ("USA", not "VIP").
 */
object GroupCountry {
    private val PREFIX = Regex("""^\s*([A-Za-z]{2,3})\s*(?:[:|]|\s-\s)""")
    private val BRACKETED = Regex("""^\s*[|\[(]\s*([A-Za-z]{2,4})\s*[|\])]""")
    private val NOT_COUNTRIES = setOf("HD", "SD", "TV", "FM", "OK", "MY", "ON", "NO")
    private val THREE = setOf(
        "USA", "UAE", "KSA", "ARB", "ARA", "LAT", "POR", "ESP", "GER", "FRA", "ITA", "NED", "BEL", "SUI", "AUT", "POL",
        "TUR", "GRE", "IND", "PAK", "CAN", "AUS", "BRA", "MEX", "ARG", "RUS", "UKR", "ROM", "ROU", "SWE", "NOR", "DEN",
        "FIN", "IRL", "ISR", "IRN", "JPN", "KOR", "CHN", "AFR", "CZE", "SVK", "HUN", "BUL", "SRB", "CRO", "ALB", "EXYU",
    )

    private val regional = mapOf(
        "MKD" to "MK", "MAZEDONIEN" to "MK", "NORDMAZEDONIEN" to "MK", "MACEDONIA" to "MK", "МАКЕДОНИЈА" to "MK", "MAKEDONIJA" to "MK",
        "NORTH MACEDONIA" to "MK", "СЕВЕРНА МАКЕДОНИЈА" to "MK",
        "HRV" to "HR", "CRO" to "HR", "HRVATSKA" to "HR", "CROATIA" to "HR",
        "SRB" to "RS", "СРБИЈА" to "RS", "SRBIJA" to "RS", "SERBIA" to "RS",
        "BIH" to "BA", "BOSNA I HERCEGOVINA" to "BA", "BOSNA" to "BA",
        "MNE" to "ME", "CRNA GORA" to "ME", "ЦРНА ГОРА" to "ME",
        "SLO" to "SI", "SVN" to "SI", "SLOVENIJA" to "SI", "ALB" to "AL",
        "GER" to "DE", "DEU" to "DE", "DEUTSCHLAND" to "DE", "AUT" to "AT", "CHE" to "CH"
    )

    fun of(group: String): String? {
        val heading = group.trim().trimStart('|', '[', '(').substringBefore('|').substringBefore(':')
            .substringBefore(']').substringBefore(')').substringBefore(" - ").trim().uppercase()
        regional[heading]?.let { return it }
        if (heading in setOf("DE","CH","AT","RS","HR","MK","SI","ME","BA","AL")) return heading
        val code = (PREFIX.find(group) ?: BRACKETED.find(group))?.groupValues?.get(1)?.uppercase() ?: return null
        return when {
            code.length == 2 -> code.takeIf { it !in NOT_COUNTRIES }
            else -> code.takeIf { it in THREE }
        }
    }
}
