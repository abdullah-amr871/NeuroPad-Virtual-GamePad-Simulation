# GameSir rumble without root: research notes (18 Dec 2026)

Asked: get rumble working on GameSir pads (G8+ / G8 Plus, X5s; issue #23) where Android's driver
gives no force feedback over Bluetooth. Nothing here has run on hardware.

## What GameSir pads expect

- **USB, Android mode (G8+ MFi 3537:0112):** two HID interfaces. The gamepad interface has no
  output report; a vendor interface (usage page 0xFF7A, 64-byte reports, no report ID, interrupt OUT
  0x03 on interface 1) takes `04 <L strength> <L duration> <R strength> <R duration>`, zero-padded to
  64 bytes, duration in ~0.25 s steps. Tested from Linux by a user in RamazanKara/nightjar#307.
- **Newer GameSir pads (SDL's driver, 3537:1xxx):** a 64-byte report `A2 03 <low> <high>`, written to
  the same HID device over Bluetooth, or to interface 1 over USB.
- **G8+ over Bluetooth:** report layout unknown. It is very likely one of the two above on a vendor
  collection of the Bluetooth HID descriptor, but that needs the descriptor from a real pad
  (2.1.3's diagnostics report now includes it).

## Ways to send it

| Path | Without root? | Verdict |
| :--- | :--- | :--- |
| **USB vendor interface** (app claims only interface 1 with the USB host API) | Yes | **Prototyped** (branch `claude/sharp-thompson-qkrmnu`, `GameSirVendorRumble`). Needs a test on a G8+ MFi in Android mode |
| **Linux force feedback** (`EV_FF`, what 2.1.x uses) | Yes | Not available: hid-generic adds no FF for these pads, so Android shows no vibrator |
| **hidraw** (`/dev/hidrawN` write) | No | Nodes are `root` 0600 on stock Android and SELinux denies the shell domain; works in root mode only |
| **BluetoothHidHost.sendData / setReport** (hidden API, sends an output report over the HID interrupt / control channel) | **Possibly** | Needs `BLUETOOTH_CONNECT` + `BLUETOOTH_PRIVILEGED`. Normal apps can't hold the latter, but the **shell user does** (AOSP Shell manifest: "BLUETOOTH_PRIVILEGED is needed for testing purposes only"). So a small Java helper started as shell with `app_process` (the scrcpy / Shizuku technique, through NeuroPad's existing ADB link) could call `IBluetoothHidHost.sendData(device, hexReport, attributionSource)`. Hidden API, changes between Android versions, untested |
| **BLE GATT** (what a normal app like GameSir's could use) | Yes | Only if the pad exposes a vendor GATT service; unknown for the G8+. Would need a capture of the GameSir app (Bluetooth HCI snoop log) |

## Recommended next steps

1. **Ship the USB vendor rumble** once a G8+ MFi owner in Android mode confirms it works (the
   Legion Tab and Y700 reporters fit). It also removes the need to switch the pad to XInput mode.
2. **Get the G8+ Bluetooth HID descriptor** from a 2.1.3 diagnostics report (issue #23 / #17).
   If it has a vendor output report, prototype the `app_process` helper that calls
   `BluetoothHidHost.sendData` as shell, with root mode writing hidraw directly as a fallback.
3. If the descriptor has no output report, capture an HCI snoop log while the GameSir app runs its
   motor test, to see whether it uses GATT.
