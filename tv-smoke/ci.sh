#!/usr/bin/env bash
# Invoke only via the dedicated, private, manual workflow; not the ARMv7 delivery job.
set -euo pipefail
die() { echo "::error::$*" >&2; exit 1; }
[[ ${GITHUB_ACTIONS:-} == true && ${GITHUB_REPOSITORY:-} == Ichiro786/selka-tv &&
   ${GITHUB_EVENT_NAME:-} == workflow_dispatch && ${RUNNER_ENVIRONMENT:-} == github-hosted &&
   ${RUNNER_OS:-} == Linux && ${RUNNER_ARCH:-} == X64 && ${GITHUB_RUN_ATTEMPT:-} == 1 &&
   ${PRIVATE_INCLUDED_ONLY:-} == yes && $PWD == "$GITHUB_WORKSPACE/tubio" ]] || die "Not a private, single-attempt CI fixture"
case "${SELKA_TV_LANE:-}" in
    tv-smoke) watch=false ;;
    tv-watch) watch=true ;;
    *) die "Expected tv-smoke or tv-watch" ;;
esac
readonly lane="$GITHUB_WORKSPACE/preview/tv-smoke"
readonly sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}}"
export ANDROID_HOME="$sdk" ANDROID_SDK_ROOT="$sdk"
tmp="$(mktemp -d "$RUNNER_TEMP/selka.XXXXXX")"
export ANDROID_AVD_HOME="$tmp/avd"
mkdir "$ANDROID_AVD_HOME"
[[ $(git rev-parse HEAD) == 9d45601c912789c869003fd33ae770594657e635 ]] || die "Tubio baseline changed"
[[ -e /dev/kvm ]] || die "KVM device missing; no software fallback"
[[ -c /dev/kvm ]] || die "KVM path is not a character device"
stat -c 'KVM device: %F mode=%a owner=%U:%G' /dev/kvm
[[ -r /dev/kvm && -w /dev/kvm ]] || die "Runner user lacks KVM read/write access; no sudo in fixture"
[[ $(df -Pm . | awk 'END{print $4}') -ge 10240 ]] || die "Under 10 GiB initial scratch space"
manager="$sdk/cmdline-tools/latest/bin/sdkmanager"
if [[ ! -x "$manager" ]]; then
    manager="$(find "$sdk/cmdline-tools" -path '*/bin/sdkmanager' -type f -executable | sort -V | tail -n1)"
fi
avd="${manager%/*}/avdmanager"
[[ -x "$manager" && -x "$avd" ]] || die "SDK command line tools unavailable"
timeout 90s "$manager" --sdk_root="$sdk" --list --channel=0 > "$tmp/sdk"
"$avd" list device -c > "$tmp/devices"
image=$(python3 "$lane/fixture.py" image "$tmp/sdk" "$tmp/devices")
echo "Exact Android TV image listed: $image"
# No automatic acceptance of additional licenses.
timeout 300s "$manager" --sdk_root="$sdk" "$image" emulator platform-tools \
    'platforms;android-37.0' 'platforms;android-36' 'build-tools;36.0.0' 'build-tools;37.0.0' \
    'ndk;21.0.6113669' 'ndk;27.0.12077973' 'cmake;3.22.1' </dev/null
emu="$sdk/emulator/emulator"
adb="$sdk/platform-tools/adb"
bt="$sdk/build-tools/36.0.0"
[[ -r "$sdk/system-images/android-28/android-tv/x86/system.img" ]] || die "Android TV x86 image unavailable"
timeout 15s "$emu" -accel-check || die "Android Emulator cannot use KVM on this runner"
printf 'no\n' | "$avd" create avd -n SelkaGuest -k "$image" -d tv_1080p
[[ -f "$ANDROID_AVD_HOME/SelkaGuest.ini" ]] || die "AVD creation failed"
# Same patch sequence as the ARMv7 job, in this job's own throwaway checkout.
git -C MediaServiceCore apply ../patches/MediaServiceCore.patch
git -C SharedModules apply ../patches/SharedModules.patch
sha256sum ../preview/selka-worktree.patch.gz
gzip -dc ../preview/selka-worktree.patch.gz > "$tmp/worktree.patch"
git apply --check "$tmp/worktree.patch"
git apply "$tmp/worktree.patch"
python3 "$lane/fixture.py" stage
for java in TvGuestSmoke.java TvGuestInstrumentedTest.java TvWatchAttachment.java; do
    target="smarttubetv/src/androidTest/java/app/tubio/expressive/$java"
    [[ ! -e "$target" && ! -L "$target" ]] || die "Unexpected fixture collision"
    cp "$lane/$java" "$target"
