# Parrot Zik 2 firmware findings

A physical Galaxy S25 running Android 17 and app 0.9.0 read **2.01** from the headset’s firmware field. Parrot lists **2.05** for Zik 2. During this investigation Parrot’s assets server served the 2.05 image. The download button on its English support page returned an HTML 404 page. A stock 2.01 image and a manufacturer changelog covering 2.01 through 2.05 remain unverified. An exact feature or sound-quality comparison between the releases remains open.

[Parrot’s Zik downloads](https://www.parrot.com/en/support/documentation/zik) · [Verified direct Parrot 2.05 file](https://www.parrot.com/assets/s3fs-public/2021-09/zik_release_2.05.plf)

## Working with stock 2.05

The active research target is 2.05. The S25 has now read main firmware **2.05** from this pair. The stock image can be checked locally and the firmware tools run without a headset.

In app 0.9.3, **Headset → 2.05 headset test** requests creation of a named onboard preset, records the ID assigned by the headset, and checks its active ID on reconnect. **Cue & gesture preview** opens a local sound comparison and gesture simulator. The phone’s profile list was observed with both starter names in 0.9.0. On one physical 2.05 headset, Gentle bass saved as preset #1 and a separate read confirmed it was active. The owner powered the headset fully off and back on. The first active ID on reconnect was 0. Explicit recall of #1 then succeeded and the latest active ID was 1. The save counter was 1. [Physical result and listening test](docs/preset-listening-test.md). [Test instructions](releases/v0.9.3/README.md)

| Task | Result |
| --- | --- |
| [Prepare the stock update](docs/stock-205-update.md) | Identify the exact Parrot file and confirm the main firmware reading after installation. |
| [Inspect music, calls and ANC](docs/firmware-205-audio.md) | Read the music and microphone routing and compare all three noise-control resources in the package. |
| [Design a feedback sound](docs/firmware-205-cues.md) | Generate and listen to original menu, volume and shutdown sounds using the stock formats and durations. |
| [Try the community-inspired EQ pack](presets/README.md) | Compare a zero-gain reference and a modest bass boost using five-band EQ on the headset. |

[Owner requests and the evidence for ear-cup preset selection](docs/community-requests.md)

## Observations on the physical 2.01 headset

| Read | Galaxy S25, Android 17, Zik 2 Control 0.9.0 |
| --- | --- |
| System controls | Head detection on, auto-connect on, auto power off 30 minutes |
| Concert Hall | Enabled, living room, 120° |
| Playback | The app initially logged I/O errors. A later snapshot returned track title, artist, album, playing status and A2DP input on the same app and firmware versions. |
| Preset state | The later snapshot returned active ID 0, bypass off and sync counter 0. This provides no positive preset ID for a recall test. |
| Battery | The recorded battery queries returned I/O errors. A physical battery percentage remains unconfirmed. |

Version 0.9.0 logged only the exception class for several errors, so the physical cause of the intermittent reads remains unknown.

## Evidence from the 2.05 image

| Check | Result |
| --- | --- |
| Container | Parrot PLF, header version fields 2, 5 and 0 |
| Size | 7,178,232 bytes, matching the declared file length |
| SHA-256 calculated from the downloaded bytes | `610b95d7b31b7cf3919d1c6aeb1113882d80a3b2b799406c46561a835cc5a850` |
| Control interface | All 75 distinct command templates in the archived zik2ctl inventory match strings in this image |
| Preset storage | The embedded SQLite table definition for `name_preset` contains five frequency/Q/gain triplets, Concert Hall room and angle, EQ wheel position, and artist, album, song and genre matching fields |

The hash identifies the file examined here. I did not find a manufacturer-published checksum. Static command strings establish what the package contains. A headset reply can establish which commands a particular unit accepts.

[Independent Zik 2 firmware analysis](https://www.dpin.de/nf/computer-it-nerdine-geek/geraete-devices-toys/parrot-zik2/firmware/) · [Archived community command inventory](https://github.com/kradhub/zik2ctl/blob/master/doc/zik2_api_list)

## A first custom sound

The stock 2.05 file `sounds/prompt/tic.wav` contains 3,715 mono PCM frames at 16 kHz. We synthesized a softer cue with the same duration, sample format and file length. Its digital peak is 23.2 dB below the stock cue. You can play it as an ordinary WAV. The event that selects `tic.wav` and its playback level on the headphones still need confirmation.

[Listen to the original soft cue](docs/audio/soft-tic-preview.wav) · [All 21 WAVs and the offline inspection tool](docs/embedded-audio.md)

The 2.01 readings above serve as the pre-update baseline. The 2.05 run establishes that this pair retained an addressable preset through power loss. Listening with the controller disconnected and playing from a second source are still open tests. For a modified firmware image, acceptance by the Zik 2 updater and recovery to a known working image remain unverified. A stock 2.01 image would also let us check which 2.05 findings apply to this unit.

[On-headset preset persistence test](https://github.com/DroneWuKong/Zik-2-Control/issues/2)

## App 0.9.2 inspection and recall

**Headset → Firmware details** makes three read requests. It asks for the main firmware, PIC firmware and voice pack, the active onboard preset ID, and the headset’s raw volume. The volume scale has no verified mapping to percent or decibels. The report also lists the controls with readable values from the current session. **Copy** copies the report. A missing value records a gap in observation.

**Headset → On-headset preset → Remember preset** stores the active positive preset ID as a shortcut on the phone, scoped to this headset. **Recall** asks the headset to activate that ID and reads the active ID again. If the headset declines the request or returns a different ID, the app reports an unconfirmed recall. When the headphones have no active preset with a positive ID, there is nothing to bookmark. The **Try demo** path exercises the same screens and uses separate shortcut storage.

The archived Parrot 1.91 Android client uses the activation command with an ID and enable flag. Its preset creation flow first programs the five-band EQ and Concert Hall, then submits the preset name and optional track tags. Whether the 2.01 headset can create and retain a new named preset from our app still needs a hardware check. A useful persistence test would save a named preset, record the returned ID, reconnect, then select that ID and read it back.

The pre-update 2.01 readings came from app 0.9.0. The physical 2.05 result came from the onboard preset test introduced in 0.9.3. App 0.9.2 passed 11 JVM suites and 54 Android framework simulation tests. Its firmware report and recall of a positive ID still need physical confirmation. The APK is an Android application. The firmware image was inspected offline.

[Parrot’s Zik 2 user guide, Producer mode and presets](https://www.parrot.com/assets/s3fs-public/2021-09/zik-2_user-guide_uk.pdf)
