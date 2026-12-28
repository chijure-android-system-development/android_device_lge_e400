Copyright 2015 - The CyanogenMod Project

Device configuration for LGE L3
=====================================

Basic   | Spec Sheet
-------:|:-------------------------
CPU     | Single-core 800 MHz
CHIPSET | Qualcomm MSM7225a Snapdragon S1
GPU     | Adreno 200
Memory  | 384Mb RAM
Shipped Android Version | 2.3.6
Storage | 1GB
MicroSD | Up to 64GB
Battery | 1500 mAh
Dimensions | 102.6 x 61.6 x 11.9 mm
Display | 320 x 240 pixels
Camera  | 3.15 MP, 2048 x 1536 pixels
Release Date | January 2012


![LG L3 E400](http://www.lg.com/es/images/telefonos-moviles/e400-optimus-l3/gallery/lg-movil-L3-LARGE.jpg "LG L3 E400")



## CM10.1 (Android 4.2.2) on the 3.4 kernel

This branch builds CM10.1 for the E400 on top of the Qualcomm 3.4 kernel
(`chijure-android-system-development/lge-kernel-lproj`, branch
`android-msm-3.4-jb4.2-e0`), built from source together with the ROM. It must be
checked out in `kernel/lge/e400` (see the local manifest below). The WiFi driver,
`prebuilt/wlan.ko`, is still a binary: it only loads while the kernel keeps the
release string `3.4.0-perf-g22f2f4c` and the same symbol versions.

Status: **beta** (last tested build: 2026-12-27).

The proprietary blobs go in `vendor/lge/e400`
(`android_vendor_lge_e400`). Some of them are not plain copies from the stock
ROM (JB Adreno libraries, patched camera HAL), so do not run
`extract-files.sh` over that tree: it deletes `proprietary/` first.

Local manifest entries (`.repo/local_manifests/e400.xml`):

```xml
<remote name="chijure" fetch="https://github.com/chijure-android-system-development" />
<project path="packages/apps/OtgSwitch" name="android_packages_apps_OtgSwitch"
         remote="chijure" revision="jellybean" />
<project path="kernel/lge/e400" name="lge-kernel-lproj"
         remote="chijure" revision="android-msm-3.4-jb4.2-e0" />
```

Build: `lunch cm_e400-userdebug && make -j8 otapackage`.

### What works

Boot, WiFi, Bluetooth (music over A2DP and calls through a headset), speaker/headset audio, GPS, sensors, WiFi
hotspot (WPA2, client association and DHCP; internet sharing over mobile data
is untested), photo
capture (2048x1536), zram (80 MB, `prebuilt/30zram`), USB mass storage screen
laid out for 240x320, stock LG charging animation, USB OTG host (see below).

### Charger mode

The bootloader boots with `lge.reboot=pwroff` after a forced power-off. init
runs `/sbin/chargerwrap`, which starts the stock LG `chargerlogo` (images from
CM7, in `chargemode/`) only after a clean shutdown (`/data/misc/clean_poweroff`,
written on `sys.shutdown.requested=0`, removed once boot completes) and only
with a charger present. After a spurious reset it just reboots into Android.

### USB OTG host

The micro-USB ID pin is not seen by the SoC (`OTGSC` ID bit stays 1 with two
different OTG adapters) and the VBUS enable GPIO (141) cannot be requested, so:

- host mode is forced through debugfs: `setprop sys.otg.mode host` (or the
  `OtgSwitch` app, `packages/apps/OtgSwitch`); `peripheral` restores adb/charging
  over USB. `init.e0.rc` mounts debugfs and maps the property to
  `/sys/kernel/debug/otg/mode`.
- the phone does not power the attached device: use an OTG cable with external
  5 V.
- the kernel needs `CONFIG_USB_STORAGE=y`. `vold.fstab` mounts the drive at
  `/storage/usbdisk` (`/devices/platform/msm_hsusb_host.0`) and
  `storage_list.xml` lists it in Settings. Mouse (HID) tested, keyboard not.
- host mode disables VBUS/ID detection, so it resets on reboot.

### Camera

The stock camera HAL expects a 3-fd gralloc `private_handle_t`. The blob is
patched with `camerawrapper/patch-vendor-camera.py`, and `camerawrapper/`
adjusts the recording parameters. The Hi351 is fixed focus and there is no
front camera.

### Known issues

- Video records at 352x288 only (the software H.264 encoder fails at 640x480).
  Stopping a recording sometimes needs a second tap.
- Screen rotation and the proximity sensor during calls are not confirmed in
  real use.
- Radio uses the stock V10c (Gingerbread) userspace from the vendor tree; two of
  its blobs are binary patched (ICU symbol names and the `RIL_Dial` layout).
  Tested on an E400g: registration, outgoing call up to ringing and an incoming
  call with audio. SMS and mobile data are untested.
- FM radio is pending.

### Resets about 10 minutes after boot

Seen on the test phone during the 3.4 bring-up. They stopped after restoring
the full stock firmware (modem/NV) and installing CM10.1 again.

## Platform patch needed for the radio

The stock V10c `libril-qc-1.so` imports `__aeabi_ulcmp`, which the Jelly Bean
libc no longer exports. Apply the patch before building, from the top of the tree:

    git -C hardware/ril apply ../../device/lge/e400/patches/hardware_ril-aeabi_ulcmp.patch

## Platform patch for the sensors

The phone has no gyroscope, but CM's legacy virtual sensors (gravity, linear
acceleration, rotation vector) still tried to enable it, and `system_server`
aborted as soon as an app asked for one of them. Apply before building:

    git -C frameworks/native apply ../../device/lge/e400/patches/frameworks_native-sensorfusion-no-gyro.patch
