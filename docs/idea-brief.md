---
status: Draft
owner: "Project owner (name not given)"
updated_at: "2026-12-25"
depth: "medium"
---

# Idea brief — canon-monitor

## 1. Raw idea

I want to build an app with for connecting your phone to a canon camera (r6 in my case) to use it as a monitor for filming, I want to have a minimal interface but if you swipe up settings open and it will have everytool that you will ever need in a professional camera monitor (like Waveform, False Color, Zebras, Histogram, EL Zone, Focus Peaking, Pixel-to-Pixel Zoom (Focus Assist), 3D LUTs (Look-Up Tables), Vectorscope, RGB Parade, HDR Preview, Frame Guides / Aspect Ratio Markers, Safe Areas, Anamorphic De-squeeze, Image Flip / Mirror, Crosshair / Grid, Image Overlay (Onion Skinning), Audio Meters, Camera Control, Metadata & Telemetry (Timecode, Battery Voltage, Tally Lights), etc). but on the main page you will have just the frame that you see and what you have configured in settings, when you start recording, there should be a little red line around the adges of the screen of the phone and a time of recording with minutes, seconds and miliseconds in the top middle of the screen

## 2. Problem

- The owner wants a phone to act as a filming monitor with professional tools and an uncluttered screen (owner-reported).
- Goals: an app that is open to the owner, a chance to learn, and a free, open-source tool for everyone (owner-reported).
- No specific incident or measured demand was established.
- Desired outcome: plug in one cable, see the picture with only the chosen tools, and always know when the camera is recording.

## 3. Users

- First: the owner, filming with an original Canon EOS R6 and a OnePlus CPH2653 on Android 16.
- Later: other people using the free, open-source release. Their needs are an assumption.

## 4. Why now

No external trigger or deadline established. The motivation is learning and having an open tool.

## 5. Out of scope

Confirmed for version 1:

- iPhone: maybe later.
- HDMI input: later, but keep it possible to add.
- Listed tools beyond the core set: later. Adding tools must be easy.

Constraints from the owner: Android, direct USB-C to USB-C cable, original R6, free and open source.

## 6. Risks

1. USB live view works in short takes, but a long take, battery use and heat are untested. Total delay from lens to screen is unmeasured.
2. The small preview limits focus checks. Exposure tools measure the preview, not the recorded file.
3. Audio meters, battery voltage and timecode may not be available over USB.
4. A phone-side timer can show milliseconds but may not match the camera's clip length exactly.
5. Powering the phone during long shoots is unresolved, as the cable uses its USB-C port.

| Claim | Class | Source and limit |
|---|---|---|
| R6 USB live view is 1024 x 576 at 30 fps in movie mode on this phone | source-verified | Own test app reports, 2026-12-25, R6 firmware 3-1.9.0. Dragonframe lists 960 x 640 without naming a mode: https://www.dragonframe.com/camera-setup/canon_eos_r6/ |
| Live view stays smooth while recording | source-verified | Test app 0.2: 29.9 fps over 54 s in total, longest gap 66 ms. Test app 0.3: 29.9 fps over 20 s, longest gap 70 ms. Several short takes, not one long one |
| Recording starts and stops from both phone and camera | source-verified | Camera confirmed each change in the test app log. Clip playback not reported |
| Pulling the cable does not stop a recording if the connection skips Canon's remote control command | source-verified | Test app 0.5, mode D, owner's observation, 2026-12-25. With that command the recording stopped |
| Connecting during a recording ends it | source-verified | Test apps 0.4 to 0.6, every try, about 0.7 s after connecting in the 0.5 and 0.6 logs. Also with the camera's picture setting unchanged. Connecting without asking for a picture was not tried |
| An ended recording can leave the camera answering "busy" until the cable is unplugged | source-verified | Test app 0.6. A shorter busy spell also came with test app 0.7, which has no experimental picture setting, so that setting is not the only cause. Test app 0.8 waited for the save and it still came; the phone could still start and stop recording |
| The camera's own buttons work while connected only with Canon's remote control command | partly source-verified | Reports from test apps 0.2 and 0.3, with the command, show takes started on the camera. Test app 0.10, without it, answers "busy" on every connection, owner's observation, 2026-12-31. Not yet compared in one version |
| Recording continues when leaving the app if the connection stays open | source-verified | Test app 0.5, mode A, and test app 0.7 with the chosen connection method, owner's observations |
| Closing the app from the recent apps list behaves like pulling the cable | source-verified | Test app 0.7, owner's observation, 2026-12-25 |
| Reconnecting after a cable pull ends the recording and saves it to the card. The camera shows its computer screen and answers "busy" for a while, then works normally | source-verified | Test app 0.7, owner's observation, 2026-12-25 |
| Idle connection holds with a stay-awake message every 10 s | source-verified | Test app 0.3: about 3.5 minutes without recording activity, with the camera's Auto Power Off value at 60. The earlier disconnect's cause was never captured |
| Phone adds about 13 to 24 ms per picture | source-verified | Test app 0.3: 13 ms over under a second of pictures. Test app 0.2: about 24 ms. Test app 0.6: 23.4 ms, with 95 s of pictures in that session. Excludes camera and screen delay |
| Open EOS Control describes Android USB live view and movie start/stop, Apache-2.0 | source-verified | https://github.com/js051/open-eos-control README and repository data, 2026-12-25. Targets R6 Mark III; its USB path lacks physical validation |
| 1333 Monitor offers a similar Android app over USB-C | source-verified | https://github.com/1333prod-droid/camera-monitor README, 2026-12-25. Targets R6 Mark II; claims untested |
| libgphoto2 lists R6 live view support | unknown | Search summary only; page not opened |
| Monitor+ has wired mode and pro tools for $18.99 | unknown | Search summary only; R6 USB-C support unconfirmed |
| Smooth live view through a 10-minute take | unknown | Not run yet |

Critique was inline, not independent.

## 7. Recommendation

Outcome: ready-for-specify

Accepted by the owner:

- Build a separate Android app, learning from or reusing Open EOS Control's connection code. On this R6 that app connected but offered no live view, so the project's own test app proved the connection instead.
- Version 1: live picture, minimal main screen, swipe-up settings, focus peaking, zebras, false color, histogram, frame guides, grid and LUTs.
- Recording can start and stop from the camera or phone. The phone button is enabled and configured in settings.
- A thin red border and a minutes, seconds and milliseconds timer at top center appear while recording.
- Footage records to the camera's card.
- After a lost connection during a recording, the app asks before reconnecting, because reconnecting will probably end the recording (owner decision, 2026-12-25).
- Main tradeoff: one cable, in exchange for a lower-resolution preview.

Not chosen: writing the camera connection from scratch (slowest and riskiest); contributing to Open EOS Control (interface depends on its maintainers); HDMI first (extra hardware).

Next action: move to specify. On 2026-12-25 the owner chose to skip the 10-minute test and carry long takes as an open risk. If long takes later prove unusable, reconsider HDMI first.

## 8. Open questions

| Unknown | Consequence | Status | How to settle it | Owner |
|---|---|---|---|---|
| Does USB live view stay usable through a long take, and does the clip play back? | Decides whether USB-C can work for real shoots | nonblocking (risk accepted by the owner) | One 10-minute take with the test app; short takes already pass | Project owner |
| Is border and timer delay acceptable? | Affects trust in the recording signal | nonblocking | Compare with the camera screen | Project owner |
| Which telemetry can the R6 send over USB? | Limits later versions | nonblocking | Check once connected | Unassigned |
| Which open-source license? | Affects code reuse and credits | nonblocking | Choose before publishing | Project owner |
