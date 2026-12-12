#!/bin/bash
set -eu
cd "$(dirname "$0")"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
if [ -x "/Applications/Android Studio.app/Contents/jbr/Contents/Home/bin/java" ]; then
  export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
fi
if [ ! -f "$ANDROID_HOME/platforms/android-36/android.jar" ]; then
 echo "Android Studio benötigt die SDK Platform 36. Bitte im SDK Manager installieren."
 exit 1
fi
bash gradlew --no-daemon -PtvTest :core:test :app:assembleDebug
cp app/build/outputs/apk/debug/app-debug.apk MojTV-HD-Test.apk
open -R "$PWD/MojTV-HD-Test.apk"
