# Music, calls and noise control in Zik 2.05

The stock 2.05 configuration gives us a specific hardware experiment. Start Bluetooth music, receive a normal phone call, hang up, then record whether media resumes at the headphones. Also try starting music during a call. The firmware describes different behavior in those two cases. The Galaxy S25 previously showed intermittent control reads and output-selection trouble on 2.01. Whether the call rules explain either symptom remains open.

## What happens when a call arrives

The file `configs/tamtam.xml` identifies the ongoing and incoming sessions separately. Its Bluetooth streaming session uses `VD_MUSICHQ_OUT`. Its communication session lists microphone, speaker, Bluetooth SCO input/output and echo feedback devices.

| Ongoing session | New session | Action for ongoing session | Action for new session |
| --- | --- | --- | --- |
| Bluetooth music | Call | Abort | Play |
| Call | Bluetooth music | Play | Delay |

The rules cover session admission. Resumption also depends on the player and phone. These rules do not predict what Samsung’s output picker displays.

## Audio routes and rates

The tool resolves each virtual device in `configs/tala_cuba.xml` against its named OS provider **and configuration ID**. The file defines 15 virtual devices and 20 route entries.

| Route | Configured internal format |
| --- | --- |
| High-quality music output | Stereo, 48 kHz, 32-bit sample format |
| Bluetooth SCO call input and output | Mono, 8 kHz for configuration 0 or 16 kHz for configuration 1, 16-bit samples |
| Call speaker | Mono, 8 kHz or 16 kHz, 16-bit samples |
| Spoken prompt and short beep at 16 kHz | Both reach the 16 kHz mono speaker. The prompt specifies the `bli4` sample-rate converter, the fast beep specifies `none`. |

These are internal formats. The Bluetooth music codec and the physical converter’s precision require separate evidence.

In `configs/tango_cuba.xml`, the narrowband receive/transmit chains contain 23/43 processing blocks, and the wideband chains contain 26/53. The four named mic inputs and speaker feedback are configured for 16 kHz in wideband transmit, while the accelerometer input stays at 8 kHz. The tool drops one decorative all-hyphen XML comment that standard parsers reject. It counts direct block elements and excludes commented-out blocks. Other call configurations are bundled too. A live call on the owner’s unit is needed to identify which configuration runs.

## Noise-control profiles

Each binary begins with three little-endian 32-bit words. For all three assets they equal zero, a data-region length, and a trailing index length. Every 32-bit word in that index is a four-byte-aligned offset within the data region.

| Resource under `data/` | Total bytes | Data bytes | Index words |
| --- | ---: | ---: | ---: |
| `noiseController` | 18,332 | 17,892 | 107 |
| `noiseController_COMM` | 18,332 | 17,892 | 107 |
| `noiseController_W2` | 16,796 | 16,372 | 103 |

The first two files have identical headers and trailing indexes. Exactly 483 bytes differ at corresponding positions within the data. W2 has a different index and a smaller data region. The filter meanings, runtime selection and audible response remain unverified. These counts alone cannot establish which profile would cancel more noise.

## Reproduce

```sh
python3 tools/firmware_audio.py /path/to/zik_release_2.05.plf
python3 -m unittest discover -s tools -p 'test_firmware_audio.py'
```

The first command verifies the reference image digest, reads the local file and prints JSON. The second exercises routing, call precedence, different microphone rates, and noise index bounds using generated fixtures. Both run offline.

[Stock 2.05 and physical observations](../FIRMWARE.md) · [Firmware sound inventory](embedded-audio.md)
