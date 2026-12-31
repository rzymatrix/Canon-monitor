# Canon Monitor

Turns an Android phone into a filming monitor for the Canon EOS R6, over a USB-C cable.

This is an early version, made to learn and to share. It has only been tried with the original EOS R6.

## What it does now

- Shows the camera's live picture on the phone.
- Starts and stops recording from the phone.
- Shows a thin red border and a timer with milliseconds while the camera records.
- Stays connected if you leave the app during a recording.

Focus peaking, false colour, LUTs and other tools are planned but not built yet. The plan is in the [specification](docs/features/canon-monitor/spec.md).

## How to use it

You need Android 8 or newer, a phone that supports USB host mode, and a USB-C cable that carries data.

1. Plug in the camera and switch it on in movie mode.
2. Open the app, tap **Connect** and allow access to the camera.
3. Swipe up for settings.

**Developer settings**, inside settings, can show the debug text and copy a connection report.

## Known problem

Connecting while the camera is recording ends the recording, and can leave the camera's own buttons answering "busy". Stop the recording on the camera before you connect. If the buttons are locked, unplug the cable and connect again.

## Privacy

The app has no internet permission. It shows the picture and does not save it.

## Building it

The build uses plain Java and the Android command line tools, without Gradle. It runs on Windows. Unpack these into a `.toolchain` folder in the project:

| Folder | Contents |
|---|---|
| `.toolchain/jdk/` | JDK 17 |
| `.toolchain/build-tools/` | Android SDK build tools 34 |
| `.toolchain/platform/` | Android SDK platform 34 |

Then run:

```powershell
powershell -ExecutionPolicy Bypass -File tools/live-view-test/build.ps1
```

This runs the tests against a simulated camera and writes `tools/live-view-test/r6-live-view-test.apk`. The app is signed with a test key that is created on your computer.

## License

[MIT](LICENSE). This project is not made or endorsed by Canon. Canon and EOS are trademarks of Canon Inc.
