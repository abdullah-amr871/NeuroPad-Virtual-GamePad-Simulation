# GameSir rumble without root: research notes

First written 18 Dec 2026, corrected and extended 22 Dec 2026. Issues #17 (G8+ Galileo) and #23
(G8+, Poco F7).

**Evidence labels.** *Source*: read in AOSP, kernel or GameSir documentation. *Simulated*: run
against a real Android kernel or a full Android 14 system with a made-up controller
(`daemon/test/fake_pad.c`). *User report*: someone else's hardware. *Owner report*:
tested by Abdullah. **No result for a specific GameSir pad and mode over Bluetooth is recorded yet.**

## Hardware test status

| Date | Result | Not stated |
| :--- | :--- | :--- |
| 23 Dec 2026 | *Owner report*: the NeuroPad test was completed and it works | Controller, connection and mode, phone, build, and which tests were run |

This is a successful real-world test, but it does not show which cases it covers. It is not evidence that
every Bluetooth controller rumbles. The checklist in PR #26 and the tests at the end of this note stay
open until those details are known.

## Short answer

1. NeuroPad itself had a bug: without root it could not rumble **any** Bluetooth or HID pad, not even
   Xbox and PlayStation ones. The branch fixes it.
2. With that fixed, a GameSir pad can rumble over Bluetooth without root when it is switched to a mode
   for which Android has a rumble driver: **Switch mode** on recent systems, or **DS4 mode** on
   firmware that still has it.
3. In its default **Android mode** the pad gives Android nothing to rumble. The command it expects over
   Bluetooth is unknown; that needs a diagnostics report or an HCI log from a real pad.

## The bug in NeuroPad 2.1.0 to 2.1.3

The driver runs as the ADB shell user and played rumble by writing `EV_FF` to the pad's
`/dev/input/eventN`. Since Android 10 the shell user may only read those nodes
(`allow shell input_device:chr_file r_file_perms`, plus a `neverallow` for writing; *source*).

- *Simulated*, Android 14, SELinux enforcing: `avc: denied { write } ... scontext=u:r:shell:s0
  tcontext=u:object_r:input_device:s0`. The driver falls back to read-only, `EVIOCSFF` still succeeds,
  and the write that starts the effect fails. 2.1.3 printed that to stderr only, so the app said "Test
  sent". The pad was also grabbed, so games lost its own rumble too.
- Root mode was not affected.

**Fix on the branch:** rumble the physical pad through Android's public API,
`InputDevice.getVibratorManager()` (`getVibrator()` before Android 12). Android's input service has the
node open for writing, asks no permission for this (*source*, Android 12 to 16), and `EVIOCGRAB` does not
block it. The driver now reports `"rw":0` and no longer hides a failed write.

## What the kernels do (simulated)

Real Android kernels from Google's emulator images, a simulated Bluetooth pad through `/dev/uhid`,
NeuroPad's driver as uid 2000 holding the grab. "Reaches the pad" means that the rumble output report
arrived at the simulated controller.

