---
status: Living
updated_at: "2026-12-25"
---

# Domain Context — canon-monitor

## Glossary

- Amber warning — an amber border and message shown while the link is lost. NOT the unknown label, which appears while the link works.
- Built-in look — a simple LUT made by this project and shipped with the app. NOT an official Canon LUT.
- Contributor — a person who changes or extends the app's open-source code. NOT a filmmaker, who only uses the app.
- False colour — a view that replaces the picture's colours with colours that stand for brightness levels. NOT a LUT, which changes the look but not the meaning of colours.
- Filmmaker — the person who uses the phone as a monitor while filming. NOT a contributor.
- Focus peaking — coloured edges drawn on the parts of the live picture that look sharp. NOT autofocus; it never moves the lens.
- Frame guides — lines showing how the picture would be cropped to another shape. NOT a real crop; the footage is unchanged.
- Grid — evenly spaced lines that help with composition. NOT frame guides, which mark a crop.
- Histogram — a graph of how much of the live picture falls at each brightness level. NOT a measurement of the recorded file.
- Link — the working USB connection between phone and camera; it is lost when the cable is out or no new picture arrives for 2 seconds. NOT the cable itself, which can be plugged in without a working link.
- Live picture — the preview the camera sends to the phone. NOT the footage, which has much higher quality.
- LUT — a colour recipe applied to the live picture on the phone. NOT applied to the footage.
- Main screen — the live picture plus only the tools the filmmaker turned on. NOT the settings panel.
- Phone record button — the optional on-screen control that starts and stops recording. NOT the camera's own button, which always works.
- Settings panel — the panel opened by swiping up, covering the lower part of the picture. NOT a separate full-screen page.
- Take — one continuous recording on the camera's card. NOT a link session; a take can outlive the link, but on the R6 it does not survive a new connection.
- Tally border — the thin red border showing that the camera has confirmed it is recording. NOT shown just because the phone asked it to record.
- Tool — one optional monitoring aid, such as zebras or the grid. NOT the tally border or timer, which are always active during a take.
- Unknown label — a small text shown while the link works but the camera has not reported whether it is recording. NOT the amber warning, which means the link is lost.
- Zebras — moving stripes over areas brighter than a chosen level. NOT false colour, which recolours the whole picture.

## Invariants

- The tally border must never be shown unless the camera has confirmed that it is recording.
- The app must never ask the camera to stop because the link was lost or the filmmaker left the app.
- After losing the link during a take, the app must never reconnect until the filmmaker chooses to, because connecting ends a running take on the R6.
- Tools and LUTs can never change the footage on the camera's card.
- While false colour is on, the LUT, zebras and focus peaking must always be paused.
- Zebras, focus peaking, false colour and the histogram must always measure the live picture before the LUT.

## Out of scope

- HDMI input, iPhone and the remaining professional tools · planned for later versions.
