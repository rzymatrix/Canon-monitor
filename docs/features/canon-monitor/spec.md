---
status: Draft
owner: "Project owner (name not given)"
reviewers: []
updated_at: "2026-12-25"
feature_size: "M"
---

# Spec — canon-monitor

> **Glossary:** [CONTEXT](./CONTEXT.md)
> **Inputs used:** [idea brief](../../idea-brief.md) §1–§8; the hardware reports from the test app in `tools/live-view-test`, summarized in brief §6; the owner's answers on 2026-12-25.

## 1. Context

A filmmaker using an original Canon EOS R6 wants a larger, clearer view of the shot, with professional monitoring tools and as little as possible on screen. The first filmmaker is the owner, using an Android phone connected by a USB-C to USB-C cable (brief §2, §3, §5).

There is no deadline or outside trigger. The reasons are to learn, to have a tool that is open to the owner, and to offer it free and open source to everyone (brief §4).

The committed approach is a separate Android app that shows the live picture over the cable and builds on the connection the project's test app has shown to work in short tests. The main screen holds only the picture and the chosen tools, and everything else sits behind a swipe up. Version 1 contains a core set of tools, arranged so more can be added easily (brief §7).

What the evidence supports so far: in short takes the picture stayed at about 30 frames per second, and recording started and stopped from both the phone and the camera. The limits matter too. The longest take was about 36 seconds, and the longest untouched period about 3.5 minutes. The cause of an earlier idle disconnect was never found. The phone's share of the delay measured about 13 ms over less than a second of pictures, but 23.4 ms in the longest sample so far, about 95 seconds. Heat, battery use and the total delay from lens to screen are not measured. The owner chose on 2026-12-25 to go ahead and carry long takes as an open risk.

Later tests on the same day shaped how the link behaves. Two connection methods work, and each has a cost. With Canon's remote control command the camera's own buttons worked, but pulling the cable ends the take. Without it the take continues, but the owner reports that the camera's buttons answer "busy" on every connection (2026-12-31, test app 0.10). The normal method is now the one with working buttons, and a setting offers the other. Connecting while the camera is already recording ended the take every time it was tried, after about 0.7 seconds, and no way around it was found. Afterwards the camera's own buttons answered "busy", in one case until the cable was unplugged, while the phone could still start and stop takes. The app can learn that a take is running only after it has connected, which is too late. The owner therefore chose that the app asks before reconnecting when a take may be running.

## 2. Goals

- A filmmaker can plug in one cable and frame, focus and expose a shot from the phone.
- A filmmaker can always trust what the screen says about recording, including when the app does not know.
- A take is never ended by the app connecting or reconnecting without the filmmaker choosing it, apart from the case in AC-34.
- The main screen stays uncluttered, showing nothing the filmmaker did not choose, apart from recording status and warnings.
- A contributor can add a tool without reworking the existing ones.

## 3. Non-goals

- iPhone support: the owner wants Android first.
- HDMI input: it needs extra hardware. It must remain possible to add later.
- The other listed tools, such as waveform, vectorscope, RGB parade, EL Zone, de-squeeze and audio meters: version 1 proves the core first.
- Saving footage on the phone: the live picture is a small preview, and the camera's card holds the real footage.
- Joining a take that is already running without ending it: the R6 ended the take in every test.
- Changing camera settings such as ISO or aperture from the phone: this is camera control, which is on the later list.

## 4. User stories

### US-01: See the live picture

**As a** filmmaker
**I want** the live picture to appear with one tap after I plug in the camera
**So that** I can frame the shot on a larger screen

### US-02: Stay connected

**As a** filmmaker
**I want** the link to survive idle time, recover by itself when I am not recording, and ask me first when a take may be running
**So that** I can concentrate on filming and never lose a take to a reconnect

### US-03: Know when I am recording

**As a** filmmaker
**I want** a thin red border and a running timer during a take, and a clear sign when the app cannot tell
**So that** I never have to guess whether the camera is recording

### US-04: Record from the phone

**As a** filmmaker
**I want** a phone record button that I turn on and set up in settings
**So that** I can start and stop a take without touching the camera

### US-05: Record from the camera

**As a** filmmaker
**I want** the camera's own record button to keep working
**So that** I can use whichever is closer

### US-06: Change settings without losing the picture

**As a** filmmaker
**I want** to swipe up for a settings panel over the lower part of the picture
**So that** I can see the effect of each change at once

### US-07: Check focus

