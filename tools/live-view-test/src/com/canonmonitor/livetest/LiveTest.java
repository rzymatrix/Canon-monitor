package com.canonmonitor.livetest;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

/** Runs the whole camera test on one thread. No Android classes, so it can be tested on a PC. */
final class LiveTest {
    interface Listener {
        void onLog(String line);
        void onFrame(byte[] jpeg, long receivedNanos);
        void onRecording(boolean recording);
        /** The camera answered a start or stop from the phone with an error. */
        void onRecordingRefused(boolean start);
    }

    // Standard PTP operations
    private static final int GET_DEVICE_INFO = 0x1001, OPEN_SESSION = 0x1002, CLOSE_SESSION = 0x1003;
    // Canon EOS operations
    private static final int SET_PROPERTY = 0x9110, SET_REMOTE_MODE = 0x9114, SET_EVENT_MODE = 0x9115,
            GET_EVENT = 0x9116, UNLOCK_BUTTONS = 0x911C, KEEP_DEVICE_ON = 0x911D, GET_VIEWFINDER = 0x9153;
    private static final int[] NEEDED = {SET_PROPERTY, SET_REMOTE_MODE, SET_EVENT_MODE, GET_EVENT, GET_VIEWFINDER};
    // Canon EOS properties
    private static final int EVF_OUTPUT = 0xD1B0, EVF_MODE = 0xD1B1, RECORD = 0xD1B8, AUTO_POWER_OFF = 0xD114;
    private static final int RECORD_TO_CARD = 4, TO_COMPUTER = 2;
    private static final int PROPERTY_CHANGED = 0xC189, ALLOWED_VALUES = 0xC18A, SHUTTING_DOWN_SOON = 0xC18D;
    private static final int VIEWFINDER_NOT_READY = 0xA102, OPERATION_NOT_SUPPORTED = 0x2005;
    private static final long MS = 1_000_000L;
    private static final long KEEP_ON_EVERY = 10_000 * MS, EVENTS_EVERY = 200 * MS;
    private static final long PICTURE_PAUSED = 700 * MS, WAKE_EVERY = 2_000 * MS, SLOW_REPLY = 300 * MS,
            NO_REPORT_AFTER = 3_000 * MS;

    private static final int NONE = 0, START = 1, STOP = 2;

    /** Frame timing for one phase, either standby or recording. Read by the UI thread. */
    static final class Stats {
        private long frames, elapsedNanos, longestGapNanos, lastFrame;

        synchronized void frame(long now) {
            if (lastFrame != 0) {
                long gap = now - lastFrame;
                elapsedNanos += gap;
                longestGapNanos = Math.max(longestGapNanos, gap);
                frames++;
            }
            lastFrame = now;
        }

        synchronized boolean any() { return frames > 0; }

        synchronized void pause() { lastFrame = 0; }

        /** Counts a freeze that is still going on, so a dead picture cannot look healthy. */
        synchronized void interrupted(long now) {
            if (lastFrame != 0) {
                elapsedNanos += now - lastFrame;
                longestGapNanos = Math.max(longestGapNanos, now - lastFrame);
                lastFrame = 0;
            }
        }

        synchronized String summary() {
            if (frames == 0 || elapsedNanos == 0) return "no frames measured";
            return String.format(Locale.US, "%.1f fps over %.0f s, longest gap %.0f ms",
                    frames * 1e9 / elapsedNanos, elapsedNanos / 1e9, longestGapNanos / 1e6);
        }
    }

    /** Average time in milliseconds, read by the UI thread. */
    static final class Average {
        private long totalNanos, count;

        synchronized void add(long nanos) { totalNanos += nanos; count++; }

        synchronized double ms() { return count == 0 ? 0 : totalNanos / 1e6 / count; }
    }

    /** After this long without a picture the run ends, so the app can reconnect from scratch. */
    long giveUpAfterMs = 30_000;

    /**
     * On, the camera's own buttons work while connected, but the R6 ends a recording when the cable is pulled.
     * Off, the recording survives that, but the buttons answer "busy".
     */
    boolean remoteControl = true;

    long endWaitMs = 10_000, saveWaitMs = 2_000;

    final Average usbTime = new Average();
    final Stats standby = new Stats(), recordingStats = new Stats();
    volatile String camera = "not read";

    private final Ptp ptp;
    private final Listener listener;
    private final AtomicInteger recordRequest = new AtomicInteger(NONE);
    private volatile boolean stopping;
    private boolean recording, phoneAsked;
    private int recordReports;
    private boolean joinedRecording;
    private boolean noReportLogged, stateKnown;
    private long listeningSince;
    private boolean keepOnRefused, keepOnNow, keepOnLogged;

