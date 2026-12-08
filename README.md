# Zik 2 Control for Android

This independent Android app controls the Parrot Zik 2.0 over Bluetooth Classic. It targets the Galaxy S25 and supports Android 12 and newer. It uses Android’s Bluetooth stack, requires the Nearby devices permission, and has no Internet permission or bundled native libraries.

## Update to 0.9.2

Open the 0.9.2 APK on the Galaxy S25 and choose **Update**. The package and signing certificate match the previous releases. The update retains locally stored profiles and EQ drafts. Check the version below **Zik 2 Control** on the opening screen.

### Using the firmware already on the headset

The owner confirmed firmware 2.01 and restored audio. Open **Headset → Firmware details** for a read-only report of the main firmware, PIC firmware, voice pack, current onboard preset ID, raw headset volume, and control readbacks. Fields depend on what the connected device reports.

**Headset → On-headset preset → Remember preset** stores a shortcut to the headset’s active preset on the phone. **Recall** selects it and verifies the returned active ID. A shortcut belongs to one paired headset. If you have no active onboard preset, the app explains this when you try to remember one.

[2.05 package inspection, 2.01 evidence and remaining opportunities](FIRMWARE.md)

### When the phone plays through its speaker

On the opening screen or in **Sound** or **Headset**, tap **Check media output**. The panel shows Android’s media volume and the Bluetooth audio outputs it currently lists. **Play quiet test tone** plays a brief tone through this app’s media stream and reports where Android routed that tone. Other apps can have their own output selection. You can run this check with the Zik control session disconnected.

On a Galaxy S25, while audio is playing, swipe down from the top right, open **Media output** and select the Zik. If the selection stays on **This phone**, disconnect the control app, open **Settings → Connections → Bluetooth**, tap the gear beside the paired Zik, and check **Audio**. Reconnect from Bluetooth settings and play a local video with the control app closed. The Zik 2 manual specifies one source device at a time.

