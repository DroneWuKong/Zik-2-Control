# Zik 2 Control 0.9.3 headset test

Install `Zik-2-Control-0.9.3.apk` on the S25 and choose **Update** over 0.9.0 or 0.9.2. Your phone keeps the existing profile library. The app can exercise the headset test on firmware **2.01 or 2.05**. The two EQ choices are built in.

## Try a real onboard preset

1. Connect your Zik 2.0. Open **Headset → 2.05 headset test**. Opening the panel reads the firmware and active preset ID.
2. Select **Gentle bass** or **Reference**. Tap **Save test preset → Save on headset** once. This applies the five-band curve, enables EQ, and requests a new named preset on the headphones. The panel displays the ID returned by the save and whether a separate read found it active. **Copy report** saves the result to your clipboard.
3. Power the headset off and back on, reconnect, and open the same panel with the same curve selected. Use **Copy report** before pressing **Recall saved ID**. This records whether the headphones selected that ID on their own. Recall is a separate test of whether an explicit selection works.

If a save is unconfirmed, copy the result before starting another. A second save can create an additional preset. Zero is useful as a starting ID. A new positive ID from the save reply identifies the new preset. The device's acoustic response and persistence across power loss require a physical test.

## Try the sounds and gesture

Open **Cue & gesture preview** from the opening screen or the Headset tab. Choose Menu, Volume or Shutdown, then tap **Play new cue**. To compare to the stock recording, select your copy of Parrot’s 2.05 PLF. The bench checks the file digest locally. The default level-matching option makes the two sounds easier to compare. The WAV export uses Android’s file picker.

In **Preset prototype**, double-tap the pad on the phone to switch between the two simulated presets. This is a design preview. The physical ear cup follows its factory gestures. The APK installs on the phone. Updating the headset is a separate operation using Parrot’s stock updater.

[Stock update guide](https://github.com/DroneWuKong/Zik-2-Control/blob/main/docs/stock-205-update.md) · [Official stock 2.05 image](https://www.parrot.com/assets/s3fs-public/2021-09/zik_release_2.05.plf) · [Physical test record](https://github.com/DroneWuKong/Zik-2-Control/issues/3)
