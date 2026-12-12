package app.tiviate.ui

import java.util.Locale

internal fun countryLabel(code: String, language: String): String {
    val locale = Locale.forLanguageTag(language)
    if (code.uppercase(Locale.ROOT) in setOf("MK", "MKD")) return when (locale.language) {
        "de" -> "Mazedonien"
        "mk" -> "Македонија"
        "sr" -> if (locale.script == "Latn") "Makedonija" else "Македонија"
        "hr", "bs", "sl" -> "Makedonija"
        else -> "Macedonia"
    }
    return if (code.length == 2) Locale("", code).getDisplayCountry(locale).ifBlank { code } else code
}

private val longName = Regex("""(?i)\b(nordmazedonien|north macedonia|северна македонија|sjeverna makedonija|severna makedonija)\b""")

// Preserve raw group keys for playlist matching, parental controls and favourites.
internal fun groupLabel(name: String, language: String = I18n.current) =
    longName.replace(name) { countryLabel("MK", language) }
