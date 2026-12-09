# Softer headset sounds for Zik 2.05

We designed three original feedback sounds against named resources in the stock firmware. Menu confirmation uses two rising notes, the volume cue is a brief single tap, and shutdown uses three descending notes. Play these standalone WAVs on a phone or computer to compare the designs.

To compare the cues or try the gesture prototype, download the standalone HTML file and open it in a browser. The gesture pad responds to touches on that page. [Download source file](205-test-bench.html?raw=1) · [Listen to menu confirmation](audio/menu-ok-205.wav) · [Listen to shutdown](audio/shutdown-205.wav)

| Cue | Stock WAV filename | Frames | Duration | Stock digital peak | Preview digital peak |
| --- | --- | ---: | ---: | ---: | ---: |
| `menu-ok` | `bruit_menu_ok.wav` | 1,999 | 125 ms | −11.92 dBFS | −24.00 dBFS |
| `volume` | `bruit_volume.wav` | 9,840 | 615 ms | −12.00 dBFS | −24.00 dBFS |
| `shutdown` | `bruit_shutdown.wav` | 12,505 | 782 ms | −12.00 dBFS | −24.00 dBFS |

All three resources live under `Soprano/Common/Sounds/Wav/`. We verified each against the Parrot 2.05 download. Every generated file matches the corresponding stock resource's 16 kHz mono PCM format, 16-bit sample width and frame count. The measurements compare digital peak levels in the files. The audible volume depends on the playback device and its settings.

## Make a preview

From the repository root, choose a locally downloaded stock 2.05 image, a cue and a new WAV filename.

```sh
python3 tools/design_cue.py zik_release_2.05.plf volume quiet-volume.wav
```

For a quieter menu sound, set the peak in dBFS. The default is −24. Accepted values range from −60 to 0.

```sh
python3 tools/design_cue.py zik_release_2.05.plf menu-ok quiet-menu.wav --peak-dbfs -30
```

The tool verifies the input image against the project's recorded Parrot download, reads the selected resource's format and synthesizes a fresh waveform. It writes one new WAV. It opens the firmware read-only and rejects an existing output filename.

The proposed event names come from the package filenames. Playback triggers, output levels on a physical Zik running 2.05, and support for installing modified assets remain unverified.

[Firmware image sources and observations](../FIRMWARE.md) · [Full 2.05 sound inventory](embedded-audio.md)
