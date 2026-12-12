#!/bin/bash
set -eu
cd "$(dirname "$0")"
adb="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb"
if [[ ! -x "$adb" ]]; then adb=$(command -v adb) || { echo "Android SDK Platform-Tools fehlen."; exit 1; }; fi
"$adb" devices
read -r -p "Seriennummer eines bereits verbundenen Chromecast aus der Liste: " id
[[ -n "$id" ]] || exit 1
mkdir -p Bildschirmbilder
while read -r -p "MojTV auf dem Fernseher öffnen. Enter für ein Bild, q für Ende: " a && [[ $a != q ]]; do
  file="Bildschirmbilder/MojTV-$(date +%Y%m%d-%H%M%S)-$$-$RANDOM.png"
  "$adb" -s "$id" exec-out screencap -p > "$file"
  file "$file" | grep 'PNG image data' || { echo "Ungültige Aufnahme"; exit 1; }
done