**As a** filmmaker
**I want** focus peaking
**So that** I can see which parts of the shot look sharp

### US-08: Check exposure

**As a** filmmaker
**I want** zebras, false colour and a histogram
**So that** I can spot areas that are too bright or too dark

### US-09: Compose the frame

**As a** filmmaker
**I want** frame guides and a grid
**So that** I can compose for the final picture shape

### US-10: Preview a look

**As a** filmmaker
**I want** to use built-in looks and import my own LUTs
**So that** I can judge the shot closer to its final colours

### US-11: Keep my setup

**As a** filmmaker
**I want** the app to remember my tools and settings
**So that** I can start filming without setting it up again

### US-12: Add a new tool

**As a** contributor
**I want** each tool to be self-contained
**So that** I can add one without changing the others

## 5. Acceptance criteria

### AC-01 (US-01) — happy path

**Given** the camera is on in movie mode and the filmmaker has allowed the app to use it
**When** the filmmaker connects the cable and taps Connect
**Then** the live picture appears in its true shape, without stretching or cropping

### AC-42 (US-01) — domain invariant

**Given** the app is open and there is no link, either because the camera was just plugged in or because the filmmaker left the app while no take was running
**When** the app is ready to connect
**Then** it does not connect by itself, and shows a Connect button with the advice to stop any running recording on the camera first, because connecting ends it and can lock the camera's buttons

### AC-02 (US-01) — authorization

**Given** the filmmaker has not allowed the app to use the connected camera
**When** the filmmaker refuses the phone's permission request
**Then** the app does not use the camera, explains that permission is needed, and offers to ask again

### AC-03 (US-01) — error

**Given** the app is open
**When** no supported camera can be reached, or the camera sends no picture
**Then** the app says in plain language what is wrong and what to check, such as the cable, camera power or movie mode

### AC-04 (US-02) — happy path

**Given** the live picture is showing and no take is running
**When** the filmmaker touches neither phone nor camera for 10 minutes
**Then** the live picture is still running

### AC-05 (US-02) — cross-context

**Given** a take is running on the camera
**When** the link is lost
**Then** the app sends no stop request, replaces the tally border with the amber warning, freezes the timer, marks the picture as not live, says that the camera may still be recording, and does not reconnect by itself

### AC-43 (US-02) — domain invariant

**Given** the link was lost during a take
**When** the camera can be reached again
**Then** the app still waits, and shows a Reconnect button with the advice to stop the recording on the camera first, because reconnecting ends it and can lock the camera's buttons; it connects only after the filmmaker taps it

### AC-34 (US-02) — cross-context

**Given** the live picture is showing and no take is running
**When** the link is lost
**Then** the app shows the amber warning, marks the picture as not live, says the recording state is unknown, and tries to reconnect by itself, which can end a take that the filmmaker started on the camera during the drop

### AC-35 (US-02) — error

**Given** the cable is still plugged in
**When** no new picture has arrived for 2 seconds
**Then** the app treats the link as lost, so a frozen picture never looks live

### AC-06 (US-02) — cross-context

**Given** the amber warning is showing
**When** the live picture returns
**Then** the amber warning ends, and the app shows the recording state the camera reports, or the small unknown label if the camera has not reported one

### AC-36 (US-02) — cross-context

**Given** the app is reconnecting
**When** the phone asks for permission to use the camera again
**Then** the app explains why, and the amber warning is still showing after the request closes; if the filmmaker refuses, the app stops trying and offers a clear way to try again

### AC-07 (US-02) — error

**Given** no take was running when the link was lost, and the app has been trying to reconnect for 2 minutes
**When** the camera still cannot be reached
**Then** the app stops trying, keeps the amber warning, and offers a clear way to try again

### AC-08 (US-03) — happy path

**Given** the live picture is showing
**When** the camera confirms that a take has started
**Then** a thin red tally border appears around the screen and a timer in minutes, seconds and milliseconds runs at the top centre

### AC-09 (US-03) — domain invariant

**Given** the filmmaker has asked for a take to start
**When** the camera has not yet confirmed it
**Then** the app shows neither the tally border nor a running timer

### AC-10 (US-03) — cross-context

**Given** a take is running
**When** the camera ends it by itself, for example at its time limit or because its card is full
**Then** the tally border disappears without any action from the filmmaker, and the final time stays for 5 seconds before the timer disappears, as it does after every take

### AC-11 (US-03) — cross-context

