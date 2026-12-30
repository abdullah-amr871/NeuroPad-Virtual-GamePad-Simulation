<div align="center">

<img src="docs/logo.svg" width="112" alt="NeuroPad logo">

# NeuroPad

**Rumble for USB gamepads on Android. No root needed.**

USB controller not vibrating in Android games? NeuroPad fixes it.

[Website](https://abdullah-amr871.github.io/NeuroPad-Virtual-GamePad-Simulation/) &nbsp;·&nbsp; [Download](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/releases/latest)

[![Release](https://img.shields.io/github/v/release/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation?include_prereleases&color=7C5CFF&label=download)](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/releases)
[![Downloads](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fabdullah-amr871%2FNeuroPad-Virtual-GamePad-Simulation%2Fstats%2Fbadge.json)](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/tree/stats)
[![Build](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/actions/workflows/android.yml/badge.svg)](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/actions/workflows/android.yml)
[![Android](https://img.shields.io/badge/Android-7.0%2B-34D399?logo=android&logoColor=white)](#requirements)
[![Root](https://img.shields.io/badge/root-not%20required-22D3EE)](#how-it-gets-system-access)
[![License](https://img.shields.io/badge/license-MIT-blue)](LICENSE)
[![XERJ Corpus Hub contributor](https://hub.xerj.org/contributors/abdullah-amr871/badge.svg)](https://hub.xerj.org/contributors/abdullah-amr871)

</div>

Plug a USB-C gamepad into an Android phone and the buttons work, but the **vibration never does**: Android does not pass rumble on to most USB controllers. NeuroPad fixes that. It shows games a **virtual wireless controller** (Xbox or PlayStation) that Android fully supports, feeds it with your USB gamepad, and sends every rumble the game produces back to the motors of the real pad.

Works with **XInput (Xbox-mode) USB gamepads** and, since 2.1, with **Bluetooth gamepads** and USB pads in HID mode. Confirmed on the **GameSir G8 Plus (MFi)** and the **Razer Kishi Ultra**.

<p align="center">
  <img src="docs/screenshots/home_setup.png" width="24%" alt="First start: one step at a time">
  <img src="docs/screenshots/connection.png" width="24%" alt="Guided connection setup">
  <img src="docs/screenshots/home.png" width="24%" alt="NeuroPad is on">
  <img src="docs/screenshots/controller.png" width="24%" alt="Controller types and live test">
</p>

<p align="center">
  <img src="docs/screenshots/home_landscape.png" width="49%" alt="Play tab in landscape">
  <img src="docs/screenshots/controller_landscape.png" width="49%" alt="Gamepad tab in landscape">
</p>

## Contents

- [What it does](#what-it-does)
- [Download](#download)
- [Set up](#set-up)
- [Tested controllers](#tested-controllers)
- [Supported controllers](#supported-controllers-should-work-not-tested-yet)
- [Controller profiles](#controller-profiles)
- [How it works](#how-it-works)
- [What is new in 2.0](#what-is-new-in-20)
- [FAQ](#faq)
- [Build from source](#build-from-source)
- [License](#license)

## What it does

- **Rumble over USB.** Games vibrate the virtual controller; NeuroPad plays it on your gamepad within a few milliseconds.
- **Bluetooth gamepads too.** Controllers that Android already drives (Bluetooth, or USB in DirectInput / Android mode) are read by the driver and turned into the virtual controller, so games see one consistent pad and no button is pressed twice. Rumble reaches them when their Android driver supports it.
- **Five controller profiles.** Xbox 360, Xbox One, Xbox Series, DualShock 4 and DualSense, with the matching button prompts in games.
- **No root.** The app talks to the phone's own ADB service on `127.0.0.1`. Root is supported too, if you have it.
- **No computer needed on Android 11+.** Pair once with Wireless debugging and the app installs its own driver.
- **Phone vibration on the gamepad.** For games that only vibrate the phone, that vibration is mirrored to the gamepad, split across the heavy and light motor.
- **Rumble on the phone.** Optionally plays game rumble on the phone's own motor too, for gamepads without rumble motors.
- **Button remapping.** Default, Nintendo (A/B and X/Y swapped) or a fully custom layout, including back paddles.
- **Live controller view, rumble test and diagnostics** to see exactly what arrives and why something does not.
- **Follows the gamepad.** NeuroPad turns off when the gamepad disconnects and can turn on by itself when it connects.
- **Made for the grip.** The app turns to landscape while a gamepad is connected and uses a two-pane layout on wide screens.
- **Quick Settings tile** to turn NeuroPad on and off from inside a game.

## Download

**[Download NeuroPad 2.1.3](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/releases/tag/v2.1.3)** &nbsp;·&nbsp; [all releases](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/releases)

| File | Use it when |
| :--- | :--- |
| `NeuroPad_2.1.3_OneClick_Installer.zip` | You have a computer nearby. Installs everything with one double-click. |
| `NeuroPad_2.1.3.apk` | You want to install straight on the phone (Android 11+, Wireless debugging). |

## Requirements

- An **ARM** phone, tablet, Android TV or TV box (64-bit or 32-bit) with USB host (OTG) support.
- Android 7.0 or newer. Setup without a computer needs Android 11 or newer.
- A USB gamepad that speaks **XInput** (the Xbox 360 protocol).

## Set up

### Option A: with a computer (any Android version)

1. On the phone, open **Settings > About phone** and tap **Build number** seven times. Then enable **USB debugging** in **Developer options**. On Xiaomi phones also enable *Install via USB* and *USB debugging (Security settings)*.
2. Connect the phone to the computer and tap **Allow** on the phone.
3. Extract the installer ZIP and run it:
   - **Windows:** double-click `Install_NeuroPad.bat`
   - **macOS / Linux:** `chmod +x install_neuropad.sh && ./install_neuropad.sh`
4. Unplug the phone, plug the gamepad into it, open **NeuroPad** and tap **Turn on**.

Android closes the ADB port when the phone reboots. Afterwards, connect it again and run `Activate_Port_5555.bat` (or `activate_port_5555.sh`). Nothing is reinstalled.

**No computer at hand (Android 11+)?** In the app, tap **Start setup** and choose **Port 5555**. NeuroPad asks for USB debugging, Wi-Fi and Wireless debugging one after the other, and shows a notification for the pairing code the first time. It then opens port 5555 on its own phone and switches this "Virtual PC" off. The port then keeps working without Wi-Fi, also after closing the app, until the next reboot. Leave USB debugging on: without it Android closes the port when Wi-Fi goes off. This is new and has been tried on one phone so far.

### Option B: on the phone only (Android 11+)

1. Install `NeuroPad_2.1.3.apk`.
2. Tap **Start setup**, choose **Wireless debugging** and tap **Start pairing**.
3. In Developer options, enable **Wireless debugging**, tap the text itself and choose **Pair device with pairing code**.
4. Type the six digit code into the NeuroPad notification.
5. Go back to NeuroPad, connect the gamepad and tap **Turn on**.

Wireless debugging needs a Wi-Fi connection. Without one, tap **No Wi-Fi? Use a hotspot** in the first step.

### Option C: rooted phones

Tap **Start setup**, choose **Root** and grant superuser access. No ADB, Wi-Fi or computer is involved.

### Option D: Android TV and TV boxes

On a TV the Wireless debugging pairing code disappears as soon as you leave the dialog, and TVs show no notification to type it into. So the TV is set up **from your phone**:

1. Install `NeuroPad_2.1.3.apk` on the TV (for example with a file manager from a USB stick, or `adb install`) and on your phone.
2. On the TV, in **Settings > Device Preferences > About**, click **Build** seven times. The TV must be on **Wi-Fi**: Android switches Wireless debugging straight back off on Ethernet only (the cable can stay plugged in).
3. On the TV, open **Developer options > Wireless debugging**, turn it on and open **Pair device with pairing code**. Leave that dialog open.
4. On the phone, open NeuroPad > **Connection**, choose **A TV or TV box** and tap **Set up the TV**. Enter the TV's IP address, the pairing port and code, and the port shown under **IP address & Port**, then tap **Open port 5555 on the TV**.
5. On the TV, open NeuroPad, tap **Start setup**, choose **Port 5555** and tap **Connect**. Connect the gamepad and tap **Turn on**.

Port 5555 closes when the TV restarts; repeat step 4 (the pairing is remembered, so the pairing fields can stay empty). Older TVs that have a **Network debugging** (or **ADB debugging**) switch can use that instead.

<details>
<summary>Without NeuroPad on a phone: Termux or a computer</summary>

The same thing from Termux on an Android phone (`pkg upgrade && pkg install android-tools`) or from a computer with `adb`:

```bash
adb pair <TV-IP>:<pairing port>      # type the code shown on the TV
adb connect <TV-IP>:<port under "IP address & Port">
adb -s <TV-IP>:<port> tcpip 5555
```

If `adb` in Termux fails with a linker error, run `pkg upgrade` first.

</details>

## Confirmed controllers

| Controller | Status |
| :--- | :--- |
| GameSir G8 Plus (MFi), USB | Works, rumble included (Nothing Phone 2, Android 16). Switch it to **XInput mode** by hand; in Android / HID mode it has no rumble |
| Razer Kishi Ultra, USB | Works (two user reports) |
| Spinbot Arcade, USB | Works, rumble included (user report) |
| GameSir G8 Plus / G8+ Galileo, Bluetooth | Input works; **no rumble** (Android exposes none for it over Bluetooth). Use the cable for rumble |
| Spinbot Arcade, Bluetooth | Input works; **no rumble** over Bluetooth (user report) |

## Controllers that should work over USB (not confirmed yet)

Nobody has confirmed these with NeuroPad yet. They have an XInput (Xbox) mode **over USB**, which is the path NeuroPad was built for, so they should work with a cable. If yours has a mode switch, set it to **Xbox / XInput / X-mode**. Tried one? Tell us in an issue, with the report from **Settings > Something not working?**.

**Mobile (phone clamp) controllers with rumble motors**

| Brand | Controllers |
| :--- | :--- |
| GameSir | X2 Pro (Xbox edition), X3 Pro, X4 Aileron |
| Razer | Kishi V2 Pro, Kishi V3 Pro |
| EasySMX | M20 in XInput mode (one report of it not working, not diagnosed yet) |

**Input only: no rumble motors**

These can be used as controllers, but have nothing to rumble. Turn on **Settings > Vibrate the phone too** to feel rumble in the phone instead.

| Controller | Notes |
| :--- | :--- |
| GameSir G8 Galileo (original, not the G8 Plus) | No rumble motors |
| GameSir X5 Lite | No rumble motors. One report of no input at all; support is being added (2.1.3 says so instead of failing silently) |
| 8BitDo Ultimate Mobile | No rumble motors, Bluetooth only |

**Bluetooth controllers** work since 2.1. Pair the controller with the phone as usual, then turn NeuroPad on. Rumble reaches a Bluetooth controller only if Android's own driver for it supports rumble (Xbox and PlayStation pads do, most phone-clamp controllers in Bluetooth mode do not); for the others, **Vibrate the phone too** still works. The Play tab says so when your controller cannot rumble over its connection.

**Not supported yet:** gyro passthrough, two controllers at the same time, and the Nintendo Switch Pro controller on phones whose system has no Switch controller driver (NeuroPad says so when you connect one; wired support without that driver is planned for 2.2).

**Console / PC controllers with rumble motors (USB cable or USB-C adapter)**

| Brand | Controllers |
| :--- | :--- |
| Microsoft | Xbox 360 wired controller, Xbox One controller, Xbox Series X/S controller, Xbox Elite Series 1 / 2 |
| GameSir | T4 Pro, T4 Kaleid, Nova Lite, Cyclone 2 |
| Razer | Wolverine V2 / V2 Chroma / V3 |
| 8BitDo | Ultimate (wired / 2.4G), Ultimate C, Pro 2, SN30 Pro |
| Flydigi | Vader 3 / Vader 3 Pro / Vader 4 Pro, Apex 4 |
| PowerA / PDP | Wired controllers for Xbox, Rock Candy for Xbox |
| Logitech | F710 (switch on the back set to **X**) |
| Others | Any USB gamepad with rumble motors that shows up as an Xbox 360 / Xbox One controller on a PC |

Tried NeuroPad with another controller? Tell us in [Discussions](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/discussions) so it can be added here.

> **Status of 2.0:** version 2.0 is a full rewrite. It has been run on one phone so far (Nothing Phone 2, Android 16, Port 5555 mode) with the GameSir G8 Plus (MFi). Other phones, the Wireless debugging setup and root mode have not been tried on hardware yet. If something does not work for you, please [open an issue](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/issues) and attach the report from **Settings > Something not working? > Share report**. [Version 1.0](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/releases/tag/v1.0.0) stays available.

Tried another controller? An issue that says whether buttons and rumble worked helps the list grow.

## Controller profiles

| Mode | Appears as | VID:PID | Bus | Notes |
| :---: | :--- | :---: | :---: | :--- |
| 0 | Xbox 360 Controller | `045E:028E` | USB | Most compatible. The default. |
| 1 | Xbox Wireless Controller (Xbox One) | `045E:02FD` | Bluetooth | Trigger rumble is blended into the main motors. |
| 2 | Sony DualShock 4 | `054C:05C4` | Bluetooth | PlayStation prompts. |
| 3 | Sony DualSense (PS5) | `054C:0CE6` | USB | Uses the kernel's `hid-playstation` driver where present. |
| 4 | Xbox Series X\|S Controller | `045E:0B13` | Bluetooth | Like mode 1, with the newer product ID. |

If a game shows no rumble with one profile, try another: which profiles expose a vibrator depends on the HID drivers in your phone's kernel.

## How it works

```
 USB gamepad                NeuroPad app                   Android
 -----------               ---------------               -----------
   buttons  --- XInput -->  UsbGamepadManager
                            XInputParser
                            ReportBuilder  --- JSON --->  uinput_proto  --> /dev/uhid --> kernel HID driver --> games
                                                          (shell user)
   motors   <-- rumble ---  RumbleParser   <-- JSON ----  uinput_proto  <-- output reports <-- game rumble
```

1. The app claims the gamepad's XInput interface through the USB host API. That also detaches the kernel's own driver, so games do not see the pad twice.
2. A small native program, [`uinput_proto`](daemon/), creates the virtual controller through `/dev/uhid`. Only the Android *shell* user (or root) may open that device, which is why the program is started through ADB.
3. Input reports flow from the pad to the virtual controller; output (rumble) reports flow back and are written to the pad's motors.

More detail is in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

### How it gets system access

| Mode | What happens | Survives a reboot |
| :--- | :--- | :---: |
| Wireless debugging | The app pairs with the phone's ADB service like a computer would, over `127.0.0.1`. | Yes, when Wireless debugging is on |
| Port 5555 | The app connects to a port that is opened once: by the phone itself through Wireless debugging (Android 11+), or by a computer running `adb tcpip 5555`. | No, open the port again |
| Root | The driver is started with `su`. | Yes |

Nothing is sent off the device. The only network connections the app makes are to `127.0.0.1`.

## What is new in 2.0

Version 1.0 only existed as a patched binary. Version 2.0 is a from-scratch, open-source rewrite in Kotlin with every 1.0 feature carried over.

- **New interface:** four clear tabs, a live picture of your controller, rumble meters and a test button.
- **Setup without a computer:** the app installs its driver over its own ADB link.
- **Long rumbles are no longer cut off.** 1.0 stopped every vibration after half a second.
- **Rumble no longer goes missing** after a notification or keyboard vibration.
- **Adjustable strength**, stuck-motor guard and fallback thresholds.
- **Safer:** 1.0 could delete unrelated input devices on rooted phones until the next reboot. That code is gone.
- **Clear error messages** instead of a silent "Disconnected", automatic reconnect, and a shareable diagnostics report.

The full list, including every bug fixed, is in the [changelog](CHANGELOG.md).

## FAQ

**Why does my USB controller not vibrate on Android?**
Android passes the buttons of most USB gamepads to games, but not rumble. NeuroPad shows games a virtual Xbox or PlayStation controller that Android fully supports and sends the rumble back to your gamepad, so it vibrates again.

**Do I need root?**
No. Root is optional.

**I restarted the phone and NeuroPad does not turn on.**
In *Port 5555* mode, open the port again on the Connection page, on the phone or with the port activator on a computer. In *Wireless debugging* mode, switch Wireless debugging back on (Android turns it off when Wi-Fi drops); the app reconnects by itself.

**The gamepad works but there is no rumble in my game.**
Tap **Test rumble** first. If the pad vibrates, the hardware path is fine: try another controller type on the Gamepad tab, and check **Settings > Something not working?** to see whether rumble commands arrive at all. Some games simply have no controller rumble; for those, keep **Send phone vibration to the gamepad** on (**Settings > More rumble options**).

**The rumble is too weak or too strong.**
Change **Settings > Rumble > Strength**. If short effects are hard to feel, raise **Shortest rumble** under **More rumble options**.

**The buttons A/B (or X/Y) are swapped.**
XInput gamepads report buttons by position, not by the letter on the cap. If your caps are in the Nintendo arrangement, choose the **Nintendo** layout on the Gamepad tab.

**My gamepad has no rumble motors. Can the phone vibrate instead?**
Yes. Turn on **Settings > Vibrate the phone too**. Keep Android's *Vibrate input devices* (Developer options) off for this, otherwise Android sends the vibration to the controller.

**The gamepad vibrates when I type or tap in the launcher.**
Android forwards all phone vibration to a connected controller. Keep **Settings > More rumble options > Only rumble from games** on.

**The app says the driver is not installed.**
Run the PC installer once, or use Wireless debugging so the app can install it.

**Does it work with Bluetooth gamepads?**
Yes, since 2.1. Pair the controller in Android's Bluetooth settings, then turn NeuroPad on. The driver takes the controller over from Android, so games only see the virtual controller. Whether it rumbles depends on Android's driver for that controller; the app's log says so when it cannot.

**My GameSir G8 Plus (MFi) is found, but it does not rumble.**
It is probably in Android / HID mode. Switch it to XInput (Xbox) mode by hand with its mode button or key combination, then reconnect it. Since 2.1.3 the app tells you when this is the case.

**Does it work on tablets (Lenovo Legion Tab, Legion Y700 and others)?**
Tablets work like phones: they need USB host (OTG) support, and Android 11 or newer for Wireless debugging (or Port 5555, or root). Tablet reports are welcome.

**Can an Android update break NeuroPad?**
NeuroPad uses standard Android features (Wireless debugging and the shell's access to virtual controllers). An update could restrict them, as with any app of this kind, but none has so far. If it stops connecting after a big update, pair Wireless debugging again.

**Every button press counts twice.**
Update to 2.1. Android saw the real controller next to the virtual one; the driver now hides the real one from games while NeuroPad is on.

**The right stick does nothing (Xbox 360 profile).**
Fixed in 2.1. In earlier versions the right stick of the Xbox 360 profile drove the triggers instead.

**Is it safe?**
The app is open source, needs no account, shows no ads and does not talk to the internet. The `INTERNET` permission is required for the loopback connection to ADB.

## Build from source

```bash
git clone https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation.git
cd NeuroPad-Virtual-GamePad-Simulation
./gradlew :app:assembleRelease          # APK in app/build/outputs/apk/release
./gradlew :app:testDebugUnitTest        # unit tests
```

You need JDK 17 and the Android SDK (platform 35). Without a keystore the release build is signed with the debug key; see `app/build.gradle.kts` for using your own.

The prebuilt driver is checked in at `app/src/main/assets/uinput_proto`. To rebuild it you only need [Zig](https://ziglang.org/download/):

```bash
zig cc -target aarch64-linux-musl -static -O2 -s -o app/src/main/assets/uinput_proto daemon/uinput_proto.c
zig cc -target arm-linux-musleabihf -mcpu=cortex_a7 -static -O2 -s -o app/src/main/assets/uinput_proto_armv7 daemon/uinput_proto.c
```

| Path | Contents |
| :--- | :--- |
| `app/` | The Android app (Kotlin, Jetpack Compose) |
| `daemon/` | The native UHID driver (C) and its test |
| `installer/` | One-click installer scripts and a portable `adb` for Windows |
| `scripts/` | Release packaging and resource generation |
| `docs/` | Architecture notes and screenshots |

### Releases

`.github/workflows/release.yml` builds, signs and uploads a release from its tag. It runs when
a release is published, or from **Actions > Release > Run workflow**. It needs the signing
secrets listed at the top of that file, and refuses to upload an APK that is not signed with
the NeuroPad release key.

## Contributing

Bug reports, controller test results and pull requests are welcome. Please include the diagnostics report when something does not work.

## Support the project

NeuroPad is free and always will be. If it brought rumble back to your controller and you'd like to say thanks, you can buy me a coffee:

- ☕ **Ko-fi:** [ko-fi.com/abdullahamr871](https://ko-fi.com/abdullahamr871)
- 💙 **PayPal:** [paypal.me/abdullahamr871](https://paypal.me/abdullahamr871)

A ⭐ on the repo helps just as much: it lets other people with the same problem find NeuroPad.

## License

[MIT](LICENSE) © Abdullah Amr Maged.

Xbox, PlayStation, DualShock, DualSense and GameSir are trademarks of their respective owners. NeuroPad is not affiliated with or endorsed by any of them.

The app uses the [Rubik](https://github.com/googlefonts/rubik) typeface, under the SIL Open Font License 1.1.
