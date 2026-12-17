# NeuroPad 2.1.3 plan (Reddit feedback of 17 Dec 2026)

Builds on `NeuroPad_fix_plan_2026-12-17.md` on the plan branch; 2.1.2 shipped its P0, P1 step 1 and most of P3.
Checked against `main` at 74701cc. Nothing here is posted publicly.

## 1. G8+ MFi on a Lenovo Legion Tab Gen 4: no rumble, even in NeuroPad's own test

The G8+ MFi connects over USB-C only, so this is the USB path, not Bluetooth. Two causes fit:

- **Most likely: the pad is not in XInput mode** (matches "must be switched to XInput by hand").
  Since 2.1, a USB pad without an XInput interface goes through Android's own input device,
  which has no rumble. 2.1.2 already shows the "cannot rumble over this connection" notice then,
  but its advice (use a USB cable) is wrong for a pad that *is* on a cable.
- **Or the tablet refuses the rumble transfer** (the log then says "did not accept a rumble command").

Changes:
- When a GameSir (VID 0x3537) or other known-XInput pad shows up on USB **without** an XInput
  interface, the notice says: "Your controller is in Android / HID mode. Switch it to XInput
  (Xbox) mode for rumble", with the G8 key combo in a help link, instead of "use a USB cable".
- Rumble test result on the Home tab, not only in the log: "Sent to the controller" vs
  "The controller refused it (N times)".
- Diagnostics report: USB interface list (class/subclass/protocol), which path was used
  (USB XInput or Android input), rumble write failures. Ask this user to retest 2.1.2 with the report.

## 2. GameSir X5 Lite on S26 Ultra (Android 17): seen, but no inputs; it has no rumble motors

Confirmed weak spot in code: if the pad has no XInput interface **and** Android does not list it as
a gamepad, `BridgeSession` still takes the raw USB path, and `XInputParser` reads non-XInput data,
so no input works. The pad is accepted at all because the name contains "gamesir".

Changes:
- Never take the raw USB path without an XInput interface. Instead show: "This controller is in a
  mode NeuroPad can't read yet. Switch it to XInput mode if it has one, or send a diagnostics report."
- "VID/PID mapping" that was promised: no X5 Lite IDs are known yet. Add the USB IDs and the HID
  report descriptor to the diagnostics report, ask the user for it, then add the X5 Lite once its
  report format is known. Input only: it has no motors, which the README must say.

## 3. EasySMX M20: "didn't work", no details

It has an XInput mode switch. Nothing to fix without details: the new diagnostics fields (1, 2)
cover it. List under "should work in XInput mode, not confirmed".

## 4. README over-promises

- Remove **G8 Galileo** (original, non-Plus) from "controllers with rumble motors": it has none.
  It goes to "input only".
- Add **GameSir X5 Lite** as "input only, no rumble motors; support pending".
- Razer Kishi Ultra: now confirmed by two users; keep in "confirmed".
- Split the list into: Confirmed / Should work over USB in XInput mode / Input only (no motors) /
  Bluetooth (input works, rumble depends on the phone).

## 5. FAQ additions

- **"My G8+ MFi is found but doesn't rumble."** Switch it to XInput mode by hand (key combo), then reconnect.
- **Tablets (Lenovo Legion Tab, Y700 and others):** work like phones if they have USB-C OTG and
  Android 11+ (or PC port 5555 / root); the Legion Tab report is still open.
- **Can Android updates break it?** Wireless debugging and the shell's access to virtual
  controllers are standard Android features; an update could restrict them, as with any app of
  this kind. After a big update, re-pair Wireless debugging if it stops connecting.

## 6. Still unanswered promises

- **Switch Pro controller** (promised "next update" on Dec 12): over Bluetooth or USB it works through
  the Android input path when the phone's kernel has the Nintendo driver (hid-nintendo). Without it, a
  wired Switch Pro needs its USB handshake implemented in the app. Plan: 2.1.3 detects it (VID 0x057E,
  PID 0x2009) and says which case applies; the USB handshake is a 2.2 item. Abdullah should correct the
  "next update" promise.
- **X5s over Bluetooth:** input works since 2.1; rumble falls under the GameSir Bluetooth rumble
  investigation (hidraw / GameSir protocol). Needs a tester with the diagnostics report.

## Proposed 2.1.3 scope

Code: items 1 and 2 (mode detection and messages, no raw USB path without XInput, rumble test
result on Home, diagnostics fields), Switch Pro detection message.
Docs: items 4 and 5.
Then ask the Legion Tab, X5 Lite and EasySMX users for diagnostics reports from 2.1.2/2.1.3.
