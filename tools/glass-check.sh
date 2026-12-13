set -eu
mkdir -p shots
adb shell wm density 320
adb shell wm size 1080x1920
adb install -t app/build/outputs/apk/debug/app-debug.apk
adb install -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -e class app.tiviate.GlassShots de.serovski.mojtv.glasstest.test/app.tiviate.TiviateTestRunner | tee shots/result.txt
adb pull /sdcard/Android/data/de.serovski.mojtv.glasstest/files/MojTV-Glass.png shots/
adb pull /sdcard/Android/data/de.serovski.mojtv.glasstest/files/MojTV-Radio-Glass.png shots/
grep -q 'OK (1 test)' shots/result.txt