**Given** the camera is already recording before the app connects, and the app did not see the take start
**When** the camera reports the take
**Then** the app shows the tally border, and the timer counts from that report and is labelled «since connected»; if the camera then reports that the take ended, the app says that connecting stopped the recording, that the camera is saving it, and that unplugging the cable and connecting again frees the camera's buttons if they stay locked

### AC-37 (US-03) — cross-context

**Given** the app saw a take start, the link was lost, and the filmmaker then chose to reconnect
**When** the camera reports that it is recording
**Then** the timer continues from the start the app saw, including the time away, with a «≈» mark because the camera may have started a new take meanwhile; if the camera reports that it is not recording, the old time is cleared and the next take starts at zero

### AC-12 (US-03) — domain invariant

**Given** the live picture is showing after connecting
**When** the camera has not reported its recording state within 1 second
**Then** a small «Recording state unknown» label appears at the top centre, with no border or timer, and disappears at the camera's first report

### AC-13 (US-04) — happy path

**Given** the phone record button is on and set to «tap to start, hold to stop», which is the starting choice
**When** the filmmaker taps it, and later holds it for half a second
**Then** the camera starts and then stops the take

### AC-14 (US-04) — error

**Given** a take is running and the button is set to «tap to start, hold to stop»
**When** the filmmaker only taps the button
**Then** the take continues and a short hint says to hold the button to stop

### AC-15 (US-04) — happy path

**Given** the filmmaker has set the button to «tap to start, tap to stop»
**When** the filmmaker taps it during a take
**Then** the camera stops the take

### AC-38 (US-04) — error

**Given** the filmmaker has pressed the phone record button and the camera has not answered yet
**When** the filmmaker presses it again
**Then** the extra press is ignored, and the button shows that it is waiting for the camera

### AC-39 (US-04) — cross-context

**Given** the link is lost
**When** the filmmaker presses the phone record button
**Then** nothing is sent, the button shows that it is unavailable, and the press is not carried out later

### AC-40 (US-04) — domain invariant

**Given** the link is working, the phone record button is on, and the recording state is unknown
**When** the main screen is showing
**Then** separate Start and Stop buttons replace the single button until the camera reports its state, and Stop follows the chosen tap or hold setting

### AC-16 (US-04) — error

**Given** the phone record button is on
**When** the camera refuses to start or stop, or does not confirm the change within 3 seconds
**Then** the app says the camera did not confirm it, keeps showing the last state the camera reported, and makes the button usable again

### AC-17 (US-04) — happy path

**Given** the filmmaker has not turned on the phone record button
**When** the main screen is showing
**Then** no record button is visible and touching the picture cannot start or stop a take

### AC-18 (US-04) — cross-context

**Given** a take is running
**When** the filmmaker leaves the app or a call interrupts it
**Then** the app sends no stop request, keeps the link in the background with a phone notification, and shows the tally border and the running timer when the filmmaker returns; when the take ends while the filmmaker is away, the app closes the link

### AC-19 (US-05) — happy path

**Given** the link is working
**When** the filmmaker starts or stops a take with the camera's own button
**Then** the tally border and timer follow, just as they do for the phone record button

### AC-20 (US-06) — happy path

**Given** the main screen is showing
**When** the filmmaker swipes up on the picture, starting above the phone's own bottom gesture area
**Then** the settings panel opens over no more than the lower 60% of the screen, and the upper part of the picture, the timer and any warning stay visible above it

### AC-41 (US-06) — happy path

**Given** the settings panel is open and the phone record button is on
**When** the filmmaker needs to start or stop a take
**Then** the button is still visible and usable, and so is the tally border or amber warning around the visible part of the screen

### AC-21 (US-06) — happy path

**Given** the settings panel is open, with or without a take running
**When** the filmmaker changes a tool and then swipes the panel down
**Then** the change shows in the picture at once, and the main screen returns with only the chosen tools

### AC-44 (US-06) — happy path

**Given** the app has just been installed
**When** the filmmaker looks at the main screen
**Then** no debug text is visible; it can be turned on, and a connection report copied, only in a «Developer settings» section inside settings, and the choice is remembered

### AC-22 (US-07) — happy path

**Given** focus peaking is on
**When** the reference focus image is shown, which has one sharp half and one blurred half
**Then** edges in the sharp half are marked in the chosen colour (red, green, blue or white), the blurred half is not, and a higher choice of low, medium or high sensitivity marks at least as many edges

### AC-23 (US-08) — happy path

