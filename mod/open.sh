#!/system/bin/sh
# Open the Light Vibes app from NEMESIS Manager (Launch on the Light Vibes package),
# installing or migrating its APK first if needed. Needs no hooks, so it opens the app
# on a car without an HMG-API hook map too.
MOD=${ROOT:-}/data/hmgapi/mods/light-vibes
say() { echo "Light Vibes: $1"; }
[ "$(getprop sys.boot_completed)" = 1 ] || { say "Android isn't up yet: try again in a minute"; exit 1; }
if ! dumpsys package lightvibes.app 2>/dev/null | grep -q "versionName=0.8.1"; then
    A=$MOD/app/LightVibes.apk
    [ -f "$A" ] || { say "the app isn't on this unit: install Light Vibes again"; exit 1; }
    [ -x "$MOD/lightvibesd" ] && "$MOD/lightvibesd" --vault-save >/dev/null 2>&1
    mkdir -p "${ROOT:-}/data/hmgapi/public/light-vibes"
    chmod 755 "${ROOT:-}/data/hmgapi" "${ROOT:-}/data/hmgapi/public" "${ROOT:-}/data/hmgapi/public/light-vibes" 2>/dev/null
    PUB=${ROOT:-}/data/hmgapi/public/light-vibes/LightVibes.apk
    cat "$A" > "$PUB" || { say "couldn't stage the app"; exit 1; }
    chmod 644 "$PUB"
    setprop sys.boot_completed 0
    r=$(pm install -r "$PUB" 2>&1)
    setprop sys.boot_completed 1
    case "$r" in
        *Success*) ;;
        *INCONSISTENT_CERTIFICATES*|*UPDATE_INCOMPATIBLE*|*SIGNATURE*)
            [ -x "$MOD/lightvibesd" ] && "$MOD/lightvibesd" --vault-save >/dev/null 2>&1
            pm uninstall lightvibes.app >/dev/null 2>&1
            setprop sys.boot_completed 0
            r=$(pm install -r "$PUB" 2>&1)
            setprop sys.boot_completed 1
            [ -x "$MOD/lightvibesd" ] && "$MOD/lightvibesd" --vault-restore >/dev/null 2>&1
            ;;
    esac
    rm -f "$PUB"
    case "$r" in
        *Success*)
            echo 0.8.1 > "$MOD/.apk-0.8.1" 2>/dev/null
            say "installed the app"
            ;;
        *) say "the app didn't install: $r"; exit 1 ;;
    esac
fi
am start -n lightvibes.app/.MainActivity >/dev/null 2>&1 || { say "couldn't open the app"; exit 1; }