[Samsung media output instructions](https://www.samsung.com/us/support/answer/ANS10001355/) · [Samsung Bluetooth audio troubleshooting](https://www.samsung.com/us/support/troubleshoot/TSG10004679/) · [Parrot Zik 2 user guide, page 14](https://www.parrot.com/assets/s3fs-public/2021-09/zik-2_user-guide_uk.pdf)

### When the headset connects and settings stay unavailable

The owner’s 0.9.0 screenshot shows a completed control handshake, unavailable battery and 13 failed readings. The text “V2.01” appears in the advertised Bluetooth name. A firmware read from that session remains unconfirmed.

0.9.1 labels the control session **Checking**, **No data**, **Partial** or **Connected** according to results from the battery, firmware and 12 settings checks. **Retry reads** repeats the checks on the open connection. If all checks fail on an open link, the app tries the original app's client-version announcement once per session and repeats the reads. This command announces client compatibility. It does not select a phone media output or modify headset sound settings.

The original 1.91 Android client scans XML elements for answers within a surrounding document and uses **1.71** as its application protocol version. The 0.9.0 parser accepted an answer only at the document root. Old and new parsers were compared on a wrapped, path-matched reply. The newer one also handles a direct XML frame and the original four-byte-prefixed frames, including multipart replies. The specific replies from the owner’s failing session have not been captured.

**Connection details → Copy** retains the first failed exchange alongside recent ones, including the operation, failure category, received byte count and basic frame structure. Headset names, addresses, track metadata, command arguments and XML contents are omitted from the exchange history.

## Changes through 0.9.0

| Version | Addition |
| --- | --- |
| 0.4 | Automatic profile selection using the current track’s title, album, artist or genre |
| 0.5 | Producer profiles with a saved five-band parametric EQ draft |
| 0.6 | Profile import and export using Android’s document picker |
| 0.7 | Headset renaming, caller announcements and wired travel mode |
| 0.8 | Visual Concert Hall editor for room, speaker angle and effect enable |
| 0.9 | An offline profile library, launcher shortcuts and feedback showing the last profile applied |

### Match a profile to your music

1. In **Profiles**, save the current settings with a name. To include a specific five-band EQ, save a draft in the editor first and select the draft when saving the profile. Each profile uses either the wheel position or the saved five-band curve.
2. Start a track, open **Profiles → Track rules → Add rule**, select the profile and enter one or more matching fields. You can fill the fields from the current track. In **Try demo**, the demo track picker changes the same simulated metadata the rules read.
3. Enable track rules and close the dialog. The app checks about every 12 seconds while connected, open and idle. Matching is case-insensitive. All fields you enter must match. A more specific rule takes precedence. A manual adjustment takes precedence for the remainder of the current track. Track details available over Bluetooth depend on the music player.
4. **Saved profiles** on the opening screen lets you inspect, delete, import or export headphone profiles while disconnected. With the app installed and opened once, long-press its launcher icon to open **Noise control**, **Saved profiles** or **Soundstage**. The noise and soundstage shortcuts invite you to connect or try a demo when disconnected.

A profile backup contains named profiles, including any attached five-band curves. Standalone drafts and device-specific track rules stay on the phone. Import previews a merge before committing it. Files with invalid settings are rejected together. Conflicting profiles can be kept under distinct names. Profile backups do not send commands to the headset.

### Headset tools and soundstage

- **Sound → Soundstage** previews the selected room and speaker angle. Tap **Apply soundstage** to send the selection. The app checks each setting and restores the requested effect on/off state if editing the room or angle changed it. The drawing represents the requested virtual speaker positions.
- **Headset → Headset tools** reads the headset’s Bluetooth name and can change it. Spoken caller ID requires an installed voice language on the headphones. Wired travel mode displays a confirmation because it disables Bluetooth and the touch panel. Reconnect manually from Bluetooth settings to leave travel mode. A disconnect before the command acknowledgement is reported as unconfirmed.

## What changed in 0.3.0

The home and Sound screens have a touch-operated sound wheel. Drag, use the arrow keys, or tap the coordinates to enter radius and angle. The five gain readouts update as you move. On the home screen you can explore before connecting. In a connected session, tap **Apply tuning** to send the five gains to the headset and check the returned wheel coordinates. If the equalizer is off, turn it on under **Equalizer** to hear the tuning. **Profiles** saves confirmed custom wheel positions along with existing sound settings. Five-band parametric drafts remain separate.

**Sound → Equalizer → Compare headset preset** reads the current bypass state. Choose **Hear preset** or **Bypass preset** to switch the original Producer mode comparison, then the app reads it back. This compares an active on-headset preset. The difference depends on what the headset currently has loaded.

**Headset → Read headset data** takes a snapshot of the track metadata, audio input, active preset ID, bypass state and preset synchronization counter exposed by your firmware. A counter may advance on changes and is not a count of installed presets. A player can supply partial or blank metadata. Each query is independent. The demo supplies clearly simulated responses.

### Evidence from the original app and firmware

- The original 1.91 ARM and x86 thumb EQ libraries agree at each of 101 radii and 360 angles. Each position specifies five band gains. The new Java model reproduces all 181,800 gain values, including the seven 0.2.0 shortcuts. The headset protocol accepts five gains followed by radius and angle.
- The original APK packages a sample track metadata reply in `assets/1.xml`. Its Producer mode also builds preset data for the EQ, room, angle, and optional artist, album, title or genre rules. 0.9 applies metadata rules from the phone. Direct creation of presets in the headphones’ own storage remains unverified.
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
| Concert Hall | Visual room and speaker-angle editor with confirmed on/off state |
| Headset preferences | Head detection, automatic Bluetooth connection, auto power-off, headset name, caller announcements and wired travel mode |
| Local profiles | Save settings and optional EQ drafts, apply track rules, import and export backups |

A setting change goes through the headphone control channel. For settings the Zik 2 can report, the app reads the setting back and checks it. The five-band editor sends all 15 parameters after **Apply** and waits for a matching command acknowledgment. Individual bands have no verified readback. The editor opens a local draft or flat template and describes the source. **Save draft** stays on the phone. When saving a named profile, choose whether to include the saved local five-band draft.

The owner reported that 0.1.0 worked with their Galaxy S25 and Zik 2.0. 0.9.0 was tested with Android 15 framework simulation and protocol fixtures. The physical S25 and headset still need to confirm playback metadata, audible tuning, caller announcements and the wired travel transition.

## Release verification

The 0.9.2 APK has version code 11 and SHA-256 `0e0e461c8e32c7390dd3c04bdac5ee0502999d084fdd56aa247efe0606de9b95`. The package, signer and upgrade path match 0.9.1. The headset boundary remains `Headset.Link`. Demo mode uses the same firmware and preset screens. Running the feature on a physical Zik 2 with firmware 2.01 remains the open hardware check.

The 0.9.1 APK has version code 10 and SHA-256 `6d63587394a04dbc0275fc22d685664a466388a035da8fe330be7395c6e7346c`. Signature scheme v3, archive integrity, package identity, signer continuity from 0.9.0 and alignment were checked. Nine JVM suites cover the protocol and model. Android 15 framework tests exercise the diagnostic screens, the optional tone and its cancellation, and retrying an unreadable session. Physical S25 playback and settings readback still require an on-device observation.

The 0.9.0 APK has package ID `dev.jeremiah.zik2`, version code 9 and SHA-256 `07739721976a4f40b3b2f8fff67d0028085577d87e45e981f2dae3e4f6d9edda`. Versions 0.4.0 through 0.8.0 were built and signed individually. Package and certificate checks passed for the full upgrade chain and for direct updates from 0.1.0, 0.2.0 and 0.3.0. The only manifest permission is `android.permission.BLUETOOTH_CONNECT`.

The eight JVM suites shipped with 0.9.0 cover protocol framing, feature writes and readback, five-band tuning, wheel calibration, preset bypass, track matching, headset tools and Concert Hall. Android 15 simulation exercised the Activity, foreground lifecycle, actual document-provider streams, demo controls, profile recall and large type. The simulation entry point is **Try demo**. The hardware boundary is `Headset.Link`: physical sessions use `BluetoothLink` and demo sessions use `DemoLink`.

## Build and test

Open the source directory in Android Studio with Android SDK Platform 35 and JDK 17. The Gradle build uses Android Gradle Plugin 8.8.2. A Gradle 8.10.2 installation can run `gradle assembleDebug` from this directory.

The APK delivered with this project was built with the included Bash script, Android SDK Platform 35, Build Tools 35.0.0, JDK 21 and Python 3. For a locally signed build, set `ANDROID_HOME` and `ZIK_KEYSTORE` to your SDK and keystore paths, respectively, then run `bash build.sh`. The Android signer prompts for the keystore password. Use `ZIK_PASSFILE` for unattended local builds. Android requires the same signer to install one build as an update to another.

Run `bash test.sh` for the Java protocol and model suites. The `android-test` directory contains the Android 15 interface and lifecycle tests, including the simulated Bluetooth, file picker, hardware tools and rule flows. In a configured Gradle environment use `gradle testDebugUnitTest`. The interface tests render views at phone size, including 320dp width and 140% font size. The source structure is shared by the Android Studio and direct SDK builds.

| Component | File |
| --- | --- |
| Hardware connection, timeouts, diagnostics | `BluetoothLink.java` |
| Framing, multipart XML and response matching | `ZikProtocol.java` |
| Settings, command arguments and readback | `Headset.java` |
| Settings refresh and single compatibility retry | `HeadsetReadout.java` |
| Android media inventory and opt-in tone route | `MediaOutputUi.java` and `MediaRouteProbe.java` |
| Hardware-free settings implementation | `DemoLink.java` |
| Five-band editing and argument validation | `ParametricEditor.java` and `Parametric.java` |

## Compatibility evidence

The uploaded Parrot Audio Suite 2.8 belongs to the first-generation Zik. The Parrot Zik application for Zik 2.0 is `com.parrot.zik2`. The archived 1.91 build 219004 has SHA-256 `567bffc99603cef2362c7e25772c73b7d20eac983cdf8eba2997604dee9dc729`. Its FFT, three OpenGL controls and support libraries ship for 32-bit architectures. Samsung documents 64-bit-only app support from the Galaxy S24 onward. The new client uses its own app ID and contains no Parrot APK, artwork, binaries or signing files.

[Parrot Zik 2 user guide](https://www.parrot.com/assets/s3fs-public/2021-09/zik-2_user-guide_uk.pdf) · [Parrot Zik 1.91 build metadata](https://www.apkmirror.com/apk/parrot-sa/parrot-zik/parrot-zik-1-91-release/parrot-zik-1-91-android-apk-download/) · [Samsung 64-bit app support](https://docs.samsungknox.com/dev/knox-sdk/kbas/kba-1150-sunsetting-32-bit-app-support-on-samsung-devices/)

The Zik 2 Bluetooth service UUID, framing and commands were cross-checked against earlier interoperable clients and the archived Android app. The app independently implements the protocol. Display typography uses Barlow Semi Condensed, licensed under the SIL Open Font License included in `assets/licenses/Barlow-Semi-Condensed.txt`.

[Zik2ctl](https://github.com/kradhub/zik2ctl) · [Zik Manager](https://github.com/lainwir3d/Zik_Manager) · [pyParrotZik](https://github.com/m0sia/pyParrotZik)