**Given** zebras are on with a level from 50% to 100% brightness, starting at 95%
**When** the reference brightness image is shown
**Then** stripes cover every part at or above that level and no other

### AC-24 (US-08) — happy path

**Given** false colour is on
**When** the reference brightness image is shown
**Then** the picture uses the seven colours in the false colour table below, and a key explains them

### AC-25 (US-08) — domain invariant

**Given** a LUT, zebras or focus peaking is on
**When** the filmmaker turns on false colour
**Then** those tools pause, the settings panel explains why, and they return when false colour is turned off

### AC-26 (US-08) — happy path

**Given** the histogram is on
**When** the brightness of the scene changes
**Then** the histogram follows, and settings states that it measures the live picture and not the footage

### AC-27 (US-08) — domain invariant

**Given** a LUT is on together with zebras, focus peaking or the histogram
**When** the filmmaker switches the LUT on or off
**Then** those tools give the same result, because they measure the picture before the LUT

### AC-28 (US-09) — happy path

**Given** the filmmaker has chosen a frame guide (2.39:1, 1.85:1, 4:3, 1:1, 4:5 or 9:16), a grid (thirds or centre cross), or both
**When** the live picture is showing
**Then** the lines match the picture's edges and not the phone screen's edges

### AC-29 (US-10) — happy path

**Given** the filmmaker has a valid 3D .cube file with 2 to 65 points per side
**When** the filmmaker imports and selects it
**Then** the live picture shows that look, and the look stays in the list next to the three built-in looks

### AC-30 (US-10) — error

**Given** the filmmaker picks a file that is damaged, larger than 20 MB, a 1D LUT or not a LUT
**When** the app tries to import it
**Then** the app rejects it, explains why, and keeps the current look

### AC-31 (US-10) — domain invariant

**Given** any LUT or tool is on
**When** the filmmaker records a take
**Then** the footage on the camera's card has no LUT or tool drawn into it

### AC-32 (US-11) — happy path

**Given** the filmmaker has set up tools, a LUT and the phone record button
**When** the app is closed and opened again
**Then** the same setup is active

### AC-33 (US-12) — happy path

**Given** a contributor follows the project's guide
**When** the contributor adds a simple new tool
**Then** it appears in settings and on the picture without changes to any existing tool

### Tool details

Brightness is measured on the live picture, from 0% (black) to 100% (white).

| False colour | Brightness | Meaning |
|---|---|---|
| Purple | below 3% | Black, detail lost |
| Blue | 3% to below 15% | Very dark |
| Dark grey | 15% to below 40% | Shadows |
| Green | 40% to below 50% | Middle |
| Light grey | 50% to below 80% | Bright areas |
| Yellow | 80% to below 95% | Very bright |
| Red | 95% and above | Close to white, or detail lost |

The reference brightness image has one flat area for each row, plus steps on both sides of each limit.

## 6. Non-functional requirements

Two tool mixes are used below. **Full mix** is LUT, zebras, focus peaking, histogram, frame guide and grid. **False colour mix** is false colour, histogram, frame guide and grid.

| Aspect | Target | Measurement |
|---|---|---|
| Live picture rate, each tool mix | ≥ 29 frames per second on average, no gap over 200 ms | Built-in statistics over one continuous 10-minute take per mix |
| Phone's share of the delay, tools off | ≤ 20 ms on average, provisional; the latest test measured 23.4 ms | Built-in timing, from asking for a picture to drawing it, over a 10-minute take |
| Phone's share of the delay, each tool mix | ≤ 30 ms on average, provisional | Same timing. No tool has been built or measured yet |
| Tally border after the camera's confirmation | ≤ 100 ms | Built-in timing |
| Camera's confirmation after pressing the phone record button | ≤ 1 s in at least 18 of 20 presses; 3 s is the failure limit in AC-16 | Built-in timing |
| Amber warning after the cable is pulled | ≤ 1 s | 10 cable pulls during a take and 10 without one |
| Amber warning after the last picture, cable still in | ≤ 2.5 s | 10 tests with a simulated camera that stops answering |
| Picture back after the cable is reconnected | ≤ 5 s, not counting the phone's permission request, and counted from the tap when a take was running | Same cable pulls |
| Timer compared with the clip's real length, start seen and link kept | within 1 s | 10 takes compared with the camera's playback |
| Long use | 30 minutes connected without a crash or lost link, including one continuous take of at least 10 minutes | One run on the owner's phone, noting battery and temperature |

## 6.1 Security / privacy

