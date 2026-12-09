# Does Gentle bass stay audible with the controller disconnected?

One physical Zik 2.0 reported main firmware **2.05**. Saving Gentle bass returned preset **#1** with save counter **1**. A separate read confirmed it was active. The owner turned the headphones fully off and back on. The first active ID on reconnect was **0**. After the owner recalled the existing preset, the headphones reported active ID **1**. This establishes that the headset retained the preset ID through this power cycle. The listening comparison below tests its effect during playback.

## Two passes on the S25

[Download bass-check.wav](https://raw.githubusercontent.com/DroneWuKong/Zik-2-Control/main/docs/audio/bass-check.wav) and open it in the same music player for both passes. The eight-second clip repeats a bass line and a higher tap. Gentle bass requests a modest 3 dB boost near 80 Hz. Listen for the weight of the bass relative to the tap. Use a comfortable fixed volume, the same headphone fit, and the same ANC and Concert Hall settings. If automatic profile switching is on under **Profiles → Track rules**, turn it off for the comparison.

1. **Hear preset.** On a fresh 0.9.4 Clean installation, choose **Headset → On-headset preset → Enter preset ID** and enter **1** for the previously saved Gentle bass preset. On later passes use **Recall** from the same menu. In the older 0.9.3 test build, use **Headset → 2.05 headset test → Gentle bass → Recall saved ID**. Once the app confirms #1, open **Sound → Equalizer → Compare headset preset → Hear preset**. In **Headset → Read headset data**, record active ID and bypass. Expect **1 / Off**. Tap **Headset → Disconnect** inside the app, keep the Zik selected for Bluetooth media, and play the clip from the start.
2. **Bypass preset.** Reconnect in Zik 2 Control and recall the same saved ID. Choose **Bypass preset** in the same comparison menu. Read the headset data again and record what it shows. Expect bypass **On**. Tap the app’s **Disconnect** and replay the same file from the start at the same volume.
3. **Restore.** Reconnect, recall #1 and select **Hear preset** to listen with Gentle bass again. Restore your track-rules preference if you changed it.

If a read fails or the sound comes from the phone, set that pass aside. A reported difference tests what was audible on this setup. The preset ID alone cannot establish how much the acoustic response changed. Playback from another source is a separate test.

**Send back one line** with the observed IDs, bypass states and what you heard. You can copy this line. `Hear: ID __ / bypass __. Bypass: ID __ / bypass __. Bass sounded fuller with __ / same / unsure.`

[Preset values](../presets/README.md) · [Bypass readback](../src/dev/jeremiah/zik2/HeadsetInspector.java) · [Clip generator](../tools/make_bass_check.py)
