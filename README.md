# OpenScreener

Give the **Plus Key / Snap Key** of a OnePlus 15 its own screenshot and screen recording gestures, with **root** or **Shizuku**.

<p>
  <img src="docs/home-dark-fr.png" alt="Main screen, dark theme" width="30%">
  <img src="docs/home-light-fr.png" alt="Main screen, light theme" width="30%">
</p>

| Gesture | Default action |
| :--- | :--- |
| 1 press | Screenshot (OxygenOS or silent) |
| 2 presses | The system's screen recording panel |
| 3 presses | Start recording right away |
| Press and hold | Nothing |
| Any press while recording | Stop and save |

Every gesture can be reassigned: screenshot, recording panel, direct recording, torch, open an app, shell command, or nothing.
The interface is in English and French. No internet permission, no tracking.

## Install

1. In the system settings, set the Plus Key / Snap Key to **No action**.
2. Install the APK from [Releases](https://github.com/LinuxKernel44/OpenScreener/releases).
3. Give it at least one of:
   - **Root** (KernelSU, APatch or Magisk): allow OpenScreener in your root manager.
   - **Shizuku**: start it, then allow OpenScreener.
4. Open the app and turn it on.

Pick the preferred method in the app. If it is unavailable, the other one is used meanwhile and the notification says so.

## Root or Shizuku

| | Root, or Shizuku started as root | Shizuku started through adb |
| :--- | :--- | :--- |
| Screenshot | yes | yes |
| Recording panel | at once | through the Quick Settings tile, about 3 s |
| Direct recording | at once | through the tile, then the confirm button, about 6 s |
| Stop | at once | through the tile |

Without root, OnePlus refuses direct access to its recorder, so OpenScreener opens Quick Settings and taps the
**Screen recording** tile. Keep that tile on the first page.

After a reboot, a temporary root is gone and Shizuku has to be started again. OpenScreener reconnects on its own.

## How it works

- The key is read with `getevent` from the input device that reports `BTN_TRIGGER_HAPPY32`.
- The screen is checked before acting: the key is ignored while it is off.
- "Recording" means the OxygenOS recorder holds a media projection (`dumpsys media_projection`).
- The app asks for no accessibility service.

## Tested on

OnePlus 15 (CPH2747), OxygenOS 17 (Android 17). Other phones with a Plus Key or Snap Key may work but have not been tried.
The screen recording actions rely on the OxygenOS / ColorOS recorder.

## Build

```sh
./gradlew :app:testDebugUnitTest :app:assembleRelease
```

The release is signed with the key described in `~/.openscreener/keystore.properties`
(or the file named by `OPENSCREENER_SIGNING`); without it the APK is left unsigned.

## Credits and license

The foreground service and Shizuku setup follow the approach of
[MacroAlerts](https://github.com/shivang-sharma-dev/macro-alerts) by Shivang Sharma, which does the same job for the Alert Slider.

Licensed under the [GNU General Public License v3.0](LICENSE).
