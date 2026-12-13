set -eu
mkdir -p shots
adb shell wm density 213
adb shell wm size 720x1280
adb install -t app/build/outputs/apk/debug/app-debug.apk
adb install -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell input keyevent 82
adb logcat -c
timeout 110s adb shell am instrument -w -r -e class app.tiviate.GlassShots de.serovski.mojtv.glasstest.test/app.tiviate.TiviateTestRunner >shots/result.txt 2>&1 &
instrument=$!
for i in $(seq 1 60); do
  sleep 1
  if ! kill -0 "$instrument" 2>/dev/null; then break; fi
  marker=$(adb logcat -d -s GlassCapture:I | tail -1)
  for view in MojTV-Start MojTV-Glass MojTV-Radio-Glass; do
    if [[ "$marker" == *" $view" && ! -s shots/$view.png ]]; then
      adb exec-out screencap -p > "shots/$view.png" || true
    fi
  done
done
wait "$instrument" || true
cat shots/result.txt
adb logcat -d -s GlassCapture:I AndroidRuntime:E TestRunner:E ActivityManager:W > shots/android.txt || true
tail -65 shots/android.txt
for view in MojTV-Start MojTV-Glass MojTV-Radio-Glass; do
  adb pull "/sdcard/Android/data/de.serovski.mojtv.glasstest/files/$view.png" shots/ || true
done
test -s shots/MojTV-Glass.png && test -s shots/MojTV-Radio-Glass.png || exit 1
grep -q 'OK (1 test)' shots/result.txt
