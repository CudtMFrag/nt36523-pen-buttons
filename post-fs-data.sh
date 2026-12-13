#!/system/bin/sh
# NT36523 Pen Buttons - run at every boot (post-fs-data).
# Idempotent: already patched images are detected and skipped.
# Needed after an OTA that replaces the kernel and its embedded firmware.

DIR=/data/adb/nt36523_pen_patch
NTPATCH="$DIR/ntpatch"

[ -x "$NTPATCH" ] || exit 0

for p in /dev/block/by-name/boot_a /dev/block/by-name/boot_b; do
  [ -b "$p" ] || continue
  name=$(basename "$p")
  "$NTPATCH" "$p" --apply --backup "$DIR/backup_$name.bin" >> "$DIR/boot.log" 2>&1
done

exit 0
