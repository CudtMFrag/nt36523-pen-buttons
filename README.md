# NT36523 Pen Buttons

Enable the **two stylus side buttons** on Xiaomi Pad 5 (`nabu`) when using a third-party stylus —
by patching the Novatek **NT36523** touch firmware that is compiled into the boot image.

启用小米平板 5（`nabu`）第三方手写笔的**两个侧键** —— 原理是修补编译进 boot 镜像里的联咏 **NT36523** 触控固件。

> Firmware patch technique and offsets come from
> **[josb25/crdroid-nabu-pen-buttons](https://github.com/josb25/crdroid-nabu-pen-buttons)** (MIT, firmware-only fix).
> This module is an independent, repackaged implementation and is **not** an official release.
> 固件补丁技术与偏移来自上游 **[josb25/crdroid-nabu-pen-buttons](https://github.com/josb25/crdroid-nabu-pen-buttons)**。
> 本模块是独立的重新打包实现，**不是**官方发布。

---

## ⚠️ Disclaimer / 免责声明

**Read this before installing. 安装前请务必阅读。**

- This module **writes to your boot partition**. Modifying a boot image always carries risk —
  including a device that no longer boots or a touch screen that stops working.
  本模块会**写入 boot 分区**。修改 boot 镜像始终存在风险，可能导致设备无法开机或触控失灵。
- Only install it on the supported combination (Xiaomi Pad 5 / NT36523 / CSOT panel).
  On anything else the patcher refuses to write, but you are still responsible for checking.
  仅在受支持的组合上安装（小米平板 5 / NT36523 / CSOT 面板）；其他设备补丁程序会拒绝写入，但仍需自行确认。
- **Back up your original boot image first.** Uninstalling the module restores the original bytes.
  **请先备份原始 boot 镜像**；卸载模块会还原原始字节。
- **No warranty of any kind.** The authors are not liable for damage, data loss, a bricked device,
  voided warranty, or anything else. **Use at your own risk.**
  **不提供任何担保**。作者不对损坏、数据丢失、变砖、保修失效等任何后果负责。**风险自负。**
- The patch modifies vendor firmware and may stop working — or behave unexpectedly — after an OTA
  or kernel update. 补丁修改的是厂商固件，OTA 或内核更新后可能失效或行为异常。
- No support is provided. If something is unclear, please ask your own AI assistant.
  不提供技术支持；如有疑问，请自行咨询你的 AI 助手。

---

## How it works / 工作原理

The touch controller already decodes both side buttons internally, but the stock firmware's
pen-report formatter stores **zero** into the button field. The patch replaces three instructions
(same length, so nothing else moves) so the decoded state is copied into that field, then
recomputes four CRC-32/MPEG-2 fields. The existing driver then reports `BTN_STYLUS` and
`BTN_STYLUS2`, which Android exposes as `BUTTON_SECONDARY` / `BUTTON_TERTIARY`.

**Only 25 bytes per firmware blob change** (9 instruction bytes + 16 checksum bytes).

触控芯片其实早已解码两个侧键，但出厂固件的笔报告格式化器把按键字段写死为 0。补丁等长替换三条指令，
让解码状态写入该字段，并重算 4 个 CRC 字段；驱动无需改动即可上报 `BTN_STYLUS` / `BTN_STYLUS2`。
**每个固件块只改 25 字节**（9 个指令字节 + 16 个校验字节）。

---

## Supported / 支持范围

| | Requirement / 要求 |
|---|---|
| Device 机型 | **Xiaomi Pad 5 (`nabu`) only / 仅小米平板 5** |
| Touch IC 触控芯片 | Novatek **NT36523**, driver `NVT-ts` |
| Panel 面板 | **CSOT (华星光电)** |
| Firmware 固件 | 196608-byte blobs embedded in the boot image (`fw01` / `fw01_pen` / `fw02`) |
| Root | KernelSU or Magisk |
| Pen 笔 | Stylus that reports its buttons over the screen protocol (WGP/MPP) |

Verified on / 实测验证：nabu + CSOT + `fw01_pen` v0x35 + ColorOS-port kernel + Lenovo Xiaoxin pen.
Upstream verified: nabu + CSOT + v25 + crDroid + Dell PN7522W.

## NOT supported / 不支持

- Other models (Xiaomi Pad 5 Pro / 5G / 6 …) — different IC, panel or firmware name
  其他机型（小米平板 5 Pro / 5G / 6 等）
- Non-CSOT panels (Tianma / BOE …) — the blob fails validation and the module refuses to write
  非 CSOT 面板（天马 / BOE 等）—— 校验会失败，模块拒绝写入
- Devices whose firmware lives in `/vendor/firmware` — replace the file instead
  固件位于 `/vendor/firmware` 的设备 —— 应该直接替换文件
- Bluetooth side buttons — different path, not covered by this patch
  蓝牙侧键 —— 另一条链路，本补丁不覆盖
- Pens that do not report side buttons at all
  本身不上报侧键的笔

## Not verified / 未验证

Charging, repeated suspend/resume, long sessions, other pens, other ROMs, behaviour after an OTA.
充电、反复休眠唤醒、长时间使用、其他笔、其他 ROM、OTA 之后的行为均未验证。

---

## Safety guards / 安全机制

The patcher refuses to write a single byte unless **all** of these pass:

1. the boot header parses and the kernel region is sane
2. the 10-byte instruction sequence is found
3. the firmware blob is self-consistent (both cascade headers + ILM CRC)
4. already-patched blobs are detected and skipped (idempotent / 幂等)
5. original bytes are backed up before writing
6. the result is read back and verified

Any failure → exit without touching the partition.

---

## Usage / 使用

1. Flash the module zip in KernelSU / Magisk (在 KernelSU / Magisk 中刷入模块 zip)
2. Reboot (重启)
3. Optional: open **PenKeys** and grant it root to remap the buttons (可选：打开 PenKeys 并授予 root，可自定义按键映射)

Uninstalling the module restores the original firmware bytes.
卸载模块会自动还原固件原始字节。

---

## Included app / 附带的 App

**PenKeys** — remap the two side buttons to system actions (undo, screenshot, volume, …) with
five presets. It reads `/dev/input/event4` as root, so it needs a root grant.
**PenKeys** —— 把两个侧键映射成系统动作（撤销、截屏、音量等），内置 5 套预设；它以 root 读取
`/dev/input/event4`，因此需要在 root 管理器中授权。

---

## License / 许可

Module scripts, the patcher and the PenKeys app: **MIT**.
The vendor touch firmware and its patch context remain under their own terms.
模块脚本、补丁程序与 PenKeys App：**MIT**。厂商触控固件及其补丁上下文仍适用其原有条款。
