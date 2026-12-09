# Zik 2 Control

[Android](#android) · [Windows and Linux desktop app](desktop/README.md) · [Desktop downloads](https://github.com/DroneWuKong/Zik-2-Control/releases/tag/desktop-v0.2.0)

Desktop 0.2.0 brings the EQ wheel, five-band editor, Concert Hall, headset settings, Android profile backups, track rules and onboard preset management to Windows and Linux.

## Android

Control a Parrot Zik 2.0 from a Galaxy S25 or another phone running Android 12 or newer. This independent Android app connects over Bluetooth Classic. It can adjust noise cancellation, edit the five-band EQ, position the virtual speakers in Concert Hall, and save sound profiles on the phone. Version **0.9.4** puts saved headset presets alongside the everyday controls for sound, playback and profiles.

[Download Zik 2 Control Clean 0.9.4](https://github.com/DroneWuKong/Zik-2-Control/releases/download/v0.9.4-clean/Zik-2-Control-Clean-0.9.4.apk) · [Install and transfer profiles](releases/v0.9.4/README.md) · [Earlier releases](https://github.com/DroneWuKong/Zik-2-Control/releases)

## Install and connect

1. Download the signed APK and open it on the phone. Choose **Install** for 0.9.4 Clean. It installs beside 0.9.3 and has separate phone storage. To carry over saved sound profiles, export them from the old app and import them in Clean. The version appears below **Zik 2 Control** on the opening screen.
2. Turn on the Zik 2.0 and pair it in Android’s Bluetooth settings. Disconnect it from another source device first if necessary. In Zik 2 Control, tap **Choose paired headphones**, grant **Nearby devices**, and select the headphones.
3. Open **Headset → Refresh** to read settings. **Sound** adjusts playback effects. **Profiles** stores combinations of settings. For music playback, choose the Zik in the phone’s **Media output** panel.

## Hardware and software verification

| Environment | Observed result |
| --- | --- |
| Physical Galaxy S25, Android 17, app 0.9.0, Zik 2 firmware 2.01 | Firmware returned 2.01. The headset reported head detection on, Bluetooth auto-connect on, auto power off at 30 minutes, and Concert Hall enabled with a living room at 120°. |
| Playback on the same phone and headset | Initial queries for track, input and preset data returned I/O errors. A later query in 0.9.0 returned track metadata, playing status, A2DP input, active preset ID 0, bypass off and sync counter 0. Battery remained unavailable in the recorded attempts. The cause of the intermittent errors is open. |
| App 0.9.2 release validation | 11 Java test suites and 54 Android 15 framework simulation tests passed. The signed APK passed integrity, alignment, signer-continuity and upgrade checks. Physical confirmation of 0.9.2 diagnostics, raw volume and preset recall is still pending. |
| Physical Zik 2 on main firmware 2.05 | Gentle bass saved as preset #1 and became active. After a full power cycle, the first read was 0. Explicit recall returned #1 as active. [Listening test with the controller disconnected](docs/preset-listening-test.md) |

An active ID of zero gives the app no positive preset ID to remember. The sync counter tracks changes and cannot establish how many presets the headset stores.

[Headphone firmware research](FIRMWARE.md) · [Stock 2.05 update guide](docs/stock-205-update.md) · [2.05 feedback sound previews](docs/firmware-205-cues.md)

[Download the two starter EQ profiles](presets/zik2-starter.json) · [Owner requests and hardware tests](docs/community-requests.md)

## Sound and headset controls

| Area | Controls |
| --- | --- |
| Noise control | ANC, Off and Street shortcuts, two strengths for ANC and Street, separate call mode |
| Equalizer | Five-band parametric editor, sound wheel, seven wheel shortcuts, Smart Audio Tuning |
| Concert Hall | Effect on/off, room and speaker angle, visual soundstage preview |
| Headset | Head detection, automatic Bluetooth connection, auto power off, headset name, spoken caller ID and wired travel mode |
| Headset data | Battery and charging when reported, firmware and voice-pack versions, raw headset volume, track and input, active preset ID, bypass and synchronization counter |
| Profiles | Local profiles, optional five-band curves, metadata rules, import/export and a per-headset shortcut to a previously observed onboard preset |

### Tune the headset

- **Sound → Equalizer**. Drag the wheel, use the arrow keys, or tap its coordinates to enter a radius and angle. The wheel previews five gains and sends them after **Apply tuning**. The app checks the returned wheel position. Enable the equalizer to hear the tuning.
- **Five-band parametric EQ** edits frequency, Q and gain for each band. **Save draft** stores a copy on the phone. **Apply** sends 15 parameters and waits for a matching command acknowledgement. Individual band values have no verified readback.
- **Sound → Soundstage** previews the selected room and speaker angle. **Apply soundstage** sends each setting, checks the returned values, and restores the requested effect state if the edit changed it.
- **Sound → Equalizer → Compare headset preset** reads or changes the preset bypass state. **Hear preset** and **Bypass preset** compare the effect of the preset currently loaded in the headphones.
- **Headset → Headset tools** reads and changes the headset name. Spoken caller ID requires an installed voice pack. Wired travel mode requires confirmation because the headset disables Bluetooth and the touch panel. Reconnect from Bluetooth settings to leave travel mode. A disconnect before the command acknowledgement leaves entry to travel mode unconfirmed.

### Use local profiles and track rules

1. In **Profiles**, save the current settings with a name. To attach a five-band curve, save an EQ draft first and select it when saving the profile. A profile uses either the saved curve or the sound-wheel position.
2. Play a track and open **Profiles → Track rules → Add rule**. Select a profile, then choose title, artist, album or genre fields. The app can fill them from available headset metadata.
3. Enable track rules. The app checks about every 12 seconds while it is connected, open and idle. Matching ignores letter case and requires every entered field to match. The most specific rule takes precedence. A manual adjustment takes precedence for the rest of that track.

**Saved profiles** on the opening screen supports offline inspection, deletion, import and export. Profile backups include named profiles and attached five-band curves. Standalone drafts and device-specific track rules stay on the phone. Import previews the merge, rejects files with invalid settings, and can keep conflicts under distinct names. Long-press the launcher icon for **Noise control**, **Saved profiles** and **Soundstage** shortcuts.

### Inspect firmware and onboard presets

**Headset → Firmware details** reads the main firmware, secondary controller firmware (PIC), voice pack, active onboard preset ID and raw headset volume. The panel shows which controls have current readings. The firmware version comes from the headset’s software reply. **Headset → Read headset data** requests the current track, audio input, active preset ID, bypass state and sync counter.

**Headset → On-headset preset → Remember preset** stores a shortcut on the phone to the active positive preset ID reported by this pair of headphones. **Recall** requests activation and verifies the returned ID. The shortcut references a preset already on the headphones. For the built-in Gentle bass and Reference curves, open **Headset → Headset EQ presets**. Tap a saved curve such as **Gentle bass · #1** to recall the existing ID on that headset. Clean has separate app storage. For a previously saved headset ID, choose **On-headset preset → Enter preset ID** and enter the number the headphones assigned. For a curve you have never saved, choose its **Save** entry and confirm to create it on firmware 2.01 or 2.05.

## Troubleshooting

**Music plays through the phone.** On the Galaxy S25, play audio, swipe down from the top right, open **Media output**, and select the Zik. If the selection stays on the phone, open **Settings → Connections → Bluetooth**, tap the gear beside the Zik, and check **Audio**. In the app, **Check media output** shows Android’s media volume and available outputs.

[Samsung media output guide](https://www.samsung.com/us/support/answer/ANS10001355/) · [Samsung Bluetooth audio troubleshooting](https://www.samsung.com/us/support/troubleshoot/TSG10004679/) · [Parrot Zik 2 user guide](https://www.parrot.com/assets/s3fs-public/2021-09/zik-2_user-guide_uk.pdf)

**Settings show Unavailable.** Since 0.9.1 the badge distinguishes **Checking**, **No data**, **Partial** and **Connected** using the battery, firmware and 12 settings reads. Tap **Retry reads** to repeat them on the open connection. If all fail and the control link is still open, the app announces the original client protocol version, 1.71, once per session and repeats the reads.

**Headset → Connection details → Copy** includes the first failed exchange, recent requests, received byte counts and frame structure. This lets a report distinguish a timeout, an explicit rejection or a malformed reply when the available evidence permits. The exchange history omits addresses, headset names, track metadata, command arguments and XML contents. Version 0.9.0 logged only the exception class for several of these failures.

## Build and test

Use JDK 17, Gradle 8.10.2, Android SDK Platform 35 and Android SDK Build Tools 35.0.0. Configure the SDK in Android Studio or set `ANDROID_HOME`. The project uses Android Gradle Plugin 8.8.2. Run the following commands from the repository root.

```bash
bash test.sh
gradle testDebugUnitTest
gradle assembleDebug
```

The first command runs the JVM model and protocol suites. The second runs Android UI and lifecycle tests under Robolectric. These cover simulated Bluetooth replies, app startup, a 320dp-wide screen at 140% font size, profile recall, Android document-provider streams, device tools, firmware readback, route diagnostics and track rules. The debug APK is under `build/outputs/apk/debug/`. Its **Try demo** button opens the same controls against a simulated headset with separate profile storage. Debug builds use the local debug signing identity. Updating an existing release installation requires the release signer.

The published release was built with `build.sh`, Android SDK Platform 35, Build Tools 35.0.0, JDK 21 and Python 3. To produce an APK with your own signing key, set `ANDROID_HOME` and `ZIK_KEYSTORE` and run `bash build.sh`. The signer prompts for a password, or can read a local password file from `ZIK_PASSFILE` for unattended builds. The default output is `build/zik-2-control.apk`.

| Component | Source |
| --- | --- |
| Headset hardware boundary | [Headset](src/dev/jeremiah/zik2/Headset.java) defines the link. [BluetoothLink](src/dev/jeremiah/zik2/BluetoothLink.java) handles physical connections and [DemoLink](src/dev/jeremiah/zik2/DemoLink.java) simulates them. |
| Wire format, response matching and refresh | [ZikProtocol](src/dev/jeremiah/zik2/ZikProtocol.java) and [HeadsetReadout](src/dev/jeremiah/zik2/HeadsetReadout.java) |
| Firmware inspection and verified preset recall | [FirmwareInfo](src/dev/jeremiah/zik2/FirmwareInfo.java) and [PresetRecall](src/dev/jeremiah/zik2/PresetRecall.java) |
| Android audio output | [MediaOutputUi](src/dev/jeremiah/zik2/MediaOutputUi.java) |
| Parametric EQ and wheel tuning | [ParametricEditor](src/dev/jeremiah/zik2/ParametricEditor.java), [Parametric](src/dev/jeremiah/zik2/Parametric.java) and [ThumbWheel](src/dev/jeremiah/zik2/ThumbWheel.java) |

## Release history

| App version | Changes |
| --- | --- |
| 0.2 | Dark Sound, Headset and Profiles screens, noise shortcuts, reconnect and foreground battery polling |
| 0.3 | Continuous EQ wheel, preset bypass comparison and playback/preset snapshot |
| 0.4–0.6 | Track rules, five-band curve profiles and profile import/export |
| 0.7–0.8 | Renaming, caller ID, wired travel mode and a visual Concert Hall editor |
| 0.9.0 | Offline profile library, launcher shortcuts and last-applied profile feedback |
| 0.9.1 | Settings-read status, compatibility retry, direct/wrapped XML support, improved connection diagnostics and media output testing |
| 0.9.2 | Firmware details and verified recall of an observed onboard preset |
| 0.9.3 test | Create a named preset, check its first active ID on reconnect, and audition cues and a double-tap prototype |
| 0.9.4 | Added Headset EQ presets for everyday save and recall, removed the release test screens and added a separate install that can recall an existing headset preset ID. |

Releases through 0.9.3 use `dev.jeremiah.zik2`. The distributed 0.9.4 Clean APK uses `dev.jeremiah.zik2.clean` with its own signing identity. For future builds of Clean, set `ZIK_STANDALONE=1` when running `build.sh`. The app requests `android.permission.BLUETOOTH_CONNECT` and runs without an Internet permission or bundled native libraries.

| Release | Version code | APK SHA-256 |
| --- | --- | --- |
| 0.9.0 | 9 | `07739721976a4f40b3b2f8fff67d0028085577d87e45e981f2dae3e4f6d9edda` |
| 0.9.1 | 10 | `6d63587394a04dbc0275fc22d685664a466388a035da8fe330be7395c6e7346c` |
| 0.9.2 | 11 | `0e0e461c8e32c7390dd3c04bdac5ee0502999d084fdd56aa247efe0606de9b95` |
| 0.9.3 test | 12 | `afc4dbdb3fa9409f1b37cba4fa30e80a73fb0a47ae145291ce44bc406418fdf6` |
| 0.9.4 Clean | 13 | `cd338833981a50a9a28f27e206d06a3a86e43426b449d5c4fb4cd6069d33db4a` |

## Protocol and asset provenance

- The archived Parrot Zik Android app for Zik 2.0 is `com.parrot.zik2`, version 1.91, build 219004. Its APK SHA-256 is `567bffc99603cef2362c7e25772c73b7d20eac983cdf8eba2997604dee9dc729`. Its native libraries target 32-bit architectures. The earlier Parrot Audio Suite 2.8 belongs to first-generation Zik. This project uses its own package and implements its own interface and protocol client.
- Original ARM and x86 thumb EQ libraries agree at all 101 radii and 360 angles. The Java model reproduces the five gains at every coordinate (181,800 comparisons). The protocol takes the five gains followed by radius and angle.
- Parrot 1.91 included a sample track reply in `assets/1.xml`. Its Producer mode prepared EQ and Concert Hall settings and optional artist, album, title or genre fields. The original parser searched within an XML document for an answer carrying the requested path. Version 0.9.2 accepts canonical four-byte-prefixed replies, multipart replies, direct XML frames and path-matched answers inside a wrapper.
- The original NoiseCalculateService requested the phone microphone, and NoiseCancellationFragment estimated an inside value using mode-specific offsets. Earlier independent clients observed a raw noise query returning −1. An ear-level noise measurement would require acoustic calibration.
- Display typography uses Barlow Semi Condensed. [SIL Open Font License](assets/licenses/Barlow-Semi-Condensed.txt)

[Parrot Zik 2 user guide](https://www.parrot.com/assets/s3fs-public/2021-09/zik-2_user-guide_uk.pdf) · [Parrot 1.91 app metadata](https://www.apkmirror.com/apk/parrot-sa/parrot-zik/parrot-zik-1-91-release/parrot-zik-1-91-android-apk-download/) · [Samsung 64-bit app support](https://docs.samsungknox.com/dev/knox-sdk/kbas/kba-1150-sunsetting-32-bit-app-support-on-samsung-devices/) · [Zik2ctl](https://github.com/kradhub/zik2ctl) · [Zik Manager](https://github.com/lainwir3d/Zik_Manager) · [pyParrotZik](https://github.com/m0sia/pyParrotZik)