| Kernel | Pad mode | Driver as shell (2.1.3's way) | Android's way (the fix) | Driver as root |
| :--- | :--- | :--- | :--- | :--- |
| 6.1.23 (Apr 2023) | DS4 | no | **yes** | yes |
| 6.6.30 (Jun 2024) | DS4 | no | **yes** | yes |
| 6.1.23 (Apr 2023) | Switch | no | no: driver has no rumble | no |
| 6.12.81 (Aug 2026) | Switch | no | **yes** | yes |
| 6.6.30 (Jun 2024) | Android mode (no output report) | no | no | no |

Why Switch mode depends on the system: `CONFIG_NINTENDO_FF` was added to Google's common kernel
configuration in 2026. In the monthly branches (*source*) it is off in `android14-6.1-2026-03`,
`android15-6.6-2026-04` and `android16-6.12-2026-03`, and on in `android14-6.1-2026-06`,
`android15-6.6-2026-07` and `android16-6.12-2026-06`. Kernels 5.4, 5.10 and 5.15 do not have it. A phone
gets it only with a system update that brings a newer kernel. The DS4 and DualSense drivers have had
rumble in every configuration checked, 5.4 to 6.12.

## The whole chain on Android 14 (simulated)

The app from this branch, with the driver built for x86_64, on Google's Android 14 emulator image with
SELinux enforcing. The app connected to ADB on port 5555, so the driver ran as the shell user. A test
program vibrated the virtual controller with the API that games use. The pad was a simulated Bluetooth
DualShock 4.

| Virtual controller | Game asked for (strong/weak) | Pad received |
| :--- | :--- | :--- |
| Xbox One | 200/100 for 1.5 s | 198/99 for 1.5 s |
| Xbox One | 0/255 for 1 s | 0/252 for 1 s |
| Xbox One | 180/0 for 7 s | 178/0 for 5 s, then off (the "stuck motors" guard at its default 5 s) |
| DualShock 4, same ids as the pad, guard off | 200/100, 0/255 | 200/100, 0/255 |
| DualShock 4, same ids as the pad, guard off | 180/0 for 7 s | 180/0 for 7 s, no gap |

## GameSir modes over Bluetooth

| Mode | Light | Keys | Rumble on Android |
| :--- | :--- | :--- | :--- |
| Android (default) | yellow | Logo/Home + A | none |
| Switch | red | Logo + Y (users: Capture + Y) | yes on kernels with `NINTENDO_FF` (*simulated*); no user report yet. Triggers become on/off |
| DS4 | blue | Home + B (users: Capture + B) | yes (*user reports*, *simulated*) |
| G-Touch | cyan | Capture + Menu | not relevant |

GameSir removed DS4 mode "due to licensing terms" in G8+ firmware 5.02 and X5s firmware 5.01. Its app can
install an older version (Firmware Upgrade > Other Version), but 5.02 also fixes pairing with Android 17,
so nobody should be told to downgrade without knowing that.

## Commands GameSir pads understand

- **USB, Android mode (G8+ MFi 3537:0112):** a second, vendor HID interface takes
  `04 <L strength> <L duration> <R strength> <R duration>` in 64 bytes. Reported working on a G8+ MFi in
  RamazanKara/nightjar#307 and #326. Prototyped here as `GameSirVendorRumble`; not tested on hardware by us.
  Claiming that interface can make the pad reconnect to Android, so the bridge claims it once, before it
  opens the pad's input.
- **Other models, from SDL's driver:** `A2 03 <low> <high>`; the G7 Pro over Bluetooth (3537:1022) takes
  `03 0F 00 00 <low> <high>`.
- **G8+ / X5s over Bluetooth in Android mode:** unknown.

## If Android mode itself is ever to rumble

| Path | Without root? | Status |
| :--- | :--- | :--- |
| `/dev/hidrawN` | No | `0660 system:system` since Android 15, and SELinux gives shell no access |
| `BluetoothHidHost.setReport` (hidden API) from a helper started as shell | Possibly, Android 12+ | *Source* only. Needs `BLUETOOTH_CONNECT`, which shell has since Android 12. Pointless until the pad's command is known |
| `BluetoothHidHost.sendData` (hidden API) | **Do not use** | On Android 15 and 16 it can hand the Bluetooth service the wrong object type and would crash it |

## Corrections to the 18 December version

- "Linux force feedback: works without root" was wrong; see the bug above.
- hidraw nodes are not `root 0600` on current Android; they are `system:system 0660`.
- `sendData` was proposed as the way forward. It must not be called.

## What is needed from a real pad

For each result, note the controller, connection and mode, phone and Android version, and NeuroPad build.

1. **G8+ or X5s, Bluetooth, Switch mode (red light)**, with a build from this branch: does the Home tab's
   rumble test vibrate the pad? The log says "rumble: through Android" when the system has the driver.
2. **The same in DS4 mode (blue light)**, only if the pad still has it.
3. **Settings > Diagnostics report in Android mode.** The shell user may not be allowed to read the report
   descriptor, so it can be missing. Then an HCI snoop log recorded while GameSir's app runs its vibration
   test is the only way to learn the command.
