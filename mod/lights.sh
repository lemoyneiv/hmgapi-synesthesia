#!/system/bin/sh
# Synesthesia: makes the cabin ambient light follow music and EV telemetry. The work is done by synesthesiad.
# Settings are one-value files the app writes in its own folder; until the app has
# been opened, the shipped defaults (or persistent vault, including migrated Light Vibes presets) apply.
MOD=/data/hmgapi/mods/${HMGAPI_MOD:-synesthesia}
NEM=/data/nemesis/apps/hmgapi.${HMGAPI_MOD:-synesthesia}/bin/open.sh
if [ -f "$MOD/open.sh" ] && [ -d "${NEM%/*}" ]; then
    cat "$MOD/open.sh" > "$NEM" 2>/dev/null
    chmod 755 "$NEM" 2>/dev/null
fi
chmod 755 "$MOD/synesthesiad"

# Read the installed mod version dynamically from mod.json (pure sh, no sed/head needed on KitKat)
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

# One-time APK verification & legacy Light Vibes cleanup (waits until boot audio and projection
# apps have settled; zero overhead on normal boots once .apk-$VER is written and light-vibes is gone).
if [ ! -f "$MOD/.apk-$VER" ] || [ -d /data/hmgapi/mods/light-vibes ]; then
    "$MOD/synesthesiad" --vault-save >/dev/null 2>&1
    (
        A=$MOD/app/Synesthesia.apk
        n=0
        while [ "$(getprop sys.boot_completed)" != 1 ]; do
            sleep 3
            n=$((n + 1))
            [ $n -lt 120 ] || exit 0
        done
        sleep 20
        w=0
        while [ -f /data/hmgapi/state/apps.lock ] && [ $w -lt 20 ]; do
            sleep 1
            w=$((w + 1))
        done
        # Cleanly retire legacy light-vibes mod/app if still present (e.g. direct ADB/HMG-API upgrade)
        if [ -d /data/hmgapi/mods/light-vibes ]; then
            "$MOD/synesthesiad" --vault-restore >/dev/null 2>&1
            [ -x /system/bin/hmgapid ] && /system/bin/hmgapid engine remove light-vibes --from-nemesis >/dev/null 2>&1
            rm -rf /data/nemesis/apps/hmgapi.light-vibes 2>/dev/null
            pm uninstall lightvibes.app >/dev/null 2>&1
        fi
        if dumpsys package dev.lemoyne.synesthesia 2>/dev/null | grep -q "versionName=$VER"; then
            "$MOD/synesthesiad" --vault-restore >/dev/null 2>&1
            rm -f "$MOD"/.apk-* 2>/dev/null
            echo "$VER" > "$MOD/.apk-$VER" 2>/dev/null
            exit 0
        fi
        [ -f "$A" ] || exit 0
        "$MOD/synesthesiad" --vault-save >/dev/null 2>&1
        mkdir -p /data/hmgapi/public/synesthesia
        chmod 755 /data/hmgapi /data/hmgapi/public /data/hmgapi/public/synesthesia 2>/dev/null
        PUB=/data/hmgapi/public/synesthesia/Synesthesia.apk
        cat "$A" > "$PUB" || exit 0
        chmod 644 "$PUB"
        setprop sys.boot_completed 0
        r=$(pm install -r "$PUB" 2>&1)
        setprop sys.boot_completed 1
        case "$r" in
            *Success*)
                "$MOD/synesthesiad" --vault-restore >/dev/null 2>&1
                rm -f "$MOD"/.apk-* 2>/dev/null
                echo "$VER" > "$MOD/.apk-$VER" 2>/dev/null
                ;;
            *INCONSISTENT_CERTIFICATES*|*UPDATE_INCOMPATIBLE*|*SIGNATURE*)
                "$MOD/synesthesiad" --vault-save >/dev/null 2>&1
                pm uninstall dev.lemoyne.synesthesia >/dev/null 2>&1
                setprop sys.boot_completed 0
                r2=$(pm install -r "$PUB" 2>&1)
                setprop sys.boot_completed 1
                "$MOD/synesthesiad" --vault-restore >/dev/null 2>&1
                case "$r2" in *Success*) rm -f "$MOD"/.apk-* 2>/dev/null; echo "$VER" > "$MOD/.apk-$VER" 2>/dev/null ;; esac
                ;;
        esac
        rm -f "$PUB"
    ) >/dev/null 2>&1 &
fi

exec "$MOD/synesthesiad" /data/data/dev.lemoyne.synesthesia/files/settings "$MOD/defaults"
