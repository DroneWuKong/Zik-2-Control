# Zik 2 Control Desktop 0.1.0

Control a paired **Parrot Zik 2.0** from your Windows or Linux computer. The desktop app reads firmware, battery when available, head detection, noise control and the current onboard preset ID. It can change head detection and noise control or recall an existing preset by number. Opening the connection reads the headset's settings. You choose when to change them.

| Computer | Download and launch |
| --- | --- |
| Windows 10/11, Intel or AMD 64-bit | [Download the portable EXE](https://github.com/DroneWuKong/Zik-2-Control/releases/download/desktop-v0.1.0/Zik2Control-0.1.0-windows-x64.exe) and open it. The preview is unsigned. |
| Linux, Intel or AMD 64-bit | [Download the x64 archive](https://github.com/DroneWuKong/Zik-2-Control/releases/download/desktop-v0.1.0/Zik2Control-0.1.0-linux-x64.tar.gz), extract it and run `./Zik2Control` from the extracted folder. |
| Linux, ARM64 | [Download the ARM64 archive](https://github.com/DroneWuKong/Zik-2-Control/releases/download/desktop-v0.1.0/Zik2Control-0.1.0-linux-arm64.tar.gz), extract it and run `./Zik2Control` from the extracted folder. |

The downloads include Python and Tk. Linux needs a graphical desktop, Bluetooth Classic, and BlueZ's `bluetoothctl` and `sdptool` for automatic discovery. On Ubuntu and Debian those commands are provided by `bluez`. The Linux binaries are built on Ubuntu 22.04. [Release checksums](https://github.com/DroneWuKong/Zik-2-Control/releases/download/desktop-v0.1.0/SHA256SUMS)

## Connect your Zik

1. Disconnect the Zik from your phone. If it immediately reconnects, temporarily turn the phone's Bluetooth off. Pair the headphones in your computer's Bluetooth settings.
2. Open Zik 2 Control, select your paired headphones and connect. The app uses Parrot's Bluetooth Classic control service. Choose the Zik in Windows or Linux sound settings for music playback.
3. To try a preset already stored in the headphones, enter its saved ID and recall it. Use **1** on the pair that saved Gentle bass as #1. The app checks the active ID afterward. IDs belong to the particular headset.
4. The controls read back their values after a change. A missing battery reading can occur alongside working controls. Head detection can stay off.

If automatic device listing is unavailable, enter the headset's Bluetooth address manually. A connection error during service lookup can also occur if another device holds the connection. Leave the RFCOMM channel on automatic unless you have already identified the channel for this paired headset.

## Verification and source builds

The 2.05 headset previously saved and recalled preset #1 with the Android client after power cycling. Each desktop distribution is built on its target OS and exercises the controller against a simulated headset using the same packet reader and writer as the Bluetooth connection. A physical Windows or Linux Bluetooth session remains to be verified. [Physical headset result](https://github.com/DroneWuKong/Zik-2-Control/blob/main/docs/preset-listening-test.md)

From the repository root, run the app with Python 3.12 and Tk.

```sh
python desktop/zik_desktop.py
```

Use `--simulate` to operate a simulated headset or `--self-check` to run the automatic desktop UI check. Both work without pairing or a Bluetooth adapter. Linux needs a display for these commands. To run the protocol and platform unit tests and build a portable executable on the current OS, use the following commands. A headless Linux machine can prepend `xvfb-run -a` to the tests and packaging steps.

```sh
python -m unittest discover -s desktop -p 'test_*.py' -v
python -m pip install PyInstaller==6.16.0
python desktop/package_app.py
```
