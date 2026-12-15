#!/system/bin/sh
# Light Vibes: makes the ambient light follow the music. The work is done by lightvibesd.
# Settings are one-value files the app writes in its own folder; until the app has
# been opened, the shipped defaults (or persistent vault) apply.
MOD=/data/hmgapi/mods/${HMGAPI_MOD:-light-vibes}
NEM=/data/nemesis/apps/hmgapi.${HMGAPI_MOD:-light-vibes}/bin/open.sh
if [ -f "$MOD/open.sh" ] && [ -d "${NEM%/*}" ]; then
    cat "$MOD/open.sh" > "$NEM" 2>/dev/null
    chmod 755 "$NEM" 2>/dev/null
fi
chmod 755 "$MOD/lightvibesd"

# Only run one-time APK verification/migration when .apk-0.8.1 stamp is not yet present,
# waiting until boot audio and projection apps have settled (zero overhead on normal boots).
if [ ! -f "$MOD/.apk-0.8.1" ] && [ -f "$MOD/app/LightVibes.apk" ]; then
    "$MOD/lightvibesd" --vault-save >/dev/null 2>&1
    (
        A=$MOD/app/LightVibes.apk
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
        if dumpsys package lightvibes.app 2>/dev/null | grep -q "versionName=0.8.1"; then
            "$MOD/lightvibesd" --vault-restore >/dev/null 2>&1
            echo 0.8.1 > "$MOD/.apk-0.8.1" 2>/dev/null
            exit 0
        fi
        "$MOD/lightvibesd" --vault-save >/dev/null 2>&1
        mkdir -p /data/hmgapi/public/light-vibes
        chmod 755 /data/hmgapi /data/hmgapi/public /data/hmgapi/public/light-vibes 2>/dev/null
        PUB=/data/hmgapi/public/light-vibes/LightVibes.apk
        cat "$A" > "$PUB" || exit 0
        chmod 644 "$PUB"
        setprop sys.boot_completed 0
        r=$(pm install -r "$PUB" 2>&1)
        setprop sys.boot_completed 1
        case "$r" in
            *Success*)
                echo 0.8.1 > "$MOD/.apk-0.8.1" 2>/dev/null
                ;;
            *INCONSISTENT_CERTIFICATES*|*UPDATE_INCOMPATIBLE*|*SIGNATURE*)
                "$MOD/lightvibesd" --vault-save >/dev/null 2>&1
                pm uninstall lightvibes.app >/dev/null 2>&1
                setprop sys.boot_completed 0
                r2=$(pm install -r "$PUB" 2>&1)
                setprop sys.boot_completed 1
                "$MOD/lightvibesd" --vault-restore >/dev/null 2>&1
                case "$r2" in *Success*) echo 0.8.1 > "$MOD/.apk-0.8.1" 2>/dev/null ;; esac
                ;;
        esac
        rm -f "$PUB"
    ) >/dev/null 2>&1 &
fi

exec "$MOD/lightvibesd" /data/data/lightvibes.app/files/settings "$MOD/defaults"
