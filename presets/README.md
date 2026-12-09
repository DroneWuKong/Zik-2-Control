# Two starter EQ profiles for Zik 2

**Reference** sets all five band gains to zero. **Gentle bass** adds a broad 3 dB boost centered at 80 Hz. Both are original profiles for comparing the low end on the same pair of headphones. Reference means zero added EQ gain. The headphones, pads and fit still shape what you hear.

| Band center | Q | Reference | Gentle bass |
| ---: | ---: | ---: | ---: |
| 80 Hz | 0.8 | 0 dB | +3 dB |
| 180 Hz | 1 | 0 dB | 0 dB |
| 900 Hz | 1 | 0 dB | 0 dB |
| 2,500 Hz | 1 | 0 dB | 0 dB |
| 8,000 Hz | 0.8 | 0 dB | 0 dB |

## Import, listen and share

1. Download the JSON file to your phone. In Zik 2 Control 0.9.2, open **Profiles → Import profiles** or tap **Saved profiles → Import profiles** from the opening screen. Choose the file and confirm **Import**. The two entries are saved on this phone. [Download the starter pack](zik2-starter.json)
2. Connect to the Zik. In **Profiles → Saved profiles**, select **Reference → Apply**. Play a familiar bass passage. Select **Gentle bass → Apply** and replay it at the same playback volume. These profiles enable EQ and send one five-band curve. Keep the same noise-control and Concert Hall settings for the comparison.
3. To share your own settings, choose **Profiles → Export profiles** and save the JSON file. Export includes your whole local profile library and any five-band curves attached to those profiles. Another phone running Zik 2 Control can import that file without a Parrot account.

Applying a profile sends the values to the stock firmware over the control connection. The app checks the EQ enable state and the curve command acknowledgement. The headset interface has no verified readback for individual band gains. In a separate onboard save, one physical 2.05 headset retained the Gentle bass preset ID across a full power cycle and recalled it on request. [Compare the audible effect with the controller disconnected](../docs/preset-listening-test.md).

[Firmware observations](../FIRMWARE.md) · [2.05 on-headset persistence test](https://github.com/DroneWuKong/Zik-2-Control/issues/3)
