#!/system/bin/sh
# NT36523 Pen Buttons - install script (KernelSU / Magisk module)

DIR=/data/adb/nt36523_pen_patch
NTPATCH="$DIR/ntpatch"

ui_print "=============================================="
ui_print "  NT36523 Pen Buttons  /  手写笔侧键补丁"
ui_print "=============================================="

# ---------- 支持范围检查（不满足就中止，不做任何修改） ----------
if [ ! -d /sys/bus/spi/drivers/NVT-ts ]; then
  ui_print "! 未检测到联咏 NVT-ts 触控驱动 / Novatek NVT-ts driver not found"
  ui_print "! 本模块仅支持：小米平板 5 (nabu) + NT36523 + CSOT 面板"
  abort "! 不支持的设备，已中止（未做任何修改）/ Unsupported device, aborted (nothing was modified)"
fi

if ! getevent -pl 2>/dev/null | grep -q NVTCapacitivePen; then
  ui_print "! 未检测到手写笔输入设备 NVTCapacitivePen"
  abort "! 不支持的设备，已中止（未做任何修改）/ Unsupported device, aborted (nothing was modified)"
fi

# ---------- 准备补丁程序 ----------
mkdir -p "$DIR"
cp -f "$MODPATH/bin/ntpatch" "$NTPATCH"
chmod 755 "$NTPATCH"

# ---------- 修补 boot 分区 ----------
patched=0
for p in /dev/block/by-name/boot_a /dev/block/by-name/boot_b; do
  [ -b "$p" ] || continue
  name=$(basename "$p")
  ui_print "- 修补 $name ..."
  out=$("$NTPATCH" "$p" --apply --backup "$DIR/backup_$name.bin" 2>&1)
  rc=$?
  echo "$out" | sed 's/^/    /' | while read -r line; do ui_print "$line"; done
  case $rc in
    0) patched=1 ;;
    3)
      ui_print "! 在 $name 中未找到 NT36523 固件块"
      abort "! 固件不受支持，已中止 / Unsupported firmware, aborted"
      ;;
    *)
      ui_print "! 修补 $name 失败 (exit $rc)，未写入任何数据"
      ;;
  esac
done

if [ "$patched" = 0 ]; then
  ui_print "! 没有任何分区被修补"
  abort "! 安装中止 / Installation aborted"
fi

# ---------- 安装 PenKeys App ----------
if [ -f "$MODPATH/app/PenKeys.apk" ]; then
  ui_print "- 安装 PenKeys 笔键映射 App ..."
  if pm install -r -g "$MODPATH/app/PenKeys.apk" >/dev/null 2>&1; then
    ui_print "  PenKeys 已安装（需在 KernelSU 中授予 root）"
  else
    ui_print "! PenKeys 安装失败，可稍后手动安装 $MODPATH/app/PenKeys.apk"
  fi
fi

ui_print ""
ui_print "✓ 安装完成，请重启以生效 / Done. Reboot to take effect"
ui_print "  卸载模块会自动还原固件 / Uninstalling restores the original firmware"
