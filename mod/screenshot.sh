#!/system/bin/sh
dest=""
for m in /storage/usb0 /storage/usb1 /storage/usb2 /mnt/media_rw/usb0 /mnt/media_rw/usb1 /mnt/usb0 /mnt/usb1 /storage/ext_sd; do
    if [ -d "$m/SynesthesiaScreenshots" ] && [ -w "$m/SynesthesiaScreenshots" ]; then
        dest="$m/SynesthesiaScreenshots"
        break
    fi
done

if [ -z "$dest" ] && [ -f /proc/mounts ]; then
    while read _dev _mp _fs _rest; do
        case "$_fs" in
            vfat|exfat|texfat|sdfat|msdos|ntfs|fuseblk)
                case "$_mp" in
                    /storage/usb*|/mnt/media_rw/usb*|/mnt/usb*|/storage/udisk*|/mnt/udisk*|/storage/ext_sd*)
                        mkdir -p "$_mp/SynesthesiaScreenshots" 2>/dev/null
                        chmod 777 "$_mp/SynesthesiaScreenshots" 2>/dev/null
                        if [ -d "$_mp/SynesthesiaScreenshots" ] && [ -w "$_mp/SynesthesiaScreenshots" ]; then
                            dest="$_mp/SynesthesiaScreenshots"
                            break
                        fi
                        ;;
                esac
                ;;
        esac
    done < /proc/mounts
fi

is_ram=0
if [ -z "$dest" ]; then
    dest="/dev/synesthesia-screenshots"
    mkdir -p "$dest" 2>/dev/null
    chmod 777 "$dest" 2>/dev/null
    if [ ! -d "$dest" ] || [ ! -w "$dest" ]; then
        exit 1
    fi
    is_ram=1
fi

ts=$(date +%Y%m%d_%H%M%S)
tmp="$dest/.synesthesia_shot_${ts}.part"
out="$dest/synesthesia_screenshot_${ts}.png"
if [ -e "$out" ]; then
    n=1
    while [ -e "$dest/synesthesia_screenshot_${ts}_${n}.png" ]; do
        n=$((n + 1))
    done
    out="$dest/synesthesia_screenshot_${ts}_${n}.png"
fi

rm -f "$tmp"
/system/bin/screencap -p "$tmp" >/dev/null 2>&1
if [ -s "$tmp" ]; then
    chmod 666 "$tmp" 2>/dev/null
    mv "$tmp" "$out"
    if [ "$is_ram" = 1 ]; then
        set -- "$dest"/synesthesia_screenshot_*.png
        while [ $# -gt 12 ]; do
            [ -f "$1" ] && rm -f "$1"
            shift
        done
    else
        sync
    fi
    exit 0
fi

rm -f "$tmp"
exit 1
