# Audio inside Zik 2 firmware 2.05

Parrot's 2.05 package contains **61 named files**, including **21 WAV entries with 17 distinct file hashes**. Every WAV is mono, 16-bit PCM at 16,000 Hz. The durations range from a 0.125-second acknowledgement to a 5.772-second ringtone.

The downloaded file was 7,178,232 bytes and its calculated SHA-256 was `610b95d7b31b7cf3919d1c6aeb1113882d80a3b2b799406c46561a835cc5a850`. The available handset observation covers firmware 2.01. An image of that exact version remains unavailable for comparison.

[Official Parrot 2.05 file](https://www.parrot.com/assets/s3fs-public/2021-09/zik_release_2.05.plf) · [Headset observations](../FIRMWARE.md)

## Packaged sounds

Names indicate likely roles for the flight-mode, shutdown, connection, menu feedback, volume and ring sounds. The event mappings for `sonar`, `bell`, `drip`, `glass`, `tic`, `boum` and `AerialSound` remain unverified. Comparing the hashes confirms four identical pairs across the two directories. The connection clip matches `on.wav`, the shutdown clip matches `off.wav`, and both menu confirmation and rejection clips match their `ok.wav` and `ko.wav` counterparts. No supported owner control for replacing these recordings was identified.

| Packaged WAV | Channels | Rate (Hz) | PCM bits | Frames | Duration (s) |
| --- | ---: | ---: | ---: | ---: | ---: |
| <code>Soprano/Common/Sounds/Wav/AerialSound.wav</code> | 1 | 16000 | 16 | 35421 | 2.214 |
| <code>Soprano/Common/Sounds/Wav/bruit_connection.wav</code> | 1 | 16000 | 16 | 10266 | 0.642 |
| <code>Soprano/Common/Sounds/Wav/bruit_menu_ko.wav</code> | 1 | 16000 | 16 | 2200 | 0.138 |
| <code>Soprano/Common/Sounds/Wav/bruit_menu_ok.wav</code> | 1 | 16000 | 16 | 1999 | 0.125 |
| <code>Soprano/Common/Sounds/Wav/bruit_ring.wav</code> | 1 | 16000 | 16 | 15528 | 0.971 |
| <code>Soprano/Common/Sounds/Wav/bruit_ring1.wav</code> | 1 | 16000 | 16 | 92351 | 5.772 |
| <code>Soprano/Common/Sounds/Wav/bruit_shutdown.wav</code> | 1 | 16000 | 16 | 12505 | 0.782 |
| <code>Soprano/Common/Sounds/Wav/bruit_volume.wav</code> | 1 | 16000 | 16 | 9840 | 0.615 |
| <code>sounds/prompt/bell.wav</code> | 1 | 16000 | 16 | 3199 | 0.200 |
| <code>sounds/prompt/boum.wav</code> | 1 | 16000 | 16 | 6405 | 0.400 |
| <code>sounds/prompt/drip.wav</code> | 1 | 16000 | 16 | 2231 | 0.139 |
| <code>sounds/prompt/flight_off1.wav</code> | 1 | 16000 | 16 | 7798 | 0.487 |
| <code>sounds/prompt/flight_on1.wav</code> | 1 | 16000 | 16 | 7798 | 0.487 |
| <code>sounds/prompt/glass.wav</code> | 1 | 16000 | 16 | 12029 | 0.752 |
| <code>sounds/prompt/ko.wav</code> | 1 | 16000 | 16 | 2200 | 0.138 |
| <code>sounds/prompt/off.wav</code> | 1 | 16000 | 16 | 12505 | 0.782 |
| <code>sounds/prompt/ok.wav</code> | 1 | 16000 | 16 | 1999 | 0.125 |
| <code>sounds/prompt/on.wav</code> | 1 | 16000 | 16 | 10266 | 0.642 |
| <code>sounds/prompt/sonar.wav</code> | 1 | 16000 | 16 | 11991 | 0.749 |
| <code>sounds/prompt/tic.wav</code> | 1 | 16000 | 16 | 3715 | 0.232 |
| <code>sounds/ring/oldphone.wav</code> | 1 | 16000 | 16 | 15528 | 0.971 |

## Audio components and owner controls

| Component | Evidence in the 2.05 package | What an owner can verify |
| --- | --- | --- |
| Presets | The embedded SQLite schema includes five frequency/Q/gain triplets, virtual room and angle, EQ-wheel coordinates and track tags. Four queries select by song and artist, album and artist, artist alone, or genre. The first three normalize the compared text using SQLite's `lower()`. | The phone app can read the active preset ID, bypass state and synchronization counter. A stored positive ID can be recalled and checked. Creating and retaining a named preset through a power cycle on 2.01 remains a hardware test. |
| Music and calls | The Zik 2 routing file `tala_cuba.xml` defines 15 logical devices and 20 routes, including high-quality music, Bluetooth call input/output, microphone and feedback inputs. Call configurations name narrowband and wideband transmit and receive chains, mic and accelerometer inputs, EQ and limiting. | On the owner's unit, audio input reported A2DP during music playback. Which pipeline blocks activate on individual calls remains unmeasured. |
| Noise control | The package contains three noise-controller assets, a peripheral coprocessor firmware image and references to feed-forward and feedback filters and microphone calibration. | The controls already expose cancellation strength, Street mode and call-time settings. Replacing internal filter chains would require hardware-specific DSP documentation and a validated development and recovery workflow. |
| Touch and prompts | Touchpad firmware, both groups of WAVs and voice components are present. | The inventory can identify and compare assets. It does not establish a supported prompt installation mechanism on the headphones. |

The unit running 2.01 returned playing status, track metadata, A2DP, active preset ID 0, bypass off and sync counter 0 after intermittent failures. Those successful reads establish a control connection and several working features. The firmware package alone cannot establish live behavior, selection priority, or acoustic performance on a particular pair.

## Reproduce the inventory

From the repository root, run the following command with a locally downloaded image. Python 3 and its standard library are sufficient.

```sh
python3 tools/inspect_firmware.py --expected-sha256 610b95d7b31b7cf3919d1c6aeb1113882d80a3b2b799406c46561a835cc5a850 zik_release_2.05.plf
```

The default JSON includes the nested packages, named files, WAV formats, frame counts, durations and individual sound-file digests. Add `--wav-table` to reproduce the table above. The reader checks the structure of uncompressed PLF v12 containers and inspects WAV headers and PCM lengths. The optional digest checks exact file identity against the supplied value. Inspection runs offline and writes its results to standard output.