- **Data classification:** confidential. The live picture can show private or unreleased scenes.
- **Personal data touched:** none stored. The live picture is shown and never saved. The app keeps only settings and imported LUTs.
- **AuthZ/AuthN impact:** no accounts. The app needs the phone's permission to use the connected camera, and reads only the files the filmmaker picks.
- **Abuse cases:**
  - Picture leak: the app has no internet access, so it cannot send the picture anywhere.
  - Harmful LUT file: files that are damaged, too large or unsupported are rejected without a crash.
  - Identifying the camera: reports the filmmaker copies leave out the camera's serial number.
  - Another USB device: the app ignores devices that are not supported cameras.
- **Security review:** N/A. There are no accounts, no internet access and no stored personal data. Review again if any of these change.

## 7. Metrics / KPIs

- **Longest take with a smooth live picture**, meaning at least 29 frames per second and no gap over 200 ms — baseline: about 36 seconds, target: 10 minutes. This is a condition for releasing version 1.
- **Wrong recording status in the link-loss and record-button tests** — baseline: not measured, target: 0 in 40 tries (20 cable pulls and 20 button presses) before release.
- **Time from tapping Connect to seeing the picture, permission already given** — baseline: about 1 second or less in the test app, target: ≤ 3 seconds, before release.
- **Takes ended by the app connecting without a tap, when the link was lost during the take** — baseline: not measured, target: 0 in 10 cable pulls during a take, before release.
- **Existing tools changed when adding a new one** — baseline: not applicable, target: 0 for the first tool added after version 1.

## 8. Open questions

- [ ] Does the picture stay usable through a long take, and does the clip play back properly? The earlier smooth takes used a different connection method, so this must be repeated with the chosen one. Default now: assume yes and carry the risk. If it fails, reconsider HDMI. — owner: Project owner, due: before version 1 is released
- [x] When the app connects, does the R6 report that it is recording, and does it report that it is not? **Answered 2026-12-25:** yes to both, within about 50 ms of connecting. The unknown label stays for a camera that sends no report. — owner: Project owner, due: done
- [x] Does the R6 keep recording when the cable is pulled, and when the filmmaker leaves the app? **Answered 2026-12-25:** yes when the cable is pulled, but only without the remote control command, which is now a setting that starts off. Yes when leaving the app, because the link stays open. — owner: Project owner, due: done
- [x] With the chosen connection method, does a take continue when the filmmaker leaves the app, and when the app is closed from the recent apps list? **Answered 2026-12-25 with test app 0.7:** yes when leaving. Closing the app behaves like pulling the cable, so the take continues without the app. — owner: Project owner, due: done
- [x] Does reconnecting after a cable pull end the take, as connecting during a take does? **Answered 2026-12-25 with test app 0.7:** yes. The camera stops and saves the clip to the card, and does not respond to its buttons for a while. — owner: Project owner, due: done
- [x] Does the camera stay responsive if the app waits for it to finish saving before asking for the picture? **Answered 2026-12-25 with test app 0.8:** no. Its own buttons still answer "busy", but the phone can start and stop takes. — owner: Project owner, due: done
- [ ] Do the camera's buttons stay usable if the take is stopped on the camera before reconnecting, and does Canon's unlock command free them otherwise? Default now: advise stopping on the camera first, and unplugging the cable if the buttons lock. — owner: Project owner, with test app 0.9 or later, due: before `sdd:design`
- [ ] With remote control back in test app 0.11, do the camera's own buttons work on every connection, and does the setting «Keep recording if the cable is pulled out» still keep a take running? Default now: yes to both, because test apps 0.2, 0.3 and 0.7 showed it. — owner: Project owner, due: before `sdd:design`
- [ ] How will the phone be powered on long shoots, when the cable uses its USB-C port? Default now: battery only. — owner: Project owner, due: before version 1 is released
- [ ] What is the total delay from lens to screen? Default now: only the phone's share has a target. — owner: Project owner, by photographing a stopwatch next to the phone, due: before version 1 is released
- [ ] Does the live picture look flat when the camera records in Canon Log? This decides which built-in looks are useful. Default now: offer three simple looks that suit a normal picture. — owner: Project owner, due: before `sdd:tasks`
- [x] Does the camera's own screen go dark while the phone shows the picture? **Answered 2026-12-25:** no, the picture showed on both in one test with the chosen connection method. — owner: Project owner, due: done
- [x] Which open-source license? **Answered 2026-12-31:** MIT. — owner: Project owner, due: done