    LiveTest(Ptp.Pipe pipe, Listener listener) {
        this.ptp = new Ptp(pipe);
        this.listener = listener;
    }

    void stop() { stopping = true; }

    void requestRecording(boolean start) { recordRequest.set(start ? START : STOP); }

    void run() throws IOException {
        listener.onLog("Step 1: asking the camera who it is");
        Ptp.Reply reply = ptp.callWithIdZero(GET_DEVICE_INFO);
        if (!reply.ok() || reply.data == null) throw new IOException("GetDeviceInfo answered " + Ptp.hex(reply.code));
        Ptp.DeviceInfo info = Ptp.DeviceInfo.parse(reply.data);
        describe(info);

        listener.onLog("Step 2: opening a session");
        reply = ptp.callWithIdZero(OPEN_SESSION, 1);
        if (!reply.ok() && reply.code != Ptp.SESSION_ALREADY_OPEN) {
            throw new IOException("OpenSession answered " + Ptp.hex(reply.code));
        }

        try {
            // Tried even if the camera did not list the commands: the point is to see its real answer.
            listener.onLog("Step 3: remote control " + (remoteControl ? "on, the camera's buttons should work"
                    : "skipped, a recording should survive a pulled cable"));
            if (remoteControl) require("SetRemoteMode", ptp.call(SET_REMOTE_MODE, 1));
            listeningSince = System.nanoTime();
            require("SetEventMode", ptp.call(SET_EVENT_MODE, 1));
            readEvents();

            listener.onLog("Step 4: asking for live view");
            joinedRecording = recording;
            if (recording) waitForRecordingToEnd();
            if (stopping) return;
            int mode = setProperty(EVF_MODE, 1, 2);
            if (mode != Ptp.OK) listener.onLog("Live view mode answered " + Ptp.hex(mode) + ", carrying on");
            sendPictureToComputer();

            stream();
        } finally {
            shutDown();
        }
    }

    /**
     * Connecting makes the R6 end a running recording and save it. Asking for the picture meanwhile may be what leaves
     * it answering "busy", so nothing but reports is requested until it is done.
     */
    private void waitForRecordingToEnd() throws IOException {
        listener.onLog("CHECK 4: already recording. Not asking for the picture until the camera has stopped");
        long began = System.nanoTime();
        while (recording && !stopping && System.nanoTime() - began < endWaitMs * MS) {
            sleep(100);
            readEvents();
        }
        long waited = (System.nanoTime() - began) / MS;
        if (recording) {
            listener.onLog("CHECK 4 RESULT: STILL RECORDING after " + waited + " ms without asking for the picture");
            return;
        }
        listener.onLog("CHECK 4 RESULT: recording ended after " + waited + " ms, giving the camera time to save");
        long ended = System.nanoTime();
        while (!stopping && System.nanoTime() - ended < saveWaitMs * MS) {
            sleep(100);
            readEvents();
        }
    }

    private void sendPictureToComputer() throws IOException {
        int code = setProperty(EVF_OUTPUT, TO_COMPUTER);
        if (code != Ptp.OK) throw new IOException("Live view output answered " + Ptp.hex(code));
    }

    private void describe(Ptp.DeviceInfo info) {
        StringBuilder missing = new StringBuilder();
        for (int operation : NEEDED) {
            if (!info.supports(operation)) missing.append(' ').append(Ptp.hex(operation));
        }
        camera = info.manufacturer + " " + info.model + ", firmware " + info.version
                + "\nvendorExtensionId: " + String.format("0x%08X", info.vendorExtensionId)
                + (info.vendorExtensionId == 0xB ? " (Canon)" : " (not Canon's own ID)")
                + "\nLive view commands: " + (missing.length() == 0 ? "all listed" : "missing" + missing)
                + "\nStay-awake command: " + (info.supports(KEEP_DEVICE_ON) ? "listed" : "not listed");
        for (String line : camera.split("\n")) listener.onLog(line);
    }

