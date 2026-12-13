#!/system/bin/sh
# NT36523 Pen Buttons - uninstall script.
# Restores the original firmware bytes that were backed up at install time.

DIR=/data/adb/nt36523_pen_patch
NTPATCH="$DIR/ntpatch"

if [ -x "$NTPATCH" ]; then
  for p in /dev/block/by-name/boot_a /dev/block/by-name/boot_b; do
    [ -b "$p" ] || continue
    name=$(basename "$p")
    b="$DIR/backup_$name.bin"
    [ -f "$b" ] || continue
    "$NTPATCH" "$p" --restore --backup "$b" >> "$DIR/uninstall.log" 2>&1
  done
fi

exit 0
