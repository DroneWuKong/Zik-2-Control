# Internal 0.8.0 milestone

Interactive Concert Hall soundstage. Includes the earlier milestones from this series.

# Zik 2 Control for Android

This independent Android app controls the Parrot Zik 2.0 over Bluetooth Classic. It targets the Galaxy S25 and supports Android 12 and newer. It uses Android’s Bluetooth stack, requires the Nearby devices permission, and has no Internet permission or bundled native libraries.

## Update to 0.3.0

Open the 0.3.0 APK on the S25 and choose **Update**. The app uses the same package and signing certificate as 0.1.0 and 0.2.0. Android can retain sound profiles, per-device EQ drafts and the Nearby devices permission. Open **Zik 2 Control**. The header shows the installed version and the first screen reads **Sound studio**. Pairing lives in Samsung’s Bluetooth settings.

## What changed in 0.3.0

The home and Sound screens have a touch-operated sound wheel. Drag, use the arrow keys, or tap the coordinates to enter radius and angle. The five gain readouts update as you move. On the home screen you can explore before connecting. In a connected session, tap **Apply tuning** to send the five gains to the headset and check the returned wheel coordinates. If the equalizer is off, turn it on under **Equalizer** to hear the tuning. **Profiles** saves confirmed custom wheel positions along with existing sound settings. Five-band parametric drafts remain separate.

**Sound → Equalizer → Compare headset preset** reads the current bypass state. Choose **Hear preset** or **Bypass preset** to switch the original Producer mode comparison, then the app reads it back. This compares an active on-headset preset. The difference depends on what the headset currently has loaded.

**Headset → Read headset data** takes a snapshot of the track metadata, audio input, active preset ID, bypass state and preset synchronization counter exposed by your firmware. A counter may advance on changes and is not a count of installed presets. A player can supply partial or blank metadata. Each query is independent. The demo supplies clearly simulated responses.

### Evidence from the original app and firmware

- The original 1.91 ARM and x86 thumb EQ libraries agree at each of 101 radii and 360 angles. Each position specifies five band gains. The new Java model reproduces all 181,800 gain values, including the seven 0.2.0 shortcuts. The headset protocol accepts five gains followed by radius and angle.
- The original APK packages a sample track metadata reply in `assets/1.xml`. Its Producer mode also builds preset data for the EQ, room, angle, and optional artist, album, title or genre rules. On-headset preset editing and automatic matching remain candidates for real-headset verification.
- The command inventory for Zik 2 firmware 2.05 lists current preset, bypass, counter, track and input queries. The original ProducerModeActivity and ParametricEQFragment send a boolean when toggling preset bypass. ZikXmlParser.loadByPass decodes the returned bypass attribute. Local playback and headset data collection require the existing Bluetooth permission.
- The legacy app’s NoiseCalculateService requests the phone microphone. In NoiseCancellationFragment, setInternalNoiseText derives the displayed inside value from the same input using fixed offsets for each mode. Older Zik 2 clients sometimes received a value of −1 from the separate firmware noise query. Exposing a calibrated ear-level measurement would require independent acoustic verification.

