# Stock Zik 2.0 update to 2.05

This pair reported **2.01** before the update and **2.05** afterward. Parrot lists **2.05** specifically for the **Zik 2**. Zik 2 Control 0.9.2 can read the installed version on the S25. Firmware installation requires a separate updater. [Post-update headset test](preset-listening-test.md)

[Parrot’s Zik downloads](https://www.parrot.com/en/support/documentation/zik) · [Physical 2.01 baseline](../FIRMWARE.md)

## Identify the stock file

Download `zik_release_2.05.plf` directly from Parrot. The project measured **7,178,232 bytes** and SHA-256 **`610b95d7b31b7cf3919d1c6aeb1113882d80a3b2b799406c46561a835cc5a850`**. This digest identifies the exact file we inspected. On Windows, `Get-FileHash .\zik_release_2.05.plf -Algorithm SHA256` prints the digest. A browser error page saved with a PLF extension will fail this check.

[Stock 2.05 download from Parrot](https://www.parrot.com/assets/s3fs-public/2021-09/zik_release_2.05.plf)

From a checkout of this project, run `python3 tools/stock_205.py zik_release_2.05.plf` to verify the file offline. Confirm that the physical headphones are **Zik 2.0**. A checksum identifies a file, and the copied software report contains a version only. An original-Zik owner described losing both USB and Bluetooth after using the Zik 2 file. [Owner report](https://www.reddit.com/r/parrotzik/comments/1899u5o/parrot_zik_mistake_firmware/)

Before the update, save **Headset → Firmware details → Copy** as `before.txt`. Run `python3 tools/stock_205.py zik_release_2.05.plf --before-report before.txt` to check that version against the 2.05 target. After installation, save a fresh report as `after.txt` and run `python3 tools/stock_205.py zik_release_2.05.plf --headset-report after.txt`. Exit code 0 means each requested check matched. Code 2 indicates a conflicting, unreadable or simulated headset report. Code 1 signals a file or digest error.

## How Parrot delivered updates

- **Original Parrot app.** Its Zik 2.0 guide puts software updates on the last screen of **Settings**. If the original app on a compatible device offers **2.05** for this pair, follow the prompts it presents. The archived Parrot 1.91 app tells the owner to keep the update screen open and the phone unlocked during transfer. Availability of the old update service and the original app on Android 17 remains unverified.
- **Computer and micro-USB.** Page 12 of Parrot’s Zik 2.0 guide identifies this as the other update route. Page 6 explains that the power button blinks white when charging finishes. The guide omits the model-specific file destination and the action that starts installation. Obtain those instructions from the original updater or Parrot before attempting a manual transfer. The download name above is the server filename.

[Original app guide, page 22](https://www.parrot.com/assets/s3fs-public/2021-09/zik-2_user-guide_uk.pdf#page=22) · [Parrot Zik 2.0 hardware guide, page 12](https://assets.kogan.com/files/usermanuals/Zik-2_Quick-start-guide_UK-FR-SP-DE-IT-NL-PT-AR.pdf#page=12)

If a removable drive appears on the computer, one identification clue is the FAT16 volume template labeled `zik_update` in the stock 2.05 image. How the physical 2.01 headset identifies itself over USB and which transfer filename it expects remain unverified.

## Confirm on the S25

Use Zik 2 Control **0.9.2** with the physical pair. A pre-update and a post-update reading from the same app version make changes easier to interpret.

| Check | What to record |
| --- | --- |
| Firmware | Open **Headset → Firmware details → Copy** and save the report. A fresh **Main firmware 2.05** reading confirms the installed version. |
| Music | Play a familiar track and listen through the headphones. In **Headset → Read headset data**, record the audio input, playing status and artist/title. The S25 previously returned `a2dp`. If playback goes through the phone, check the S25 **Media output** selector. |
| Battery | On **Headset → Refresh**, record the battery percentage or the displayed status. If it is unavailable, keep that result and record one retry. The earlier 2.01 battery reads failed while other controls answered. |
| Preset and reconnect | Record active ID, bypass and sync counter. After the updater has finished and 2.05 has been confirmed, power-cycle and reconnect, then repeat the reads. A returned ID of 0 is a valid observation. Recall can be tested when an existing preset has a positive ID. |

A copied firmware report and one **Headset data** screenshot during playback are enough to document the main result. For a failed read, **Headset → Connection details → Copy** captures the exchange diagnostics.
