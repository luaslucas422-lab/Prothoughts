# Pro Thoughts

A performance toolkit for Meta Quest 3 and 3S. It runs on the headset as a 2D app and controls the in-game performance overlay, the refresh rate, graphics quality and render resolution, and shows battery and network readings.

## What it does

**Overlay**
- Turns the in-game performance readout on or off.
- Shows it in every app, or only in the apps you choose. Each app can be set to Default, Show or Hide, and Home and menus have their own switch.
- Choose what it shows: frame rate, frame timing, CPU and GPU, battery and heat, rendering, memory. Optional graphs.
- Placement: follow head or pinned, vertical and horizontal angle, size, distance.

**Display**
- Refresh rate from 60 to 120 Hz, with a slider and presets for 60, 72, 80, 90, 100 and 120.
- Graphics quality presets (Battery saver, Balanced, High, Ultra) or custom foveation, dynamic foveation, CPU level and GPU level.
- Render resolution per eye, by scale (0.6x to 1.7x) or by width and height set separately.

**Network and battery**
- Latency and jitter, live download and upload, Wi-Fi link speed, signal and band.
- Speed test against Cloudflare.
- Battery level, temperature and power draw.

**Updates**
- Checks this repo's releases and installs new versions itself.

## How it works

Horizon OS only draws one overlay on top of immersive games: Meta's own **OVR Metrics Tool** (free on the Store). Pro Thoughts controls it through its documented broadcast commands, and watches which app is in front to apply your per-app rules.

Refresh rate, quality and resolution use the `debug.oculus.*` system properties Meta documents for Quest. Both need shell access, so Pro Thoughts connects to the headset's own debugging service (the "shell bridge"). Nothing leaves the headset.

## Quick start

Open Pro Thoughts and follow **Start here**. Each step ticks itself off.

**Full** (everything, needs developer mode)
1. Phone: Meta Horizon app, Menu, Devices, your headset, Headset settings, Developer mode on. Restart the headset.
2. Get OVR Metrics Tool from the Store.
3. Headset: Settings, System, Developer, Wireless debugging on. Choose Always allow.
4. Tap Pair device with pairing code. Type the 6 numbers into Pro Thoughts.
5. Turn on the overlay. Done.

**Basic** (no developer mode: overlay, battery, network)
1. Get OVR Metrics Tool from the Store.
2. Turn on the overlay in Pro Thoughts.
3. Not showing? Open OVR Metrics Tool, switch on Enable Persistent Overlay, restart once.

## Setup (standalone, no PC)

1. Turn on developer mode for the headset in the Meta Horizon phone app.
2. Install **OVR Metrics Tool** from the Store.
3. Install the latest `ProThoughts-x.y.z.apk` from [Releases](https://github.com/luaslucas422-lab/Prothoughts/releases).
4. In the headset: Settings, System, Developer, turn on **Wireless debugging** (allow on this network, tick Always allow).
5. Tap Wireless debugging, then **Pair device with pairing code**. Keep that window open beside Pro Thoughts.
6. In Pro Thoughts, Shell bridge, This headset only: type the 6-digit code and press Pair. The port fills in by itself.

That is the only setup. After a restart Pro Thoughts switches Wireless debugging back on, reconnects and re-applies your settings and overlay on its own, as long as the headset is on the same Wi-Fi network.

## Setup with a PC

For headsets without Wireless debugging: plug into a PC, run `adb tcpip 5555`, then in Pro Thoughts choose With a PC and press Connect. This is needed again after every restart.

## Limits

- Network readings cannot be added to the in-game overlay. OVR Metrics Tool only accepts extra stats from inside the app being measured, so they live on the Network page.
- Horizon OS gives outside apps no control over the lens field of view. Changing width and height separately changes sharpness per direction; it does not stretch the picture.
- Display settings take effect the next time a game starts. Home picks up a new refresh rate after "Refresh display".

## Building

Every push to `main` builds a signed APK with GitHub Actions. When `versionName` in `app/build.gradle.kts` is new, it also publishes a release `v<versionName>` with notes from `CHANGELOG.md`. That release is what the in-app updater installs.

To ship an update: bump `versionCode` and `versionName`, add a section to `CHANGELOG.md`, push.

Releases are signed with `ci/release.keystore` so every version can update the last. To use a private key instead, add the repository secrets `PT_KEYSTORE_B64` (base64 of the keystore), `PT_KEYSTORE_PASSWORD`, `PT_KEY_ALIAS` and `PT_KEY_PASSWORD`. Switching keys means uninstalling once, because Android only updates apps signed with the same key.

Local build: `./gradlew assembleRelease` with JDK 17 and the Android SDK.

Credits: calm.chasm
