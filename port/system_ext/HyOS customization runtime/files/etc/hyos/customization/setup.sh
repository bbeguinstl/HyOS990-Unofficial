#!/system/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
set -eu
umask 077
assets=/system_ext/etc/hyos/customization
state=/data/adb/hyos-customization
ksud=/data/adb/ksud
modules=/data/adb/modules
updates=/data/adb/modules_update

status() { setprop sys.hyos.customization "$1"; }
fail() { printf '%s\n' "$*"; status failed; exit 1; }

[ "$(id -u)" -eq 0 ] || exit 1
case "$(getprop ro.hyos.device)" in
    y2s|y2slte|z3s|x1s|x1slte) ;;
    *) exit 0 ;;
esac
mkdir -p "$state"
exec > "$state/setup.log" 2>&1
boot=$(cat /proc/sys/kernel/random/boot_id)
ceiler=com.sevtinge.hyperceiler
light=com.kiminonawa.HyperLight
catalogue=com.custombeta.fingerprintcataloge
launcher=com.miui.home.kashi.ext

prepare_manager() {
    package=com.rifsxd.ksunext
    apk=/system_ext/app/KernelSU-Next/KernelSU-Next.apk
    # The kernel verifies the signed Manager under /data/app. Install the ROM's
    # unchanged APK as an update, preserving an existing update or user uninstall.
    [ "$(pm path --user 0 "$package")" = "package:$apk" ] || return 0
    size=$(stat -c %s "$apk") || return 1
    timeout 90 pm install -r --user 0 -S "$size" < "$apk" || return 1
    case "$(pm path --user 0 "$package")" in
        package:/data/app/*/base.apk) return 0 ;;
        *) return 1 ;;
    esac
}

grant_root() {
    package=$1
    apk=$2
    # The kernel grants access by UID. Require the installed ROM APK on the owner user
    # and refuse any UID that also belongs to another package.
    [ "$(pm path --user 0 "$package")" = "package:$apk" ] || return 1
    uid=$(awk -v p="$package" '$1 == p {print $2}' /data/system/packages.list)
    case "$uid" in ''|*[!0-9]*) return 1 ;; esac
    [ "$uid" -ge 10000 ] || return 1
    [ "$(awk -v id="$uid" '$2 == id {print $1}' /data/system/packages.list)" = "$package" ] || return 1
    current=$(timeout 10 "$assets/ksud" profile get "$package" --uid "$uid") || return 1
    if printf '%s\n' "$current" | grep -Eq '"stored"[[:space:]]*:[[:space:]]*true'; then
        return 0
    fi
    printf '{"key":"%s","uid":%s,"allow_su":true,"root":{"use_default":true,"uid":0,"gid":0,"groups":[],"capabilities":[],"selinux_domain":"u:r:ksu:s0","namespace":"inherited","flags":[]}}\n' \
        "$package" "$uid" | timeout 10 "$assets/ksud" profile set -
}

prepare_root() {
    [ ! -f "$state/default-root-v1" ] || return 0
    missing=0
    for entry in \
        "$ceiler:/system_ext/app/HyperCeiler/HyperCeiler.apk" \
        "$light:/system_ext/app/HyperLight/HyperLight.apk" \
        "$catalogue:/system_ext/app/FingerprintCatalogue/FingerprintCatalogue.apk" \
        "$launcher:/product/app/HyperLauncherExt/HyperLauncherExt.apk"; do
        if ! grant_root "${entry%%:*}" "${entry#*:}"; then
            printf 'Root profile pending for %s.\n' "${entry%%:*}"
            missing=1
        fi
    done
    [ "$missing" -eq 0 ] || return 1
    touch "$state/default-root-v1"
}

prepare_manager || printf '%s\n' 'KernelSU Next Manager update could not be installed.'
profiles_ready=false
if prepare_root; then profiles_ready=true; fi

if [ -f "$state/ready" ]; then
    if [ -x "$modules/zygisk_vector/cli" ] && [ ! -e "$modules/zygisk_vector/disable" ] &&
       [ -d "$modules/zygisksu" ] && [ ! -e "$modules/zygisksu/disable" ]; then
        if "$profiles_ready"; then status ready; else status profiles_pending; fi
    else
        status disabled
    fi
    exit 0
fi

if [ ! -f "$state/staged-boot" ]; then
    # Preserve an existing user-managed runtime and its configuration.
    for path in "$modules" "$updates"; do
        for id in zygisksu zygisk_vector zygisk_lsposed riru_lsposed zygisk_next zygisknext; do
            if [ -e "$path/$id" ]; then status existing_runtime; exit 0; fi
        done
    done
    if [ ! -x "$ksud" ]; then
        timeout 30 "$assets/ksud" install || fail 'KernelSU userspace installation failed.'
    fi
    [ -x "$ksud" ] || fail 'KernelSU userspace unavailable.'
    if [ ! -e /data/adb/metamodule ]; then
        timeout 60 "$ksud" module install "$assets/meta-overlayfs.zip" || fail 'Meta OverlayFS installation failed.'
    fi
    timeout 60 "$ksud" module install "$assets/NeoZygisk.zip" || fail 'NeoZygisk installation failed.'
    if ! timeout 60 "$ksud" module install "$assets/Vector.zip"; then
        "$ksud" module disable zygisksu || true
        fail 'Vector installation failed.'
    fi
    printf '%s\n' "$boot" > "$state/staged-boot.tmp"
    mv "$state/staged-boot.tmp" "$state/staged-boot"
    status reboot_required
    exit 0
fi

if [ "$(cat "$state/staged-boot")" = "$boot" ]; then status reboot_required; exit 0; fi
cli="$modules/zygisk_vector/cli"
[ -x "$cli" ] || fail 'Vector did not activate after restart.'
[ ! -e "$modules/zygisk_vector/disable" ] && [ ! -e "$modules/zygisksu/disable" ] || {
    status disabled
    exit 0
}
attempts=0
until timeout 8 "$cli" status; do
    attempts=$((attempts + 1))
    [ "$attempts" -lt 5 ] || fail 'Vector daemon did not respond.'
    sleep 2
done

for package in "$ceiler" "$light" "$catalogue"; do
    pm path "$package" | grep -q '^package:' || fail "Missing customization package $package."
done
# Keep the initial hooks on separate application processes. Vector owns further scope edits.
timeout 10 "$cli" scope add "$ceiler" com.android.settings/0 || fail 'HyperCeiler scope setup failed.'
timeout 10 "$cli" scope add "$light" miui.systemui.plugin/0 || fail 'HyperLight scope setup failed.'
timeout 10 "$cli" scope add "$catalogue" com.android.systemui/0 || fail 'Fingerprint Catalogue scope setup failed.'
timeout 10 "$cli" modules enable "$ceiler" "$light" "$catalogue" || fail 'Vector could not enable the customization apps.'
touch "$state/ready"
if "$profiles_ready"; then status ready; else status profiles_pending; fi
