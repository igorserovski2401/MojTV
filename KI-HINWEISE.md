# MojTv – Hinweise für die Weiterarbeit (für Menschen und KIs)

MojTv ist ein IPTV-Player für Android TV. Er basiert auf **Tiviate** (https://github.com/Amitk2108/tiviate, GPL-3.0)
und bleibt GPL-3.0. Sprache: Kotlin, Jetpack Compose + Compose for TV (tv-material 1.1.0), Media3/ExoPlayer 1.11.1,
Room, WorkManager. Gradle 8.14.3, JDK 17, compileSdk 36, minSdk 24.

## Status – wichtig
- **Der Code wurde noch nie kompiliert.** In der Umgebung, in der die Änderungen entstanden sind, gab es kein
  Android-SDK und keinen Zugriff auf Google-Maven. Der erste Build wird wahrscheinlich ein paar kleine Fehler zeigen
  (Imports, Typen). Bitte zuerst bauen und diese beheben.
- Bauen: `./gradlew :app:assembleRelease` (ohne keystore.properties wird mit dem Debug-Schlüssel signiert).
  Alternativ übernimmt `.github/workflows/build-apk.yml` den Build auf GitHub Actions und veröffentlicht
  `MojTv.apk` als Release.
- Unit-Tests (app/src/test) prüfen teils noch Tiviate-Standardwerte (z. B. liveRewind=false, Akzent Cyan, Texte mit
  "Tiviate"). Sie laufen beim assembleRelease nicht mit; bei Bedarf anpassen.

## Was gegenüber Tiviate geändert wurde
Alle Änderungen stehen zusätzlich als Diff in `MojTv-Aenderungen.patch` (neben diesem ZIP).

1. **Name und Marke**: App-Name „MojTv“, applicationId `de.serovski.mojtv`, eigenes Symbol/Banner (res/mipmap-*,
   drawable-xhdpi/banner.png), Texte „Tiviate“ → „MojTv“ in Kotlin-Strings und allen i18n-JSONs.
   `SELF_UPDATE` = false (kein Update-Check gegen Tiviate-Releases). `AppName.kt`: Tiviate-Backups bleiben einspielbar.
2. **Zurückspulen ab Werk** (`data/Settings.kt`): liveRewind = true, liveRewindMinutes = 120,
   neu `liveSeekKeys` = true (Links/Rechts spult im Live-TV), okOpensChannelList = true.
3. **Scrub-Modus / Spulen mit Bild** (`ui/player/ScrubOverlay.kt`, `ui/player/PlayerScreen.kt`):
   Links/Rechts (und die Spultasten der Fernbedienung) halten das Bild an, jeder Schritt sucht das genaue Bild
   (`ExoPlayer.setScrubbingModeEnabled`, neu in `PlaybackEngine.setScrubbing` / `Media3Engine`).
   Schritte 10 s → 30 s → 1 min → 5 min beim Halten. OK = ab hier abspielen, Zurück = abbrechen,
   2,5 s ohne Taste = abspielen. Hinweis-Toast einmal pro App-Start.
4. **Sprachen** (`ui/I18n.kt`, `assets/i18n/`): neu `mk.json` (Mazedonisch, ~1.000 Texte von einer KI übersetzt –
   Muttersprachler sollte prüfen) und `sr-Latn.json` (Serbisch Latein, automatisch aus `sr.json` transliteriert).
   `tagFor`: sr mit Script Latn (oder Land ME), bs, cnr, sh → sr-Latn.
5. **Automatische Senderlogos** (`ui/components/OnlineLogos.kt`, `assets/logos/index.txt`): Fehlt ein Logo in
   Playlist und EPG (oder ist es kaputt), wird nach Namen in der freien Sammlung github.com/tv-logo/tv-logos
   gesucht (Serbien, Kroatien, Slowenien, Albanien, DACH, UK, international …) und über jsDelivr geladen.
   Einstellung „Find missing channel logos online“ (Darstellung), Standard an.
6. **Liquid-Glass-Design** (`ui/theme/Glass.kt` = zentrales Designsystem):
   - `Modifier.glass()` (getönter Körper + Lichtverlauf + Lichtkante), `Modifier.glassEnter()` (einheitlicher Auftritt),
     `Glass.spring()` (Signatur-Feder), `Glass.follow()`.
   - `ui/components/Focus.kt` (FocusSurface, das zentrale fokussierbare Element): Glas-Rand, tvOS-Anheben mit Schatten,
     einmaliger Lichtreflex beim Fokussieren.
   - `ui/theme/Tokens.kt`: violette Glas-Töne, größere Radien, Fokus-Skalierung 1.06, Animationen über `Glass.spring()`.
   - `ui/player/OptionsPanel.kt`: Optionen als Glas-Dock mit Vergrößerung (fokussierte Kachel 1.18×, Nachbarn 1.07×).
   - `ui/player/ZapBanner.kt`, `ChannelPanel.kt`, `StatusOverlays.kt`: schwebende Glasflächen; Hinweise (Toast) als
     „Insel“ oben, die sich aus einer kleinen Kapsel auffaltet.
   - Echter Weichzeichner hinter dem Glas ist auf Android TV nicht möglich (Video läuft in einer SurfaceView).
7. **Farben**: Akzent Magenta (#E6007E), Lila (#6A2BE8), dunkles Violett als Hintergrund.

## Gewünschte Bedienung (vom Besitzer)
- So einfach wie möglich, Apple-artig: OK wählt, Zurück geht immer einen Schritt zurück, Links/Rechts spult,
  Runter öffnet die Optionen.
- Stil angelehnt an MOVE (mts) – aber ohne deren Namen, Logos oder Grafiken zu verwenden.
