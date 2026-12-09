# Zik 2 Control Desktop 0.2.0

Control a paired **Parrot Zik 2.0** from Windows or Linux. Tune the five-band equalizer and Concert Hall, bring your Android profiles over, recall an onboard preset and manage the headset’s own settings. A fresh connection reads the current settings. Head detection can stay off throughout.

| Computer | Download and launch |
| --- | --- |
| Windows 10/11, Intel or AMD 64-bit | [Download the portable EXE](https://github.com/DroneWuKong/Zik-2-Control/releases/download/desktop-v0.2.0/Zik2Control-0.2.0-windows-x64.exe) and open it. The preview is unsigned. |
| Linux, Intel or AMD 64-bit | [Download the x64 archive](https://github.com/DroneWuKong/Zik-2-Control/releases/download/desktop-v0.2.0/Zik2Control-0.2.0-linux-x64.tar.gz), extract it and run `./Zik2Control` from the extracted folder. |
| Linux, ARM64 | [Download the ARM64 archive](https://github.com/DroneWuKong/Zik-2-Control/releases/download/desktop-v0.2.0/Zik2Control-0.2.0-linux-arm64.tar.gz), extract it and run `./Zik2Control` from the extracted folder. |

The downloads include Python and Tk. Linux needs a graphical desktop, Bluetooth Classic, and BlueZ's `bluetoothctl` and `sdptool` for automatic discovery. On Ubuntu and Debian those commands are provided by `bluez`. The Linux binaries are built on Ubuntu 22.04. [Release checksums](https://github.com/DroneWuKong/Zik-2-Control/releases/download/desktop-v0.2.0/SHA256SUMS)

## Connect your Zik

1. Disconnect the Zik from your phone. If it immediately reconnects, temporarily turn the phone's Bluetooth off. Pair the headphones in your computer's Bluetooth settings.
2. Open Zik 2 Control, select your paired headphones and connect. The app uses Parrot's Bluetooth Classic control service. Choose the Zik in Windows or Linux sound settings for music playback.
3. To try a preset already stored in the headphones, enter its saved ID and recall it. Use **1** on the pair that saved Gentle bass as #1. The app checks the active ID afterward. IDs belong to the particular headset.
4. Open **Sound** to read the current tuning. **Headset → Playback** shows the track and audio input when the headphones report them. If a read fails, **Overview → Connection log** shows the command, result and elapsed time.

If automatic device listing is unavailable, enter the headset's Bluetooth address manually. A connection error during service lookup can also occur if another device holds the connection. Leave the RFCOMM channel on automatic unless you have already identified the channel for this paired headset.

## Desktop controls

| Tab | What you can do |
| --- | --- |
| Overview | Read firmware and battery, toggle head detection, switch listening noise mode, recall a known onboard ID and copy the session log. |
| Sound | Choose separate music and call noise modes, adjust the sound wheel, edit the five parametric bands, save an EQ draft for the paired headset, toggle Smart Audio Tuning and preview or apply a Concert Hall room and speaker angle. |
| Headset | Rename the headphones, set automatic Bluetooth connection and power-off, toggle spoken caller ID with an installed voice pack, and enter wired travel mode. Read track, input, raw volume, software and preset status. Open the computer’s sound settings or identify a downloaded stock 2.05 file by its checksum. |
| Profiles | Save and apply local sound settings, import or export Android JSON backups, set automatic rules by title, artist, album or genre, and compare the loaded preset with bypass. On 2.05, create an onboard EQ preset and recall it by its assigned ID. |

**Bring your profiles over.** Export profiles from the Android app, copy the JSON file to your computer and choose **Profiles → Import JSON**. Different profiles with the same name are kept under distinct names. Track rules and remembered onboard IDs are stored separately for each paired headset. Use **Add starter profiles** for Gentle bass and Reference.

**Confirmation and hardware limits.** The wheel, switches, room, angle and preset selection support readback. Five-band EQ returns a command acknowledgement. The individual band values cannot currently be read from the headset. Creating a preset writes to headset storage. Travel mode turns off Bluetooth after the headphones accept it. If the connection closes before acknowledgement, the result is unconfirmed. Battery, track metadata and raw noise readings can be unavailable. The firmware tool identifies the stock file locally. Gesture assignment and custom firmware installation have no verified implementation. [Firmware and gesture findings](https://github.com/DroneWuKong/Zik-2-Control/blob/main/docs/community-requests.md)

## Verification and source builds

The 2.05 headset previously saved and recalled preset #1 with the Android client after power cycling. Each desktop distribution is built on its target OS and exercises the controller against a simulated headset using the same packet reader and writer as the Bluetooth connection. A physical Windows or Linux Bluetooth session remains to be verified. [Physical headset result](https://github.com/DroneWuKong/Zik-2-Control/blob/main/docs/preset-listening-test.md)

From the repository root, run the app with Python 3.12 and Tk. Ctrl+1 through Ctrl+4 select the four tabs.

```sh
python desktop/zik_desktop.py
```

Use `--simulate` to operate a simulated headset or `--self-check` to run the automatic desktop UI check. Both work without pairing or a Bluetooth adapter. Linux needs a display for these commands. To run the protocol and platform unit tests and build a portable executable on the current OS, use the following commands. A headless Linux machine can prepend `xvfb-run -a` to the tests and packaging steps.

```sh
python -m unittest discover -s desktop -p 'test_*.py' -v
python -m pip install PyInstaller==6.16.0
python desktop/package_app.py
```