[User guide to Zik 2.0 Producer mode and smart audio tags](https://www.parrot.com/assets/s3fs-public/2021-09/zik-2_user-guide_uk.pdf) · [Zik 2.05 command inventory](https://github.com/kradhub/zik2ctl/blob/master/doc/zik2_api_list)

## What changed in 0.2.0

The dark interface groups controls into Sound, Headset and Profiles. The battery ring reflects a reported charge level. The five-band EQ editor plots entered frequencies and gains as you edit. The separate headset readback rules for each setting still apply.

The Sound screen has direct ANC, Off and Street controls. Each shortcut verifies the effect state and mode. The app remembers the last physical headset that completed the control handshake and offers a Reconnect button. Battery status updates approximately once per minute while the app is open and idle.

## Connect

1. Turn the headphones on and pair **Parrot Zik 2.0** in the phone’s Bluetooth settings. If another phone is using the headphones, disconnect it first.
2. Open **Zik 2 Control**, tap **Choose paired headphones**, grant Nearby devices, and select the headphones. A renamed device can also be selected.
3. Check the live battery value, then change **Noise control mode** between **Cancellation** and **Street mode**. Open **Headset → Refresh** to read the settings again. Use **Headset → Connection details** to review the most recent exchanges or copy the log. After a connection failure, the same option appears on the home screen.

**Try demo** opens a simulated headset and does not request Bluetooth permission. Demo profiles and EQ drafts have separate storage from live settings.

## Controls

| Area | Available in this build |
| --- | --- |
| Headphone status | Battery, charging status when reported, firmware version |
| Noise control | On/off, two cancellation strengths, two Street Mode strengths, off, separate call-time setting |
| Equalizer | On/off, the full thumb EQ wheel, seven shortcuts, Smart Audio Tuning, and a five-band frequency/Q/gain editor |
| Concert Hall | On/off, room type, speaker angle |
| Headset preferences | Head detection, automatic Bluetooth connection, auto power-off |
| Local profiles | Save and recall recognized, readable sound settings together |

A setting change goes through the headphone control channel. For settings the Zik 2 can report, the app reads the setting back and checks it. The five-band editor sends all 15 parameters after **Apply** and waits for a matching command acknowledgment. Individual bands have no verified readback. The editor opens a local draft or flat template and describes the source. **Save draft** stays on the phone. Profiles save readable settings separately from this draft.

The owner reported that 0.1.0 worked with their Galaxy S25 and Zik 2.0. The 0.3.0 wheel and headset-data queries have been tested in software. They still need testing on the physical headset. The release focuses on local headphone controls.

## Build and test

Open the source directory in Android Studio with Android SDK Platform 35 and JDK 17. The Gradle build uses Android Gradle Plugin 8.8.2. A Gradle 8.10.2 installation can run `gradle assembleDebug` from this directory.

The APK delivered with this project was built with the included Bash script, Android SDK Platform 35, Build Tools 35.0.0, JDK 21 and Python 3. For a locally signed build, set `ANDROID_HOME` and `ZIK_KEYSTORE` to your SDK and keystore paths, respectively, then run `bash build.sh`. The Android signer prompts for the keystore password. Use `ZIK_PASSFILE` for unattended local builds. Android requires the same signer to install one build as an update to another.

Run `bash test.sh` for the Java protocol, headset and parametric EQ tests. The source structure is shared by the Android Studio and direct SDK builds.

| Component | File |
| --- | --- |
| Hardware connection, timeouts, diagnostics | `BluetoothLink.java` |
| Framing, multipart XML and response matching | `ZikProtocol.java` |
| Settings, command arguments and readback | `Headset.java` |
| Hardware-free settings implementation | `DemoLink.java` |
| Five-band editing and argument validation | `ParametricEditor.java` and `Parametric.java` |

## Compatibility evidence

The uploaded Parrot Audio Suite 2.8 belongs to the first-generation Zik. The Parrot Zik application for Zik 2.0 is `com.parrot.zik2`. The archived 1.91 build 219004 has SHA-256 `567bffc99603cef2362c7e25772c73b7d20eac983cdf8eba2997604dee9dc729`. Its FFT, three OpenGL controls and support libraries ship for 32-bit architectures. Samsung documents 64-bit-only app support from the Galaxy S24 onward. The new client uses its own app ID and contains no Parrot APK, artwork, binaries or signing files.

[Parrot Zik 2 user guide](https://www.parrot.com/assets/s3fs-public/2021-09/zik-2_user-guide_uk.pdf) · [Parrot Zik 1.91 build metadata](https://www.apkmirror.com/apk/parrot-sa/parrot-zik/parrot-zik-1-91-release/parrot-zik-1-91-android-apk-download/) · [Samsung 64-bit app support](https://docs.samsungknox.com/dev/knox-sdk/kbas/kba-1150-sunsetting-32-bit-app-support-on-samsung-devices/)

The Zik 2 Bluetooth service UUID, framing and commands were cross-checked against earlier interoperable clients and the archived Android app. The app independently implements the protocol. Display typography uses Barlow Semi Condensed, licensed under the SIL Open Font License included in `assets/licenses/Barlow-Semi-Condensed.txt`.

[Zik2ctl](https://github.com/kradhub/zik2ctl) · [Zik Manager](https://github.com/lainwir3d/Zik_Manager) · [pyParrotZik](https://github.com/m0sia/pyParrotZik)
