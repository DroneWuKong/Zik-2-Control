# What Zik owners want from 2.05

Feedback from r/parrotzik, r/headphones and r/Surface points to two distinct needs. Owners want to tune and share presets after the original service stops working, and some want to operate those presets from the headphones. These reports cover different generations and generally omit the installed firmware version.

| Owner report | What we can do for Zik 2 |
| --- | --- |
| A Zik 2 owner could install the old Android app but could not register. In another thread, people could adjust sound manually but could not load shared presets. | The [starter pack](../presets/README.md) contains two original five-band curves. The files import and export locally in 0.9.2. The old community catalog and its original tunings remain unavailable to this project. [Zik 2 registration](https://www.reddit.com/r/parrotzik/comments/1999aav/parrot_zik_2/) · [Shared presets](https://www.reddit.com/r/headphones/comments/x3qosw/anyone_out_there_still_using_parrot_zik/) |
| An owner of several generations including two Zik 2 pairs explicitly wanted physical buttons for choosing their own presets. A Surface owner could play music from a Zik 2 while the Windows app could not see it. | First test whether a named onboard preset survives disconnect, switching sources and a power cycle. A phone profile or a successful Bluetooth music connection alone cannot answer this. [Preset-button request](https://www.reddit.com/r/headphones/comments/x3qosw/anyone_out_there_still_using_parrot_zik/) · [Zik 2 on Surface](https://www.reddit.com/r/Surface/comments/2qxjf9/parrot_zik_20_and_their_audio_suite_programme/) · [2.05 test](https://github.com/DroneWuKong/Zik-2-Control/issues/3) |
| A Zik 2 owner described false pauses when tilting their head, unwanted touch inputs and repeated feedback beeps. They also reported a separate loud burst with an unknown cause. | The stock head-detection switch can isolate false pauses. The [standalone cue previews](firmware-205-cues.md) let owners audition quieter sounds. Replacing a sound would still leave the false input or unexpected burst to diagnose. Hardware touch sensitivity, trigger rate and acoustic output remain unmeasured. [Zik 2 report](https://www.reddit.com/r/headphones/comments/6eujnb/my_terrible_experience_of_the_parrot_zik_20/) |
| An original-Zik owner reported losing Bluetooth and USB access after loading Zik 2 firmware. The two posts about that incident came from the same person. | The [stock file checker](stock-205-update.md) identifies the exact 2.05 image and can compare the copied main firmware version before and after. The model on the physical pair still matters. [Wrong-generation report](https://www.reddit.com/r/parrotzik/comments/1899u5o/parrot_zik_mistake_firmware/) |

## Can a touch gesture select the next preset?

The stock image includes the preset activation command and a separate touchpad image. None of its 13 named XML configuration files exposes a gesture assignment. We found no touch-to-preset mapping in the stock control commands or archived Parrot 1.91 Android client. Parrot documents taps and swipes for playback, tracks and volume. Binding a preset to an existing gesture would require resolving the potential conflict with those functions. The ability to install such a change remains unverified.

[Zik 2 hardware guide, page 8](https://fccid.io/m/b4f8e8b1823747dbe5d9478acc305a206e794fd115b4746725ec53899c39da07.pdf#page=8) · [Firmware evidence](../FIRMWARE.md)

## Earlier community work

There was prior community development. In an older 64-bit APK thread, a Pixel 7 owner reported the app launched and crashed during headset synchronization. Later comments say the download disappeared. The dedicated subreddit also has a pinned emulator workaround. Its author reported success, while another user heard audio but could not establish control of the headset through it. A separate Zik 3 developer reported testing an Android controller on an S22 and S25 Ultra. Evidence for that project concerns Zik 3.

[Earlier community APK reports](https://www.reddit.com/r/parrotzik/comments/1135bod/deleted_by_user/) · [64-bit phone thread](https://www.reddit.com/r/parrotzik/comments/1i4pxzp/how_to_run_the_zik_app_apk_on_64bit_phones/) · [Zik 3 developer report](https://www.reddit.com/r/headphones/comments/1qrwelj/is_there_a_way_to_update_the_parrot_zik_3_even/)
