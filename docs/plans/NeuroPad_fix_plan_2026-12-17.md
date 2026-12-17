# NeuroPad fix plan (from the 17 Dec 2026 user reports)

Checked against `main` at 38c20f7 (2.1.1 + release workflow). No public replies are part of this plan.

## P0. The v2.1.1 release is still the wrong build

The `NeuroPad_2.1.1.apk` on GitHub today has SHA-256 `6609bc4e…`: the debug-signed, pre-PR #21 build.
Anyone on 2.0.5 gets "App not installed" when updating to 2.1.x, so every other fix is moot until this is right.
Several of the reports (S25, iQOO "latest version") may come from people who could not update at all.

- Add the four `RELEASE_*` secrets, then run **Actions > Release > Run workflow** with `v2.1.1`.
  The workflow refuses any APK not signed with the release certificate (`ac0de3fc…`).
- Verify afterwards: the APK hash changes and `apksigner verify --print-certs` shows `CN=Abdullah Amr Maged`.
- Do the same for v2.1.0, or remove its files.

## P1. Rumble on Bluetooth pads that Android gives no rumble (items 1 and 2)

GameSir G8 Plus / G8+ Galileo (#23 Poco F7, #17 Nothing Phone 3a, Lenovo Legion Tab) and Spinbot Arcade (iQOO 15).
Cause, confirmed in code: in Bluetooth mode the driver only plays rumble through the Linux force-feedback
interface (`EV_FF`). These pads run on hid-generic, which exposes no `EV_FF`, so the log says
"offers no rumble to Android". Cable rumble works because that path talks XInput directly.

1. **Now (2.1.2), small:** when the bridged pad has no rumble, say so on the Home tab, not only in the log:
   "This controller has no rumble over Bluetooth on Android. Use the USB cable for rumble, or turn on
   Rumble on the phone too", with a switch for phone rumble right there. Tell the user before they start
   a game, not after.
2. **Investigate:** rumble straight to the pad.
   - *hidraw:* Android creates Bluetooth pads through uhid, so each has a `/dev/hidrawN`.
     If the shell user can write it (permissions vary by vendor; usually `root` 0600, sometimes `system`),
     the driver could send the pad's own rumble output report. Add `ls -l /dev/hidraw*` and the pad's HID
     report descriptor to the diagnostics report, and ask the #23 and #17 reporters for it.
   - *GameSir protocol:* the GameSir app rumbles the pad, so a rumble output report or a BLE command exists.
     Capture it (HCI snoop log while the GameSir app rumbles) from a tester, then implement it per VID:PID.
   - Root mode can always write hidraw, so root users can get this first.
3. Treat the Spinbot Arcade the same way once item 2 shows what it needs.

## P2. Android TV (#14, #16)

Already in 2.1.0: in-app TV setup from a phone (type IP, ports and code), Wi-Fi warning, README guide with
the Termux commands. Remaining:

- **Port 5555 after reboot:** Android closes it by design; no app fix without root. Make re-setup cheap:
  remember the TV's IP on the phone and offer one-tap "Open port 5555 again" (no pairing needed after the
  first time; the pairing fields already stay optional).
- **Bugs in the TV setup code (confirmed):**
  - `RemoteAdbSetup` sets no timeouts, so a wrong IP can hang for the OS default. Set connect and pair timeouts.
  - If `tcpip:5555` throws, it is reported as success. Instead, after it, try connecting to `IP:5555` and
    only report success when that works.
- **Directly on the TV, no phone:** an in-app pairing form exists ("Pair manually"), but on TV the code
  vanishes when the dialog closes. No fix is possible there; the hint already points to the phone method.

## P3. Code-review notes, checked against `main`

| Note | Status on `main` | Plan |
| :--- | :--- | :--- |
| Generic USB HID pads routed to the XInput parser | Mostly fixed (USB path only with an XInput interface). Still happens when Android does not list the pad, e.g. a wired Switch Pro, whose name contains "controller" | Never take the raw USB path without an XInput interface; show "not supported in this mode" |
| USB and evdev both feeding one pad | Fixed: one source per session | None |
| Recovery filter hiding real Xbox/Sony pads | Fixed: only filtered while the bridge runs | None |
| TV setup: no timeouts, tcpip failure shown as success | **Confirmed** | P2 above |
| BT pads connecting in the background don't auto-start | **Confirmed**: auto-start only listens while the app is open, or to USB attach | Listen to input-device changes in the bridge service when auto-start is on |
| 5 s FF effect limit | **Confirmed**: effect length 5000 ms, app only resends on change | Re-play the effect before it expires while rumble is on |
| VID:PID grab takes both identical pads | **Confirmed** (`evdev_hide` grabs every match) | Hide only the nodes of the USB device in use (match the USB bus path), not every pad with that VID:PID |
| SYN_DROPPED resync | Handled: full state is re-sent | None |
| Fallback off on Android 7.0–7.1 (PR #15) | **Confirmed**: the `UsbRequest` fallback needs API 26 | Use `UsbRequest` queue/requestWait on API 24–25 too (available there) |
| Rumble request race (PR #15) | Not reproduced: input uses bulkTransfer, rumble requests are serialised | None |
| "Vibrate input devices" not rechecked (PR #10) | **Confirmed**: only checked at start and on settings change | Recheck on each phone-rumble start, or observe the setting |
| Registered before UHID_START (PR #1) | **Confirmed**: "registered" is sent right after UHID_CREATE2 | Wait for UHID_START (with a short timeout) before reporting registered |
| 4089–4096 byte descriptors cut (PR #1) | True, but no shipped descriptor is near that size (all under 200 bytes) | Low; fix only if custom descriptors are ever allowed |

## P4. Requests (item 4)

- **Two GameSir pads, only the second vibrates:** NeuroPad bridges one pad. Multi-pad is a feature
  (one virtual controller per physical pad). Plan for 2.2.
- **Deadzone / response curve for hall-effect sticks:** small, contained feature in `ReportBuilder`
  (per-stick deadzone and curve in Settings). Good for 2.2.
- **Switch Pro controller (wired):** works through the Bluetooth/HID path only if the phone's kernel has
  hid-nintendo. Fix the raw-USB fallback (P3) so it is not misparsed; list as "works if your phone supports it".
- **GameSir X5 Lite not working, X5s over Bluetooth:** need diagnostics reports; X5s over Bluetooth falls
  under P1 for rumble.
- **Gyro passthrough:** large (needs a motion-capable virtual profile, DualSense, plus reading the pad's
  sensors). Not soon.
- **Supported-controller list over-promises:** split the README list into "confirmed", "USB XInput, should
  work" and "Bluetooth: input works, rumble depends on the phone". Remove claims nobody has confirmed.

## Suggested releases

1. **Today:** P0 (re-run the release workflow). No code change.
2. **2.1.2:** P1 step 1, the TV setup bugs, auto-start for Bluetooth pads, the 5 s rumble cut, identical-pad
   grab, the Android 7.x fallback, the UHID_START wait, the README controller list. Plus hidraw details in
   the diagnostics report (P1 step 2).
3. **2.2:** direct Bluetooth rumble for GameSir (once a tester sends the data), deadzone and curves,
   two pads, one-tap TV re-setup.
