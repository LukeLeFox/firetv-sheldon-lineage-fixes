# [WIP] LineageOS 22.2 (Android 15) for Fire TV Stick 3rd Gen / Lite (sheldonp / sheldon)

**A debug pre-release is available for testers:** [download, requirements and warnings](https://github.com/LukeLeFox/firetv-sheldon-lineage-22.2/releases/tag/debug-22.2-20261223). The port now has [its own repository](https://github.com/LukeLeFox/firetv-sheldon-lineage-22.2), with sources, build steps, known issues and installation guide. **That repository is the up-to-date reference**; this page is an overview.

The build is meant for people who can recover from a device that does not boot. Testers with a **Fire TV Stick Lite (sheldon)** are especially welcome: nobody has run it on that model yet.

## Please read first

- **Tested on one device only:** my own Fire TV Stick 3rd Gen (**sheldonp**), with my own remote, on my own TV and Wi-Fi, at home. Nobody else has run it.
- **Never tested on the Lite (sheldon).** The package accepts both models, but that is not proof that it works on both.
- **Built with AI assistance:** I used **Claude Code** (Anthropic) for much of the porting, debugging and documentation. I flash and test the builds on my device. No other developer has reviewed the code yet, and reviews are welcome.
- **Development build, not a daily driver:** SELinux is **permissive**, it is `userdebug`, and signed with public test keys. USB debugging is off by default. Don't rely on it for security.
- Unlocking and flashing can **permanently brick** your device. You do it at your own risk.
- Unofficial project, not affiliated with or endorsed by LineageOS, Amazon or Anthropic.

## What works on my sheldonp

Checked across several development builds; not every item has been repeated on the latest one.

- Boot, setup, Wi-Fi, sound during video playback
- Amazon remote over Bluetooth: pairing, and reconnecting after a reboot without pairing again
- Hardware video decoding: H.264 and VP9 at 1080p
- YouTube, SmartTube, Netflix, Disney+ and Prime Video (short playback tests, root ADB off)
- TV standby and wake-up
- zram and the preinstalled system code optimisations

## Known issues

- **Possible kernel panic in the Wi-Fi driver.** If the access point rejected the first connection attempt, the device could reboot about 40 seconds after boot. Seen twice. The pre-release includes a fix, but it is **not proven**: the situation has not come up again since. An earlier version of this page said that no build would be shared before this was fixed; the pre-release is shared with this limit stated.
- `wpa_supplicant` crashes when Wi-Fi is turned off and during shutdown, with no visible effect so far.
- **Netflix and Disney+ refuse to play while root ADB is active.** Turning root off fixes it here; plain USB debugging is fine.
- There is a first SELinux policy for this device, but the build is still permissive. Enforcing has never been tried.
- The hardened memory allocator (Scudo) is replaced by jemalloc, to work with the old vendor libraries.
- The 4.4 kernel lacks features that Android 15 expects, and reports a newer version to part of the system so that networking can start.
- Not tested: HDMI-CEC, full-length films, long uptime, other Bluetooth devices.

## Looking for testers

Read the [installation guide](https://github.com/LukeLeFox/firetv-sheldon-lineage-22.2/blob/main/INSTALL.md) first: it lists the requirements, including TrustZone from Fire OS PS7669. Then please open an [issue](https://github.com/LukeLeFox/firetv-sheldon-lineage-22.2/issues) with:

1. model: **Lite (sheldon)** or **3rd Gen (sheldonp)**;
2. current system (Fire OS version, LineageOS 18.1 / 20, /e/OS);
3. whether the bootloader is already unlocked and TWRP works;
4. remote model, and TV or soundbar if you can test CEC;
5. whether you have a Linux PC and have already recovered this device with kamakiri.

**Please don't unlock a device just for this.** This is a debug build with SELinux permissive and root available through ADB, meant for people who can recover from a bootloop and send logs. Logs can contain MAC addresses, serial numbers and network names: remove them before sharing.

## Guides for unlocking and recovery

Always read the first post and the latest replies: requirements depend on your Fire OS version.

- **Unlock, root, TWRP and unbrick** (kamakiri, by k4y0z): [XDA thread](https://xdaforums.com/t/unlock-root-twrp-unbrick-fire-tv-stick-3-and-fire-tv-stick-lite-sheldon-p.4410297/) · [kamakiri source, sheldon branch](https://github.com/amonet-kamakiri/kamakiri/tree/sheldon)
- **Newer Fire OS, temporary root and preloader downgrade:** [XDA thread](https://xdaforums.com/t/temp-root-downgrade-fire-tv-stick-lite-3rd-gen-sheldon-sheldonp.4800976/) · [GhostLock for sheldon](https://github.com/seb5594/GhostLock-sheldon)
- **Full guide, GhostLock + kamakiri up to LineageOS 20 or /e/OS:** [XDA thread](https://xdaforums.com/t/guide-bootloader-unlock-lineageos-20-e-os-fire-tv-stick-sheldon-sheldonp-ghostlock-kamakiri.4804384/)
- **TWRP device tree** (R0rt1z2): [GitHub](https://github.com/R0rt1z2/android_device_amazon_sheldon)

These are the guides I followed. I also used kamakiri's `boot-recovery.sh` to get back from a bootloop.

**Never erase the preloader.** The unlock thread warns that this can brick the device beyond recovery.

If you want something usable today, use the existing [LineageOS 20](https://xdaforums.com/t/rom-unofficial-13-lineageos-20-for-fire-tv-stick-lite-3rd-gen-sheldon-p.4792510/) or [LineageOS 18.1](https://forum.xda-developers.com/t/rom-unofficial-11-lineageos-18-1-for-fire-tv-stick-lite-3rd-gen-sheldon-p.4410317/).

## Sources and credits

This port stands on other people's work.

**Base system**
- [LineageOS](https://github.com/LineageOS/android) 22.2 and [AOSP](https://source.android.com/)
- [LineageOS hardware/mediatek](https://github.com/LineageOS/android_hardware_mediatek)

**Device support**
- [amazon-oss](https://github.com/amazon-oss): [sheldon](https://github.com/amazon-oss/android_device_amazon_sheldon) and [mt8695-common](https://github.com/amazon-oss/android_device_amazon_mt8695-common) device trees, [hardware/amazon](https://github.com/amazon-oss/android_hardware_amazon), [kernel](https://github.com/amazon-oss/android_kernel_amazon_mt8695)
- [R0rt1z2](https://github.com/R0rt1z2) (Roger Ortiz): 22.1 starting tree, TWRP tree, LineageOS 18.1 for this device
- [fnschmidt](https://github.com/fnschmidt) (Florian Schmidt): LineageOS 20 trees and the MediaTek display workarounds ported here
- [LineageOS 20 releases](https://github.com/amazon-oss/releases/releases) by amazon-oss, the functional reference for this port
- Proprietary vendor files: Amazon and MediaTek, from Fire OS through the [amazon-oss vendor tree](https://github.com/amazon-oss/android_vendor_amazon_sheldon). They are not open source.

**Kernel**
- Linux 4.4 (GPL-2.0) with the [CIP](https://git.kernel.org/pub/scm/linux/kernel/git/cip/linux-cip.git) long-term patches, and the MediaTek and Amazon drivers from Amazon's GPL source releases

**Unlock and security research**
- k4y0z / chaosmaster, Dinolek and R0rt1z2: [kamakiri](https://github.com/amonet-kamakiri/kamakiri) and amonet
- [seb5594](https://github.com/seb5594/GhostLock-sheldon) for GhostLock on sheldon, based on [CyberMeowfia](https://github.com/NebuSec/CyberMeowfia), [IonStackQuest3](https://github.com/F-19-F/IonStackQuest3) and [gitchw's research](https://github.com/gitchw/ghostlock-cve-2026-43499)
- [accessmodifier364](https://github.com/accessmodifier364/cve-2026-43499-firetv-sheldonp-writeup): write-up on sheldonp

**Optional certified-device profiles, used only in my tests:** fingerprints from the LineageOS [deadpool](https://github.com/LineageOS/android_device_askey_deadpool), [sabrina](https://github.com/LineageOS/android_device_google_sabrina) and [foster](https://github.com/LineageOS/android_device_nvidia_foster) trees, and from the LineageOS 20 tree for ADT-2.

**My earlier work on LineageOS 18.1:** [remote reconnection fix and TV IR Control](https://github.com/LukeLeFox/firetv-sheldon-lineage-fixes). The IR codes come from [Flipper-IRDB](https://github.com/Lucaslhm/Flipper-IRDB) (CC0).

**Tools:** Claude Code (Anthropic).

If I missed or misattributed anything, tell me and I will correct it.

## Next steps

1. Confirm the Wi-Fi fix, and test the Lite.
2. Longer stability tests.
3. Move SELinux towards enforcing.
4. Builds signed with private keys.