    private void stream() throws IOException {
        long lastPicture = System.nanoTime(), lastEvents = 0, lastKeepOn = 0, lastWake = lastPicture;
        int lastCode = Ptp.OK;
        boolean first = true, paused = false;
        while (!stopping) {
            int request = recordRequest.getAndSet(NONE);
            if (request != NONE) changeRecording(request == START);

            long asked = System.nanoTime();
            Ptp.Reply reply = call(GET_VIEWFINDER, 0x00200000, 0, 0);
            long now = System.nanoTime();
            byte[] jpeg = reply.ok() && reply.data != null ? Ptp.findJpeg(reply.data) : null;
            if (jpeg != null) {
                listener.onFrame(jpeg, now);
                usbTime.add(now - asked);
                if (first) listener.onLog("LIVE VIEW WORKS: first picture received");
                if (first && joinedRecording) {
                    // Ending a recording by connecting leaves the camera's own buttons answering "busy".
                    listener.onLog("CHECK 5: unlocking the camera's buttons answered " + Ptp.hex(call(UNLOCK_BUTTONS).code));
                }
                if (paused) listener.onLog("Picture is back after " + (now - lastPicture) / MS + " ms");
                first = false;
                paused = false;
                lastPicture = now;
                lastCode = Ptp.OK;
                (recording ? recordingStats : standby).frame(now);
            } else {
                if (reply.code != lastCode) {
                    lastCode = reply.code;
                    boolean waiting = reply.code == VIEWFINDER_NOT_READY || reply.code == Ptp.DEVICE_BUSY;
                    // "Not ready" just means no new frame yet, so only worth logging before the first one.
                    if (!waiting || first) {
                        listener.onLog("Picture request answered " + Ptp.hex(reply.code)
                                + (waiting ? " (not ready yet)" : ""));
                    }
                }
                long without = now - lastPicture;
                if (without > giveUpAfterMs * MS) {
                    throw new IOException("No picture for " + giveUpAfterMs / 1000 + " seconds, last answer "
                            + Ptp.hex(reply.code));
                }
                if (without > PICTURE_PAUSED) {
                    if (!paused) listener.onLog("Picture paused (" + Ptp.hex(reply.code) + "), waking live view");
                    if (!paused || now - lastWake > WAKE_EVERY) {
                        keepOnNow = true;
                        setProperty(EVF_OUTPUT, TO_COMPUTER, 1);
                        lastWake = System.nanoTime();
                    }
                    paused = true;
                }
                sleep(paused ? 20 : 1);
            }

            // Side jobs go right after a picture, while the camera is busy making the next one,
            // so they don't hold one up. If no pictures come, they run anyway.
            now = System.nanoTime();
            if (jpeg == null && now - lastPicture < PICTURE_PAUSED) continue;
            if (now - lastEvents > EVENTS_EVERY) {
                readEvents();
                lastEvents = now;
            }
            if (recordReports == 0 && !noReportLogged && now - listeningSince > NO_REPORT_AFTER) {
                listener.onLog("CHECK 1: no recording report " + NO_REPORT_AFTER / MS / 1000 + " s after connecting");
                noReportLogged = true;
                listener.onRecording(false);     // nothing shows that an earlier recording is still running
            }
            if (keepOnNow || now - lastKeepOn > KEEP_ON_EVERY) {
                keepOn();
                lastKeepOn = now;
            }
        }
    }

    /** Sent even if the camera did not list the command; only a clear "not supported" stops it. */
    private void keepOn() throws IOException {
        keepOnNow = false;
        if (keepOnRefused) return;
        int code = call(KEEP_DEVICE_ON).code;
        keepOnRefused = code == OPERATION_NOT_SUPPORTED;
        if (!keepOnLogged) listener.onLog("Stay-awake message answered " + Ptp.hex(code));
        keepOnLogged = true;
    }

    private void changeRecording(boolean start) throws IOException {
        int code = setProperty(RECORD, start ? RECORD_TO_CARD : 0);
        listener.onLog((start ? "Start" : "Stop") + " recording answered " + Ptp.hex(code)
                + (code == Ptp.OK ? " (OK)" : " (refused)"));
        if (code != Ptp.OK) listener.onRecordingRefused(start);
        // The red border waits for the camera's own report, so it never shows a recording that isn't running.
        if (code == Ptp.OK) phoneAsked = true;
    }

    private void readEvents() throws IOException {
        Ptp.Reply reply = call(GET_EVENT);
        byte[] b = reply.data;
        if (b == null) return;
        int at = 0, lastRecordValue = -1;
        while (at + 8 <= b.length) {
            int length = Ptp.u32(b, at), type = Ptp.u32(b, at + 4);
            if (length < 8 || length > b.length - at || type == 0) break;
            if (type == SHUTTING_DOWN_SOON) {
                listener.onLog("Camera warned it is about to switch off, asking it to stay on");
                keepOnNow = true;
            }
            if (length >= 16 && type == PROPERTY_CHANGED && Ptp.u32(b, at + 8) == AUTO_POWER_OFF) {
                listener.onLog("Camera's Auto Power Off value: " + Ptp.u32(b, at + 12));
            }
            if (length >= 16 && type == PROPERTY_CHANGED && Ptp.u32(b, at + 8) == EVF_OUTPUT) {
                listener.onLog("Camera's live view output: " + Ptp.u32(b, at + 12));
            }
            if (length >= 16 && Ptp.u32(b, at + 8) == RECORD) {
                if (type == PROPERTY_CHANGED) {
                    lastRecordValue = Ptp.u32(b, at + 12);
                    logRecordReport(lastRecordValue);
                }
                else if (type == ALLOWED_VALUES && length >= 20) logAllowedRecordValues(b, at, length);
            }
            at += length;
        }
        // The R6 can send several values at once, for example 4 and then 3. Only the last one is the present state.
        if (lastRecordValue != -1) recordingReported(lastRecordValue == RECORD_TO_CARD);
    }

