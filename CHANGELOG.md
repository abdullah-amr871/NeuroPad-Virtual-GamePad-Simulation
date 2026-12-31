# Changelog

## 3.0.2

Installs over 3.0.1, 3.0.0, 2.1.3 and 2.1.2 (same signing key). From 2.1.1 or older, uninstall first.

### Added

- **Rumble for wired controllers made for Xbox One and Xbox Series**, such as the 8BitDo Ultimate C Wired
  Controller for Xbox. NeuroPad now speaks their USB protocol. Before, it could only read them through
  Android, where many phones offer no rumble for them. Not confirmed on a real controller yet.
  Android asks whether NeuroPad may use the controller; without that, its buttons work as before.
- **Report an issue**, in Settings and when NeuroPad could not start. It opens your email app with a message
  to the developer and the diagnostics report attached. Nothing is sent until you send the email.
- **Settings > More rumble options > Swap heavy and light**, off by default, for games and emulators that
  mix up a gamepad's two motors.
- The report also has the last crash and how Android ended the app before, and says what each USB device speaks.

### Changed

- The report no longer contains network or Bluetooth addresses.

### Fixed

- A controller on a cable keeps its own name when NeuroPad is turned on, instead of the one of Android's
  driver ("Generic X-Box pad").
- No more advice to switch the mode of a controller that has no modes.
- With a second controller connected over Bluetooth, NeuroPad also uses the one on the cable when that is
  one made for Xbox One or Xbox Series.

## 3.0.1

Installs over 3.0.0, 2.1.3 and 2.1.2 (same signing key). From 2.1.1 or older, uninstall first.

### Added

- **Says when there is an update.** The Play tab shows a notice when a newer version is out, and
  **Settings > Updates** says whether you have the newest one. NeuroPad asks GitHub once a day when
  it is opened. The request says nothing about you or your phone, and it can be turned off.

## 3.0.0

Installs over 2.1.2 and 2.1.3 (same signing key). From 2.1.1 or older, uninstall first. The experimental
Bluetooth rumble of 2.1.4-beta.1 is not part of this version.

### New design

- **One step at a time.** The Play tab shows what to do now, with one button: set up the connection,
  connect the gamepad, turn NeuroPad on. The setup asks how you want to connect, with no way
  preselected, and then opens only the step that is next.
- **Nothing is chosen for you.** What games see your gamepad as is now a step of its own, asked once,
  after the connection and the gamepad. If you never changed it before, NeuroPad asks once after the update.
- Uses the whole screen, also next to the camera, and hides the system bars when held sideways.
- Three tabs instead of five: Play, Gamepad and Settings. Rarely used options are folded away.
- New logo, and controller types with the Xbox and PlayStation logos.
- The live test shows a mobile gamepad, with every button, stick and trigger.

### Added

- **Virtual PC:** opens port 5555 on the Android device itself, without a computer (Android 11+).
- "Connect" is all that is left to do when port 5555 is already open.
- A command log with a Copy button for each step of the Virtual PC.
- A donation reminder when the app is opened.

### Changed

- The connection stays until port 5555 is closed or the device restarts, whichever option is selected,
  and NeuroPad uses any connection that works.
- Bluetooth gamepads are recognised in the self-check, and gamepads without rumble get advice that
  fits how they are connected.

### Fixed

- **The notification for the pairing code stayed invisible** on Android 13 and newer after a fresh
  install, because the app never asked for the notification permission.
- **A virtual controller could stay behind** when NeuroPad was turned off within the first seconds
  of turning on, and NeuroPad then took it for a real gamepad.
- **The gamepad pressed buttons in NeuroPad** while it was on: A could turn it off again and B left
  the app. On a phone or tablet its presses now only reach the game.
- The main button is always in view on small phones held sideways.
- The README and the website said that Bluetooth gamepads rumble when Android's driver supports it.
  Without root that is not so on Android 10 and newer; both now say to use the cable.
- On Android 7 the second way of sending USB rumble used a call that only exists from Android 8.

## 2.1.3

Signed with the same key as 2.1.2, so it installs over 2.1.2. From 2.1.1 or older, uninstall first.

### Fixed

