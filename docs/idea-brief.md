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

- First: the owner, filming with an original Canon EOS R6 and an Android phone (model unknown).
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

1. USB live view may be too slow, delayed or unavailable while recording.
2. The small preview limits focus checks. Exposure tools measure the preview, not the recorded file.
3. Audio meters, battery voltage and timecode may not be available over USB.
4. A phone-side timer can show milliseconds but may not match the camera's clip length exactly.
5. Powering the phone during long shoots is unresolved, as the cable uses its USB-C port.

| Claim | Class | Source and limit |
|---|---|---|
| R6 USB live view is 960 x 640 | source-verified | https://www.dragonframe.com/camera-setup/canon_eos_r6/, 2026-12-25. No frame rate given; not a Canon source |
| Open EOS Control describes Android USB live view and movie start/stop, Apache-2.0 | source-verified | https://github.com/js051/open-eos-control README and repository data, 2026-12-25. Targets R6 Mark III; its USB path lacks physical validation |
| 1333 Monitor offers a similar Android app over USB-C | source-verified | https://github.com/1333prod-droid/camera-monitor README, 2026-12-25. Targets R6 Mark II; claims untested |
| libgphoto2 lists R6 live view support | unknown | Search summary only; page not opened |
| Monitor+ has wired mode and pro tools for $18.99 | unknown | Search summary only; R6 USB-C support unconfirmed |
| Smooth live view while recording on this R6 and phone | unknown | Needs the hardware test |

Critique was inline, not independent.

## 7. Recommendation

Outcome: needs-evidence

Accepted by the owner:

- Build a separate Android app, testing the R6 with Open EOS Control first, then learning from or reusing its connection code.
- Version 1: live picture, minimal main screen, swipe-up settings, focus peaking, zebras, false color, histogram, frame guides, grid and LUTs.
- Recording can start and stop from the camera or phone. The phone button is enabled and configured in settings.
- A thin red border and a minutes, seconds and milliseconds timer at top center appear while recording.
- Footage records to the camera's card.
- Main tradeoff: one cable, in exchange for a lower-resolution preview.

Not chosen: writing the camera connection from scratch (slowest and riskiest); contributing to Open EOS Control (interface depends on its maintainers); HDMI first (extra hardware).

Next action: run the hardware test. If it passes, move to specify. If USB-C proves unusable, reconsider HDMI first.

## 8. Open questions

| Unknown | Consequence | Status | How to settle it | Owner |
|---|---|---|---|---|
| Does USB live view stay usable while recording? | Decides whether USB-C can work | blocking | 10-minute hardware test | Project owner |
| Which phone, and does it support USB host mode? | Without it the cable cannot work | blocking | Name the model; same test | Project owner |
| Is border and timer delay acceptable? | Affects trust in the recording signal | nonblocking | Compare with the camera screen | Project owner |
| Which telemetry can the R6 send over USB? | Limits later versions | nonblocking | Check once connected | Unassigned |
| Which open-source license? | Affects code reuse and credits | nonblocking | Choose before publishing | Project owner |