    private void logAllowedRecordValues(byte[] b, int at, int length) {
        int count = Math.min(Ptp.u32(b, at + 16), (length - 20) / 4);
        List<Integer> values = new ArrayList<>();
        for (int i = 0; i < count; i++) values.add(Ptp.u32(b, at + 20 + i * 4));
        listener.onLog("Recording values the camera allows: " + values);
    }

    private void logRecordReport(int value) {
        boolean now = value == RECORD_TO_CARD;
        // Every report is logged, even one that changes nothing: whether the R6 sends one on connecting is the question.
        long after = (System.nanoTime() - listeningSince) / MS;
        if (recordReports++ == 0) {
            listener.onLog("CHECK 1: first recording report says " + (now ? "RECORDING" : "NOT RECORDING")
                    + " (value " + value + "), " + after + " ms after connecting");
        } else {
            listener.onLog("Recording report: value " + value);
        }
    }

    private void recordingReported(boolean now) {
        boolean first = !stateKnown;
        stateKnown = true;
        if (now == recording) {
            if (first) listener.onRecording(now);
            return;
        }
        (recording ? recordingStats : standby).pause();
        recording = now;
        listener.onLog("Camera reports recording " + (now ? "STARTED" : "STOPPED")
                + (phoneAsked ? " (from the phone)" : " (from the camera)"));
        phoneAsked = false;
        listener.onRecording(now);
    }

    private int setProperty(int property, int value) throws IOException {
        return setProperty(property, value, 20);
    }

    private int setProperty(int property, int value, int attempts) throws IOException {
        byte[] payload = new byte[12];
        Ptp.putU32(payload, 0, payload.length);
        Ptp.putU32(payload, 4, property);
        Ptp.putU32(payload, 8, value);
        int code = Ptp.DEVICE_BUSY;
        for (int attempt = 0; attempt < attempts && code == Ptp.DEVICE_BUSY; attempt++) {
            if (attempt > 0) sleep(50);
            long asked = System.nanoTime();
            code = ptp.send(SET_PROPERTY, payload).code;
            logIfSlow("setting " + Ptp.hex(property), asked);
        }
        return code;
    }

    /** Leaves the camera usable. Each step is best effort because the cable may already be out. */
    private void shutDown() {
        (recording ? recordingStats : standby).interrupted(System.nanoTime());
        // Never stops the recording. Whether the camera carries on by itself is what check 2 is for.
        listener.onLog("CHECK 2: connection ending, last recording report: "
                + (recordReports == 0 ? "none" : recording ? "RECORDING" : "NOT RECORDING")
                + (recording ? ". Look at the camera: is it still recording?" : ""));
        boolean leaveAlone = recording && !remoteControl;
        if (leaveAlone) listener.onLog("Leaving the camera's settings alone because it is recording");
        try {
            if (!leaveAlone) {
                setProperty(EVF_OUTPUT, 0);
                if (remoteControl) {
                    // Off alone leaves the R6 on its computer screen with its controls locked while the cable is in.
                    int off = ptp.call(SET_REMOTE_MODE, 0).code, on = ptp.call(SET_REMOTE_MODE, 1).code;
                    listener.onLog("Giving the camera's screen back: off " + Ptp.hex(off) + ", on " + Ptp.hex(on));
                }
                ptp.call(SET_EVENT_MODE, 0);
            }
            ptp.call(CLOSE_SESSION);
            listener.onLog("Disconnected cleanly");
        } catch (IOException e) {
            listener.onLog("Could not close the connection cleanly: " + e.getMessage());
        }
    }

    private Ptp.Reply call(int operation, int... params) throws IOException {
        long asked = System.nanoTime();
        Ptp.Reply reply = ptp.call(operation, params);
        logIfSlow(Ptp.hex(operation), asked);
        return reply;
    }

    /** Names whatever holds up the picture, so a freeze can be explained from the report. */
    private void logIfSlow(String what, long asked) {
        long took = System.nanoTime() - asked;
        if (took > SLOW_REPLY) listener.onLog("Slow answer: " + what + " took " + took / MS + " ms");
    }

    private static void require(String step, Ptp.Reply reply) throws IOException {
        if (!reply.ok()) throw new IOException(step + " answered " + Ptp.hex(reply.code));
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