- **Controllers in a mode NeuroPad cannot read** (no XInput mode, and not listed by Android as a
  gamepad, as reported for the GameSir X5 Lite) were read as XInput anyway, so no input worked.
  NeuroPad now says the controller is in a mode it cannot read and how to switch it, or asks for
  the diagnostics report.
- **GameSir G8 Plus (MFi) and other pads left in Android / HID mode** on a cable now get the right
  advice on the Home tab: switch to XInput mode for rumble (2.1.2 said to use a USB cable).
- **Nintendo Switch Pro Controller** on a phone without a Switch controller driver: NeuroPad now
  explains this instead of failing.

### Added

- The rumble test result is shown under the test buttons: sent, not possible over this
  connection, or refused by the controller.
- The diagnostics report shows which input path is used, the HID devices with their report
  descriptors and the permissions of their raw HID nodes, to help add controllers and Bluetooth rumble.
- README: the controller list is split into confirmed, should work over USB, input only (no
  rumble motors) and Bluetooth; the original G8 Galileo and the X5 Lite are listed as input only.
  New FAQ entries for XInput mode, tablets and Android updates.

## 2.1.2

**New signing key.** The keys that signed earlier releases are no longer available, so 2.1.2
is signed with a new one. Android only installs an update signed with the same key, so if you
have any earlier NeuroPad installed, **uninstall it first**, then install 2.1.2. You will need
to pair Wireless debugging again. Later updates install over 2.1.2 normally.

### Added

