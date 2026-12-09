# Zik 2 Control Clean 0.9.4

This release removes the headset test panel, gesture and cue preview, demo button and test tone from the installed app. Sound, Headset and Profiles retain their everyday controls. The app can save and recall onboard EQ presets. Head detection can stay off.

[Download the signed Clean APK](https://github.com/DroneWuKong/Zik-2-Control/releases/download/v0.9.4-clean/Zik-2-Control-Clean-0.9.4.apk) · [APK checksum](SHA256SUMS)

## Install on the S25

Open the APK and choose **Install**. Android installs **Zik 2 Control Clean** beside the original app. Version 0.9.4 Clean uses package `dev.jeremiah.zik2.clean`, version code 13, and a separate signing certificate. The original 0.9.3 signer was unavailable for this build. Keep 0.9.3 installed to retain its local settings. Each app needs its own **Nearby devices** permission. Use one controller connection at a time.

- **Sound profiles.** In 0.9.3, choose **Profiles → Export profiles**. Open **Profiles → Import profiles** in Clean and select the saved file. Standalone EQ drafts, track rules and phone-side headset shortcuts remain in the original app.
- **Presets on your headphones.** Disconnect the old controller and connect Clean. To recall a preset by a known ID, open **Headset → On-headset preset → Enter preset ID**. For the Gentle bass preset that returned ID 1, enter **1** and tap **Recall & remember**. Clean checks the ID the headphones report before remembering it. **Headset → Headset EQ presets** also lets you create a new named preset on the headphones.
- **Ear-cup gestures.** The headphones keep their existing firmware and touch controls. Our investigation of 2.05 found a compiled touchpad image. Assigning a new physical gesture remains an open firmware question. [Gesture findings](../../docs/community-requests.md#can-a-touch-gesture-select-the-next-preset)

The APK signature is verifiable with Android SDK `apksigner verify --print-certs`. The Clean signer SHA-256 is `da3dbaf26fa0edfeb97e97b409f1bce7d768e53e6d5771cabc8f4fa6aded8c2b`.