done
timeout -k 20s 20m ./gradlew --no-daemon --no-parallel --max-workers=2 \
    '-Dorg.gradle.jvmargs=-Xmx4g -XX:+UseParallelGC' -Pkotlin.compiler.execution.strategy=in-process \
    -PexpressiveTv=true "-PexpressiveWatch=$watch" -PtubioArmv7=false -PselkaPerf=false \
    :smarttubetv:assembleDebug :smarttubetv:assembleDebugAndroidTest
shopt -s nullglob
app=(smarttubetv/build/outputs/apk/debug/*x86-guest-only.apk)
tests=(smarttubetv/build/outputs/apk/androidTest/debug/*.apk)
[[ ${#app[@]} == 1 && ${#tests[@]} == 1 ]] || die "Expected one app and one test APK"
verify() {
    "$bt/apksigner" verify "$2"
    "$bt/aapt2" dump badging "$2" > "$tmp/$1.badging"
    python3 "$lane/fixture.py" "$1" "$2" "$tmp/$1.badging"
    sha256sum "$2"
}
verify app "${app[0]}"
verify test "${tests[0]}"
[[ $(df -Pm . | awk 'END{print $4}') -ge 3072 ]] || die "Under 3 GiB remaining for boot"
[[ -z $("$adb" devices | awk 'NR>1 && NF {print $1}') ]] || die "Refusing a runner with an attached device"
serial=emulator-5554
device() { timeout 15s "$adb" -s "$serial" "$@"; }
"$emu" -avd SelkaGuest -port 5554 -accel on -gpu software -memory 2048 -cores 2 \
    -wipe-data -no-snapshot -no-window -no-audio -no-boot-anim -no-metrics >"$tmp/boot.log" 2>&1 &
pid=$!
cleanup() {
    status=$?
    set +e
    if [[ $status != 0 ]]; then
        grep -E 'KVM|ERROR|FATAL|WARNING' "$tmp/boot.log" | tail -20
        device logcat -d -s SelkaSmoke:I AndroidRuntime:E | tail -75
    fi
    kill "$pid" 2>/dev/null
    exit "$status"
}
trap cleanup EXIT
trap 'exit 130' INT TERM
deadline=$((SECONDS+210))
until [[ $(device shell getprop sys.boot_completed 2>/dev/null | tr -d '\r') == 1 ]]; do
    kill -0 "$pid" || die "Emulator exited before boot"
    ((SECONDS < deadline)) || die "Boot timeout"
    sleep 2
done
prop() { device shell getprop "$1" | tr -d '\r'; }
[[ $(prop ro.kernel.qemu) == 1 && $(prop ro.build.version.sdk) == 28 &&
   ,$(prop ro.product.cpu.abilist), == *,x86,* ]] || die "Unexpected emulator, API or ABI"
device shell pm list features | tr -d '\r' | grep -Fx 'feature:android.software.leanback'
device shell input keyevent KEYCODE_WAKEUP
device shell wm dismiss-keyguard
for apk in "${app[0]}" "${tests[0]}"; do
    timeout 90s "$adb" -s "$serial" install -t "$apk"
done
runner=app.tubio.debug.test/androidx.test.runner.AndroidJUnitRunner
device shell pm list instrumentation | tr -d '\r' | grep -Fx "instrumentation:$runner (target=app.tubio.debug)"
timeout 140s "$adb" -s "$serial" shell am instrument -w -e selkaFixture 1 -e selkaTvLane "$SELKA_TV_LANE" \
    -e class app.tubio.expressive.TvGuestInstrumentedTest "$runner" | tr -d '\r' | tee "$tmp/junit"
device logcat -d -s SelkaSmoke:I > "$tmp/markers"
cat "$tmp/markers"
grep -Fxq 'OK (1 test)' "$tmp/junit" || die "No positive JUnit result"
if [[ $watch == true ]]; then
    grep -Fq 'PASS Watch layer attached to PlaybackFragment' "$tmp/markers" || die "No Watch attachment"
    grep -Fq 'PASS Watch layer replaced after Activity recreation' "$tmp/markers" || die "No Watch reattachment"
else
    grep -Fq 'PASS legacy visible and accessible' "$tmp/markers" || die "Incomplete D-pad route"
fi
if grep -E 'FAILURES|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED|Process crashed' "$tmp/junit"; then
    die "Instrumentation failed"
fi
echo "PASS: offline x86 $SELKA_TV_LANE only; no ARMv7, playback or performance claim."
