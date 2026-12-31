<div align="center">

<img src="docs/logo.svg" width="112" alt="NeuroPad logo">

# NeuroPad

**Rumble for USB gamepads on Android. No root needed.**

Controller not vibrating in Android games? NeuroPad fixes it.

[Website](https://abdullah-amr871.github.io/NeuroPad-Virtual-GamePad-Simulation/) &nbsp;·&nbsp; [Download](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/releases/latest)

[![Release](https://img.shields.io/github/v/release/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation?color=8F73FF&label=release)](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/releases)
[![Downloads](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fabdullah-amr871%2FNeuroPad-Virtual-GamePad-Simulation%2Fstats%2Fbadge.json)](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/tree/stats)
[![Build](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/actions/workflows/android.yml/badge.svg)](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/actions/workflows/android.yml)
[![Android](https://img.shields.io/badge/Android-7.0%2B-34D399?logo=android&logoColor=white)](#requirements)
[![Root](https://img.shields.io/badge/root-not%20required-2CD5EE)](#how-it-gets-system-access)
[![License](https://img.shields.io/badge/license-MIT-blue)](LICENSE)
[![XERJ Corpus Hub contributor](https://hub.xerj.org/contributors/abdullah-amr871/badge.svg)](https://hub.xerj.org/contributors/abdullah-amr871)

</div>

Plug a USB-C gamepad into an Android phone and the buttons work, but the **vibration never does**: Android does not pass rumble on to most USB controllers. NeuroPad fixes that. It shows games a **virtual controller** (Xbox or PlayStation) that Android fully supports, feeds it with your gamepad, and sends the rumble of the game back to the motors of the real pad.

For rumble you need an **Xbox-mode (XInput) or Xbox gamepad on a USB cable**. Confirmed on the **GameSir G8 Plus (MFi)**, the **GameSir Nova Lite** and the **Razer Kishi Ultra**. [Bluetooth gamepads](#bluetooth-gamepads) work too, for buttons and sticks.

<p align="center">
  <img src="docs/screenshots/home_setup.png" width="24%" alt="Play tab on the first start: set up the connection">
  <img src="docs/screenshots/connection_choice.png" width="24%" alt="Choosing how to connect">
  <img src="docs/screenshots/controller.png" width="24%" alt="Xbox and PlayStation controller types, and the live gamepad test">
  <img src="docs/screenshots/home.png" width="24%" alt="NeuroPad is on">
</p>

<p align="center">
  <img src="docs/screenshots/home_landscape.png" width="49%" alt="Play tab held sideways">
  <img src="docs/screenshots/controller_landscape.png" width="49%" alt="Gamepad tab held sideways">
</p>

## Contents

- [What is new in 3](#what-is-new-in-3)
- [What it does](#what-it-does)
- [Download](#download)
- [Set up](#set-up)
- [Confirmed controllers](#confirmed-controllers)
- [Controllers that should work](#controllers-that-should-work-over-usb-not-confirmed-yet)
- [Controller types](#controller-types)
- [How it works](#how-it-works)
- [FAQ](#faq)
- [Build from source](#build-from-source)
- [License](#license)

## What is new in 3

- **Rumble for wired Xbox One and Xbox Series controllers** (3.0.2), such as the 8BitDo Ultimate C for Xbox. Not confirmed on a real controller yet, so [reports are welcome](#controllers-that-should-work-over-usb-not-confirmed-yet).
- **Report an issue** (3.0.2). Writes an email with everything needed to find a problem. You see it before it is sent.
- **Says when there is an update** (3.0.1). A notice on the Play tab when a newer version is out, and a check in **Settings > Updates**.
- **Port 5555 without a computer.** On Android 11 and newer, NeuroPad opens port 5555 on the phone by itself. After that you play without Wi-Fi, until the phone restarts.
- **A connection that stays.** Changing an option no longer drops it. It ends when you close the port or the phone restarts.
- **A new design.** Three tabs instead of five, one next step at a time, a new logo, and the Xbox and PlayStation logos on the controller types.
- **You choose.** No connection and no controller type is preselected; the app asks, one step after the other.
- **A live gamepad test** that draws a mobile gamepad and lights up every button, stick and trigger you use.
- **Full screen**, also around the camera.
- **Fixed:** a virtual controller that could stay behind after turning NeuroPad off, gamepad presses that also pressed buttons in the app, and a pairing notification that stayed invisible on Android 13 and newer.

The full list is in the [changelog](CHANGELOG.md).

## What it does

- **Rumble over USB.** Games vibrate the virtual controller; NeuroPad plays it on your gamepad within a few milliseconds.
- **Bluetooth gamepads too**, for buttons and sticks. The driver reads them and hides them from games, which then see one controller and no press twice. For rumble, use the cable ([why](#bluetooth-gamepads)).
- **Five controller types.** Xbox 360, Xbox One, Xbox Series, DualShock 4 and DualSense, with the matching button prompts in games.
- **No root.** The app talks to the phone's own ADB service on `127.0.0.1`. Root is supported too, if you have it.
- **No computer needed on Android 11+.** The app pairs with the phone once and installs its own driver.
- **Phone vibration on the gamepad.** For games that only vibrate the phone, that vibration is sent to the gamepad, split across the heavy and light motor.
- **Vibrate the phone too.** Plays game rumble on the phone's own motor, for gamepads that cannot rumble.
- **Button remapping.** Default, Nintendo (A/B and X/Y swapped) or a fully custom layout, including back paddles.
- **Live gamepad test, rumble test and a report** to see what arrives and why something does not.
- **Report an issue** opens your email app with that report attached.
- **Follows the gamepad.** NeuroPad turns off when the gamepad disconnects and can turn on by itself when it connects.
- **Made for the grip.** The app turns sideways while a gamepad is connected, and then uses the whole screen.
- **Says when there is an update**, on the Play tab and in **Settings > Updates**.
- **Quick Settings tile** to turn NeuroPad on and off from inside a game.

## Download

**[Download NeuroPad 3.0.2](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/releases/tag/v3.0.2)** &nbsp;·&nbsp; [all releases](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/releases)

| File | Use it when |
| :--- | :--- |
| `NeuroPad_3.0.2_OneClick_Installer.zip` | You have a computer nearby. Installs everything with one double-click. |
| `NeuroPad_3.0.2.apk` | You want to install straight on the phone, tablet or TV. |

Version 3.0.2 installs over 3.0.1, 3.0.0, 2.1.3 and 2.1.2 and keeps your settings. From 2.1.1 or older, uninstall first: those were signed with another key.

## Requirements

- An **ARM** phone, tablet, Android TV or TV box (64-bit or 32-bit) with USB host (OTG) support.
- Android 7.0 or newer. Setup without a computer needs Android 11 or newer.
- For rumble: a USB gamepad with rumble motors that speaks **XInput** (the Xbox 360 protocol). Gamepads made for Xbox One and Xbox Series use another protocol, see [below](#controllers-that-should-work-over-usb-not-confirmed-yet).

## Set up

Open NeuroPad, tap **Start setup** and choose how to connect. You need only one of these, and it is the same for USB and Bluetooth gamepads.

| | Needs | While you play | After a restart |
| :--- | :--- | :--- | :--- |
| **[Port 5555](#port-5555)** | Android 11+, or a computer | No Wi-Fi needed | Open the port again |
| **[Wireless debugging](#wireless-debugging)** | Android 11+ | Wi-Fi or your own hotspot | Turn Wireless debugging on |
| **[Root](#root)** | A rooted device | Nothing | Nothing |

When it says **Connected**, connect your gamepad, choose the controller type games should see, and tap **Turn on** in the Play tab.

### Port 5555

**On the phone, without a computer (Android 11+)**

1. Install `NeuroPad_3.0.2.apk`, tap **Start setup** and choose **Port 5555**.
2. Follow the steps. NeuroPad asks for USB debugging, Wi-Fi and Wireless debugging, one after the other.
3. The first time, a notification asks for the pairing code. In Developer options, tap the text **Wireless debugging**, then **Pair device with pairing code**, and type the six digits into the notification.
4. NeuroPad opens the port and connects. From now on it needs no Wi-Fi.

This part is called the **Virtual PC**: it does what a computer would do, and stops when the port is open. Leave USB debugging on, because without it Android closes the port when Wi-Fi goes off. It is new, and has been confirmed on one phone so far (Nothing Phone 2, Android 16).

**With a computer (any Android version)**

1. On the phone, open **Settings > About phone** and tap **Build number** seven times. Then enable **USB debugging** in **Developer options**. On Xiaomi phones also enable *Install via USB* and *USB debugging (Security settings)*.
2. Connect the phone to the computer and tap **Allow** on the phone.
3. Extract the installer ZIP and run it:
   - **Windows:** double-click `Install_NeuroPad.bat`
   - **macOS / Linux:** `chmod +x install_neuropad.sh && ./install_neuropad.sh`
4. Unplug the phone, open NeuroPad, choose **Port 5555** and tap **Connect**.

Android closes the port when the phone restarts. Afterwards, connect it again and run `Activate_Port_5555.bat` (or `activate_port_5555.sh`). Nothing is reinstalled.

### Wireless debugging

1. Install `NeuroPad_3.0.2.apk`, tap **Start setup** and choose **Wireless debugging**.
2. Tap **Start pairing**. In Developer options, turn on **Wireless debugging**, tap the text itself and choose **Pair device with pairing code**.
3. Type the six digits into the NeuroPad notification.

Without Wi-Fi, tap **No Wi-Fi? Use a hotspot** in the first step.

### Root

Tap **Start setup**, choose **Root** and grant superuser access. No ADB, Wi-Fi or computer is involved.

### Android TV and TV boxes

On a TV the Wireless debugging pairing code disappears as soon as you leave the dialog, and TVs show no notification to type it into. So the TV is set up **from your phone**:

1. Install `NeuroPad_3.0.2.apk` on the TV (for example with a file manager from a USB stick, or `adb install`) and on your phone.
2. On the TV, in **Settings > Device Preferences > About**, click **Build** seven times. The TV must be on **Wi-Fi**: Android switches Wireless debugging straight back off on Ethernet only (the cable can stay plugged in).
3. On the TV, open **Developer options > Wireless debugging**, turn it on and open **Pair device with pairing code**. Leave that dialog open.
4. On the phone, open NeuroPad > **Connection**, choose **A TV or TV box** and tap **Set up the TV**. Enter the TV's IP address, the pairing port and code, and the port shown under **IP address & Port**, then tap **Open port 5555 on the TV**.
5. On the TV, open NeuroPad, tap **Start setup**, choose **Port 5555** and tap **Connect**. Connect the gamepad, choose the controller type and tap **Turn on**.

This way has only been run on an emulator so far. TV reports are welcome.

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
| GameSir Nova Lite, USB cable or its 2.4 GHz dongle | Works in XInput mode, rumble included (user report) |
| GameSir G8 Plus / G8+ Galileo, Bluetooth | Input works; **no rumble** (Android exposes none for it over Bluetooth). Use the cable for rumble |
| Spinbot Arcade, Bluetooth | Input works; **no rumble** over Bluetooth (user report) |

## Controllers that should work over USB (not confirmed yet)

Nobody has confirmed these with NeuroPad yet. They have an XInput (Xbox) mode **over USB**, which is the path NeuroPad was built for, so they should work with a cable. If yours has a mode switch, set it to **Xbox / XInput / X-mode**. Tried one? Tell us in an issue, with the report from **Settings > Something not working?**, or write from the app with **Settings > Report an issue**.

**Wired controllers made for Xbox One or Xbox Series**, such as Microsoft's own on a cable and the 8BitDo Ultimate C Wired Controller for Xbox, have no such mode and need none: they speak the Xbox One / Series USB protocol. NeuroPad speaks it since 3.0.2, rumble included. Before, their buttons worked and their rumble did not. Android asks whether NeuroPad may use the controller. If its buttons do not work, unplug it, plug it in again, turn NeuroPad on and refuse that access: NeuroPad then reads it as before 3.0.2, without rumble. Please [tell us](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/discussions) how yours does.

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
| GameSir X5 Lite | No rumble motors. One report of no input at all; NeuroPad says so instead of failing silently |
| 8BitDo Ultimate Mobile | No rumble motors, Bluetooth only |

### Bluetooth gamepads

Buttons and sticks work since 2.1: pair the gamepad with the phone as usual, then turn NeuroPad on. **Rumble over Bluetooth does not work without root on Android 10 or newer yet**, whichever gamepad you have, even when the rumble test says "sent". For rumble, use a USB cable with the gamepad in XInput mode, or turn on **Settings > Vibrate the phone too**.

**Not supported yet:** gyro passthrough, two controllers at the same time, and the Nintendo Switch Pro controller on phones whose system has no Switch controller driver (NeuroPad says so when you connect one; wired support without that driver is planned).

**Console / PC controllers with rumble motors (USB cable or USB-C adapter)**

| Brand | Controllers |
| :--- | :--- |
| Microsoft | Xbox 360 wired controller, Xbox One controller, Xbox Series X/S controller, Xbox Elite Series 1 / 2 |
| GameSir | T4 Pro, T4 Kaleid, Cyclone 2 |
| Razer | Wolverine V2 / V2 Chroma / V3 |
| 8BitDo | Ultimate (wired / 2.4G), Ultimate C, Pro 2, SN30 Pro |
| Flydigi | Vader 3 / Vader 3 Pro / Vader 4 Pro, Apex 4 |
| PowerA / PDP | Wired controllers for Xbox, Rock Candy for Xbox |
| Logitech | F710 (switch on the back set to **X**) |
| Others | Any USB gamepad with rumble motors that shows up as an Xbox 360 / Xbox One controller on a PC |

Tried NeuroPad with another controller? Tell us in [Discussions](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/discussions) so it can be added here.

> **Status:** NeuroPad is made and tested on a Nothing Phone (2) with Android 16 and a GameSir G8 Plus (MFi). The other [confirmed controllers](#confirmed-controllers) come from user reports. Not confirmed on real hardware yet: root mode, Android 7, and setting up a TV from the phone. If something does not work for you, please [open an issue](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/issues) and attach the report from **Settings > Something not working? > Share report**, or tap **Settings > Report an issue** to write an email with the report attached. [Version 1.0](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/releases/tag/v1.0.0) stays available.

Tried another controller? An issue that says whether buttons and rumble worked helps the list grow.

## Controller types

Choose on the Gamepad tab what games see.

| Mode | Appears as | VID:PID | Bus | Notes |
| :---: | :--- | :---: | :---: | :--- |
| 0 | Xbox 360 Controller | `045E:028E` | USB | Most compatible. |
| 1 | Xbox Wireless Controller (Xbox One) | `045E:02FD` | Bluetooth | Trigger rumble is blended into the main motors. |
| 2 | Sony DualShock 4 | `054C:05C4` | Bluetooth | PlayStation prompts. |
| 3 | Sony DualSense (PS5) | `054C:0CE6` | USB | Uses the kernel's `hid-playstation` driver where present. |
| 4 | Xbox Series X\|S Controller | `045E:0B13` | Bluetooth | Like mode 1, with the newer product ID. |

If a game shows no rumble with one type, try another: which types can vibrate depends on the HID drivers in your phone's kernel.

## How it works

```
 USB gamepad                NeuroPad app                   Android
 -----------               ---------------               -----------
   buttons  --- USB ----->  UsbGamepadManager
                            XInputParser / GipProtocol
                            ReportBuilder  --- JSON --->  uinput_proto  --> /dev/uhid --> kernel HID driver --> games
                                                          (shell user)
   motors   <-- rumble ---  RumbleParser   <-- JSON ----  uinput_proto  <-- output reports <-- game rumble
```

1. The app claims the gamepad's interface (XInput, or Xbox One / Series) through the USB host API. That also detaches the kernel's own driver, so games do not see the pad twice.
2. A small native program, [`uinput_proto`](daemon/), creates the virtual controller through `/dev/uhid`. Only the Android *shell* user (or root) may open that device, which is why the program is started through ADB.
3. Input reports flow from the pad to the virtual controller; output (rumble) reports flow back and are written to the pad's motors.

More detail is in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

### How it gets system access

| Mode | What happens | Survives a reboot |
| :--- | :--- | :---: |
| Wireless debugging | The app pairs with the phone's ADB service like a computer would, over `127.0.0.1`. | Yes, when Wireless debugging is on |
| Port 5555 | The app connects to a port that is opened once: by the phone itself through Wireless debugging (Android 11+), or by a computer running `adb tcpip 5555`. | No, open the port again |
| Root | The driver is started with `su`. | Yes |

For this, the app connects only to `127.0.0.1`, the phone's own ADB service, and with **Set up the TV** to the TV whose address you type in. The one thing it uses the internet for is to ask GitHub, once a day, whether there is a newer version. That request says nothing about you or your phone, and you can turn it off in **Settings > Updates**.

## FAQ

**Why does my USB controller not vibrate on Android?**
Android passes the buttons of most USB gamepads to games, but not rumble. NeuroPad shows games a virtual Xbox or PlayStation controller that Android fully supports and sends the rumble back to your gamepad, so it vibrates again.

**Do I need root?**
No. Root is optional.

**I restarted the phone and NeuroPad does not turn on.**
A restart closes port 5555. Open **Connection**, choose **Port 5555** and open it again, or run the port activator on a computer. If you use Wireless debugging, switch it back on (Android turns it off when Wi-Fi drops); the app reconnects by itself.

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
Yes, for buttons and sticks. Rumble needs the USB cable unless the phone is rooted; see [Bluetooth gamepads](#bluetooth-gamepads).

**How many people use NeuroPad?**
Nobody can tell exactly, because the app does not report anything. GitHub counts the downloads of the release files, and a daily job saves that number in the [stats branch](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/tree/stats).

**My GameSir G8 Plus (MFi) is found, but it does not rumble.**
It is probably in Android / HID mode. Switch it to XInput (Xbox) mode by hand with its mode button or key combination, then reconnect it. Since 2.1.3 the app tells you when this is the case.

**Strong and weak vibration feel swapped in one game or emulator.**
Turn on **Settings > More rumble options > Swap heavy and light**. Android 12 and 13 list a gamepad's two motors in the opposite order from newer versions, so an app that goes by that order drives the wrong one, with any controller. It is off by default, because most games get it right. NeuroPad can only correct gamepads whose motors it drives: a DualShock 4 is not one of them, see [Bluetooth gamepads](#bluetooth-gamepads).

**Does it work on tablets (Lenovo Legion Tab, Legion Y700 and others)?**
Tablets work like phones: they need USB host (OTG) support, and Android 11 or newer for Wireless debugging (or Port 5555, or root). Tablet reports are welcome.

**Can an Android update break NeuroPad?**
NeuroPad uses standard Android features (Wireless debugging and the shell's access to virtual controllers). An update could restrict them, as with any app of this kind, but none has so far. If it stops connecting after a big update, pair Wireless debugging again.

**Every button press counts twice.**
Update to 2.1 or newer. Android saw the real controller next to the virtual one; the driver now hides the real one from games while NeuroPad is on.

**The right stick does nothing (Xbox 360 profile).**
Fixed in 2.1. In earlier versions the right stick of the Xbox 360 profile drove the triggers instead.

**Is it safe?**
The app is open source, needs no account and shows no ads. It uses the internet only to ask GitHub whether there is a newer version, which you can turn off. **Report an issue** opens your own email app; the report leaves your device only if you send that email. Android requires the `INTERNET` permission for any network connection, including the ones to the phone's own ADB service and to a TV you set up.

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