- **Says when a controller cannot rumble.** Bluetooth controllers whose Android driver offers
  no rumble (GameSir G8 Plus / G8+ Galileo, Spinbot Arcade and others in Bluetooth mode), and
  USB pads in a mode without a rumble endpoint, now get a note on the Home tab with a switch for
  "Rumble on the phone too", instead of only a line in the log
  ([#17](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/issues/17),
  [#23](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/issues/23)).

### Fixed

- **Bluetooth rumble was capped at 5 seconds** by the driver, whatever the stuck-rumble guard in
  Settings said. It now follows that setting, as USB rumble does.
- **A second controller of the same model was hidden** while the first one was bridged over USB.
  Only the USB controller is hidden now.
- **Rumble on Android 7.0 and 7.1** when a phone refuses the usual USB transfer: the fallback
  that 2.0.5 added now works there too.
- **First inputs could be lost** right after the virtual controller was created. The driver now
  waits until the kernel has started the device.
- **Rumble on the phone too** stops when *Vibrate input devices* is switched on while the bridge
  runs (Android would send that vibration back to the controller).
- **TV setup from a phone:** a wrong IP address or port no longer hangs, and a port 5555 that did
  not open is no longer reported as success. The app now checks that it can connect to port 5555.
- README: the controller list now says which controllers are confirmed, and that rumble over
  Bluetooth depends on the phone.

## 2.1.1

### Fixed

- **"Not connected" right after pairing with Wireless debugging.** The app tried to connect
  only once after pairing, often before Android was ready, sometimes on the port from the
  last time Wireless debugging was on, and only wrote the failure to the log. It now retries
  for a few seconds with the current port, connects by itself when you come back to the
  app, and says on the Connection tab why it could not connect.

## 2.1.0

### Added

- **Bluetooth controllers**
  ([#17](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/issues/17)).
  Controllers that Android already drives itself, over Bluetooth or over USB in DirectInput /
  Android / Switch mode, can now be bridged. The driver reads them from `/dev/input`, takes
  them over from Android so games only see the virtual controller, and plays rumble on them
  when Android's driver for the controller supports it.
- **Set up a TV from your phone**
  ([#16](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/issues/16)).
  Connection > "Set up a TV from this phone" pairs with the TV's Wireless debugging and opens
  port 5555 on it, so no computer or Termux is needed and the pairing code no longer has to be
  typed on the TV.
- A warning when Wireless debugging cannot stay on because the device is not on Wi-Fi (for
  example a TV on Ethernet), and hints for TVs on the Connection tab.
- README: Android TV setup from a phone, and the Termux / computer commands as an alternative.

### Fixed

- **Right stick not working in Xbox 360 mode.** The driver moved the right stick onto the axes
  that Android's Xbox 360 layout reads as the triggers, so the right stick moved the triggers
  and the triggers did nothing. The Xbox 360 profile now keeps the standard layout.
- **Double button presses.** When a gamepad also showed up as a regular Android input device
  (a second HID interface, or a Bluetooth connection), games saw it next to the virtual
  controller and every press arrived twice. The driver now hides that device while the bridge
  runs.

## 2.0.5

### Added

- **32-bit ARM and Android TV support**
  ([#14](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/issues/14)).
  The app now installs on `armeabi-v7a` devices, such as TVs and TV boxes that run a
  32-bit Android on a 64-bit CPU, and ships a 32-bit build of the driver. It shows up in
  the Android TV launcher and no longer requires a touchscreen.

### Fixed

- **No rumble on some phones, even with the rumble test.** NeuroPad now sends the pad the
  same start-up command as the kernel's Xbox driver when it connects (some pads ignore
  rumble until they get it), and falls back to USB requests when a phone refuses the usual
  transfer. Failed rumble commands, and pads without a rumble endpoint, are now written to
  the activity log and the diagnostics report.

## 2.0.4

Confirmed on a Nothing Phone (2) with the GameSir G8 Plus (MFi).

### Added

- **Rumble on the phone too** (Settings > Rumble). Plays game rumble on the phone's own
  vibration motor as well, for gamepads without rumble motors
  ([#8](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/issues/8)).
  It pauses itself while Android's "Vibrate input devices" is on, because Android would
  send that vibration straight back to the virtual controller.

### Fixed

- The README listed the 8BitDo Ultimate Mobile as a controller with rumble. It has no rumble
  motors and connects over Bluetooth only, so it was removed
  ([#8](https://github.com/abdullah-amr871/NeuroPad-Virtual-GamePad-Simulation/issues/8)).

## 2.0.3

### Added

- **Support tab.** A new tab with Ko-fi and PayPal donation links, what donations pay for,
  and free ways to help (starring the repo, reporting your controller). A small card on the
  Home screen leads to it.

### Fixed

- **Bottom bar labels wrapped onto two lines** (for example "Connection") on narrow phones.
  Labels now always stay on one line.

## 2.0.2

### Fixed

- **Installer stopped with "more than one device/emulator".** When the phone was listed
  twice (USB and Wi-Fi ADB) or an emulator was running, `adb` refused to pick one and the
  installer reported a confusing empty phone state. The installer and the port activator
  now choose the USB device themselves and wait for the "Allow" prompt.

## 2.0.1

First version that was run on real hardware: a Nothing Phone (2) on Android 16 with a GameSir
G8 Plus (MFi). Input, the virtual controller and rumble were confirmed there.

### Fixed

- **Launcher taps, keyboard clicks and notifications rumbled the gamepad.** With "vibrate
  input devices" enabled (the default on Nothing phones) Android forwards every phone
  vibration to a connected controller. 1.0 muted the system ones; 2.0.0 dropped that by
  mistake. It is back, now based on the caller named in the vibration log, and it expires by
  itself instead of sticking until another app vibrates.
- **Weak, late rumble from short effects.** Games send ticks of 10-20 ms that a phone motor
  can play but a gamepad motor cannot. Pulses are now stretched to at least 80 ms.
- **Stuttering during long rumbles.** Long effects arrive as ~100 ms pulses separated by
  gaps of a few milliseconds. Those gaps are bridged instead of being passed to the motors.
- Vibration requests are now recognised on Android 13+ (`VibratorManagerService` lines).

### Changed

- **The bridge follows the gamepad.** It stops by itself when the gamepad is unplugged, so
  no ghost controller stays visible to games, and it refuses to start while none is
  connected. Optionally it also starts by itself when the gamepad is plugged in.
- **Adaptive layout.** Every screen uses two panes from 600 dp of width (landscape,
  foldables, tablets) and a single column otherwise.

### New

- Settings > Controls > **Start when the gamepad is plugged in**.
- Settings > Rumble > **Shortest rumble** (Off, 40, 80, 120, 200 ms).
- Settings > Rumble > **Ignore system vibration**.
- The app turns to landscape while a gamepad is plugged in, with the navigation on a side
  rail, so it can be used with the phone sitting in the grip.

## 2.0.0

A complete rewrite. Version 1.0 was distributed as a patched binary; 2.0 is built from the
source in this repository. Every feature of 1.0 is still there.

Version 2 installs as a new app (`io.github.abdullahamr871.neuropad`). The installer removes
the 1.0 app (`com.g8.driver`); settings are not carried over.

> 2.0.0 was verified with unit tests and JVM-rendered screens only. Use 2.0.1 or newer.

### New

- New interface in Jetpack Compose: Home, Controller, Connection and Settings tabs.
- Live view of the controller (sticks, triggers, buttons) and rumble meters.
- Rumble test buttons that drive the motors directly, without a game.
- The app installs its own driver over ADB, so Wireless debugging users no longer need a
  computer at all.
- Adjustable rumble strength (1.0 had a fixed 4x gain).
- Adjustable stuck-motor guard, fallback thresholds and smoothing (the settings existed in
  1.0 but had no screen).
- Switch for the Select + Start = Home shortcut.
- Quick Settings tile to start and stop the bridge.
- Automatic reconnect (three attempts) when the link to the driver drops.
- Diagnostics checklist and a report that can be shared from the app.
- New name on the launcher ("NeuroPad"), new icon.

### Fixed

- **Long rumbles were cut after 0.5 s.** The watchdog stopped the motors 500 ms after the
  last report, but the kernel only reports when an effect starts or stops. The guard is now
  5 s by default and can be changed or turned off.
- **Rumble went silent after any system vibration.** A keyboard click or notification muted
  controller rumble until some app vibrated the phone again. System haptics now only mute
  the phone-vibration fallback.
- **The fallback replayed old vibrations at start.** The log reader started at the beginning
  of the log buffer instead of "now".
- **Possible crash on Android 14** when asking for USB permission (mutable PendingIntent on
  an implicit intent).
- **Phantom M2 paddle.** Every press of A was also read as the M2 back paddle.
- **Mice and keyboards could be grabbed.** Any USB device from a list of vendors (Logitech,
  Razer, ...) was treated as a gamepad. Those now need a vendor-specific interface.
- **Wrong Wireless debugging port.** Ports announced by other phones on the same Wi-Fi were
  picked up. Only services of this device are used now.
- **Driver errors were reported as success.** The app sent `error`, the driver read `err`.
- **Driver could spin at 100 % CPU** after the app went away (hang-up on stdin without
  readable data).
- **SET_REPORT requests were never answered**, leaving the kernel driver waiting five
  seconds each time.
- A waveform line with timing and amplitude lists of different length killed the fallback.
- Inverted fallback thresholds could divide by zero.
- A stuck button could remain pressed on the virtual pad after unplugging the gamepad.
- The wrong USB interface could be chosen on composite devices (the last one with any
  endpoint instead of the first with an input endpoint).

### Removed

- **Deleting `/dev/input/event*` nodes (root mode).** 1.0 removed every input node that
  looked like a gamepad to hide the physical pad. That could take unrelated devices away
  until the next reboot. Claiming the USB interface already detaches the kernel driver.
- The root-only sysfs unbind and EVIOCGRAB code paths, for the same reason and because they
  relied on hidden Android APIs.
- The alarm-based service restart, which Android 12+ rejects. The foreground service is
  sticky instead.
- Unused permissions: storage, phone state and boot completed.
- The gyro settings stub. It was never functional in 1.0.

### Technical

- Kotlin, single-activity Compose app, minSdk 24, targetSdk 34.
- Pure logic (XInput parsing, report building, rumble parsing, haptic splitting, log parsing,
  driver protocol) is separated from Android and covered by unit tests.
- HID descriptors are byte-identical to 1.0.
- The driver greets the app with its version and confirms device creation, so failures
  produce a real error message.
- The driver shrank from 2.8 MB to 40 KB.
- The release build is no longer debuggable and is signed with a dedicated release key.
- GitHub Actions builds the app and runs the tests on every push.

## 1.0.0

First public release: patched build of the original app with the one-click installer.
