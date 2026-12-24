#!/system/bin/sh
# Open the Synesthesia app from NEMESIS Manager (Launch on the Synesthesia package),
# installing or migrating its APK first if needed. Needs no hooks, so it opens the app
# on a car without an HMG-API hook map too.
MOD=${ROOT:-}/data/hmgapi/mods/synesthesia
say() { echo "Synesthesia: $1"; }
[ "$(getprop sys.boot_completed)" = 1 ] || { say "Android isn't up yet: try again in a minute"; exit 1; }
VER=""
if [ -f "$MOD/mod.json" ]; then
    while IFS= read -r _l; do
        case "$_l" in
            *'"version"'*)
                _v=${_l#*'"version"'}
                _v=${_v#*:}
                _v=${_v#*\"}
                VER=${_v%%\"*}
                break
                ;;
        esac
    done < "$MOD/mod.json"
fi
[ -n "$VER" ] || VER=1.0.0
if ! dumpsys package dev.lemoyne.synesthesia 2>/dev/null | grep -q "versionName=$VER"; then
    A=$MOD/app/Synesthesia.apk
    [ -f "$A" ] || { say "the app isn't on this unit: install Synesthesia again"; exit 1; }
    [ -x "$MOD/synesthesiad" ] && "$MOD/synesthesiad" --vault-save >/dev/null 2>&1
    mkdir -p "${ROOT:-}/data/hmgapi/public/synesthesia"
    chmod 755 "${ROOT:-}/data/hmgapi" "${ROOT:-}/data/hmgapi/public" "${ROOT:-}/data/hmgapi/public/synesthesia" 2>/dev/null
    PUB=${ROOT:-}/data/hmgapi/public/synesthesia/Synesthesia.apk
    cat "$A" > "$PUB" || { say "couldn't stage the app"; exit 1; }
    chmod 644 "$PUB"
    setprop sys.boot_completed 0
    r=$(pm install -r "$PUB" 2>&1)
    setprop sys.boot_completed 1
    case "$r" in
        *Success*)
            [ -x "$MOD/synesthesiad" ] && "$MOD/synesthesiad" --vault-restore >/dev/null 2>&1
            ;;
        *INCONSISTENT_CERTIFICATES*|*UPDATE_INCOMPATIBLE*|*SIGNATURE*)
            [ -x "$MOD/synesthesiad" ] && "$MOD/synesthesiad" --vault-save >/dev/null 2>&1
            pm uninstall dev.lemoyne.synesthesia >/dev/null 2>&1
            setprop sys.boot_completed 0
            r=$(pm install -r "$PUB" 2>&1)
            setprop sys.boot_completed 1
            [ -x "$MOD/synesthesiad" ] && "$MOD/synesthesiad" --vault-restore >/dev/null 2>&1
            ;;
    esac
    rm -f "$PUB"
    case "$r" in
        *Success*)
            rm -f "$MOD"/.apk-* 2>/dev/null
            echo "$VER" > "$MOD/.apk-$VER" 2>/dev/null
            say "installed the app"
            ;;
        *) say "the app didn't install: $r"; exit 1 ;;
    esac
fi
am start -n dev.lemoyne.synesthesia/.MainActivity >/dev/null 2>&1 || { say "couldn't open the app"; exit 1; }
