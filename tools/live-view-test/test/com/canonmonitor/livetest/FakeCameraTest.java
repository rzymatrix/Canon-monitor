package com.canonmonitor.livetest;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Runs the real test logic against a pretend camera. Plain main method, so no test library is needed. */
public final class FakeCameraTest {
    static final class FakeCamera implements Ptp.Pipe {
        final List<Integer> calls = new ArrayList<>();
        final List<Integer> ids = new ArrayList<>();
        final ArrayDeque<byte[]> replies = new ArrayDeque<>();
        final ArrayDeque<Integer> recordEvents = new ArrayDeque<>();
        int vendorId = 6, liveViewCode = Ptp.OK, notReady = 3, frames, propertyInFlight;
        boolean silent, asleep, warn, reportAtOnce;
        int recordCode = Ptp.OK, keepOnCode = Ptp.OK, dieAfter = Integer.MAX_VALUE;
        int recordValue;
        final List<Integer> outputs = new ArrayList<>();

        @Override public void write(byte[] b) {
            int type = Ptp.u16(b, 4), code = Ptp.u16(b, 6), id = Ptp.u32(b, 8);
            if (silent) return;
            if (type == 2) {
                int property = Ptp.u32(b, 16), value = Ptp.u32(b, 20);
                if (property == 0xD1B0 && value == 2) asleep = false;
                if (property == 0xD1B0) outputs.add(value);
                if (property == 0xD1B8 && recordCode != Ptp.OK) { respond(recordCode, id); return; }
                if (property == 0xD1B8) { recordValue = value; recordEvents.add(value); }
                respond(property == 0xD1B0 && value == 2 ? liveViewCode : Ptp.OK, id);
                return;
            }
            calls.add(code);
            ids.add(id);
            if (code == 0x9110) return;     // the data packet follows
            if (code == 0x1001) data(code, id, deviceInfo());
            if (code == 0x9116) data(code, id, events());
            if (code == 0x9153) {
                if (frames >= dieAfter || asleep || notReady-- > 0) { respond(0xA102, id); return; }
                data(code, id, viewfinder());
                frames++;
            }
            respond(code == 0x911D ? keepOnCode : Ptp.OK, id);
        }

        @Override public int read(byte[] buffer) throws IOException {
            byte[] next = replies.poll();
            if (next == null) throw new IOException("USB read failed (-1)");
            int n = Math.min(Math.min(buffer.length, 16384), next.length);     // small pieces, the harder case
            System.arraycopy(next, 0, buffer, 0, n);
            if (n < next.length) replies.addFirst(Arrays.copyOfRange(next, n, next.length));
            return n;
        }

        void data(int code, int id, byte[] payload) {
            byte[] packet = packet(2, code, id, payload);
            replies.add(packet);
            if (packet.length % 512 == 0) replies.add(new byte[0]);
        }

        void respond(int code, int id) { replies.add(packet(3, code, id, new byte[0])); }

        byte[] events() {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (warn) { ints(out, 8, 0xC18D); warn = false; }
            Integer value;
            do {
                value = recordEvents.poll();
                if (value != null) ints(out, 16, 0xC189, 0xD1B8, value);
            } while (reportAtOnce && value != null);
            ints(out, 8, 0);
            return out.toByteArray();
        }

        byte[] viewfinder() {
            byte[] jpeg = new byte[40000 - 20];     // spans several 16 KB reads
            jpeg[0] = (byte) 0xFF;
            jpeg[1] = (byte) 0xD8;
            jpeg[jpeg.length - 1] = 7;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ints(out, 12, 14, 0);
            ints(out, jpeg.length + 8, 1);
            out.write(jpeg, 0, jpeg.length);
            return out.toByteArray();
        }

        byte[] deviceInfo() {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            shorts(out, 100);
            ints(out, vendorId);
            shorts(out, 100);
            out.write(0);
            shorts(out, 0);
            ints(out, 6);
            shorts(out, 0x1001, 0x9110, 0x9114, 0x9115, 0x9116, 0x9153);
            for (int i = 0; i < 4; i++) ints(out, 0);
            for (String s : new String[] {"Canon.Inc", "Canon EOS R6", "3-1.0", "SECRET-SERIAL"}) {
                out.write(s.length() + 1);
                for (char c : s.toCharArray()) shorts(out, c);
                shorts(out, 0);
            }
            return out.toByteArray();
        }

        static byte[] packet(int type, int code, int id, byte[] payload) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ints(out, 12 + payload.length);
            shorts(out, type, code);
            ints(out, id);
            out.write(payload, 0, payload.length);
            return out.toByteArray();
        }

        static void shorts(ByteArrayOutputStream out, int... values) {
            for (int v : values) { out.write(v); out.write(v >>> 8); }
        }

        static void ints(ByteArrayOutputStream out, int... values) {
            for (int v : values) shorts(out, v, v >>> 16);
        }
    }

    static class Run implements LiveTest.Listener {
        final FakeCamera camera;
        final LiveTest test;
        final List<String> log = new ArrayList<>();
        final List<Boolean> recording = new ArrayList<>();
        final List<Boolean> refused = new ArrayList<>();
        int frames, badFrames;
        String failure;

        Run(FakeCamera camera) {
            this.camera = camera;
            this.test = new LiveTest(camera, this);
        }

        Run go() {
            try { test.run(); } catch (IOException e) { failure = e.getMessage(); }
            return this;
        }

        @Override public void onLog(String line) { log.add(line); }
        @Override public void onRecording(boolean on) { recording.add(on); }
        @Override public void onRecordingRefused(boolean start) { refused.add(start); }
        @Override public void onFrame(byte[] jpeg, long received) {
            frames++;
            if (jpeg.length != 39980 || jpeg[jpeg.length - 1] != 7) badFrames++;
            try { Thread.sleep(10); } catch (InterruptedException ignored) { }
            if (frames == 30) test.requestRecording(true);
            if (frames == 80) test.requestRecording(false);
            if (frames == 120) camera.recordEvents.add(4);      // pressed on the camera
            if (frames == 160) camera.recordEvents.add(0);
            if (frames == 200) test.stop();
        }

        boolean logged(String part) { return log.toString().contains(part); }
    }

    static int checks;

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("FAILED: " + what);
        checks++;
        System.out.println("ok   " + what);
    }

    public static void main(String[] args) {
        Run good = new Run(new FakeCamera()).go();
        check(good.failure == null, "full run finishes without error");
        check(good.frames == 200 && good.badFrames == 0, "all pictures arrive intact");
        check(good.camera.ids.subList(0, 3).equals(Arrays.asList(0, 0, 1)), "first two requests use id 0, then 1");
        check(good.logged("not Canon's own ID"), "generic ID is reported but does not block live view");
        check(good.recording.equals(Arrays.asList(true, false, true, false)), "border follows phone and camera recording");
        check(good.logged("STARTED (from the phone)") && good.logged("STOPPED (from the phone)"), "phone start and stop labelled");
        check(good.logged("STARTED (from the camera)") && good.logged("STOPPED (from the camera)"), "camera start and stop labelled");
        check(good.test.recordingStats.summary().contains("fps"), "recording speed measured");
        check(good.camera.calls.get(good.camera.calls.size() - 1) == 0x1003, "session closed at the end");
        check(good.camera.outputs.equals(Arrays.asList(2, 0)), "the picture goes back to the camera before closing");
        check(good.camera.calls.indexOf(0x9114) < good.camera.calls.indexOf(0x9153)
                && Collections.frequency(good.camera.calls, 0x9114) == 3,
                "remote control is on before the picture, and switched off and on again when leaving");
        check(!good.log.toString().contains("SECRET") && !good.test.camera.contains("SECRET"), "serial number never appears");

        FakeCamera refusing = new FakeCamera();
        refusing.liveViewCode = 0x2005;
        check(new Run(refusing).go().failure.contains("0x2005"), "refused live view shows the camera's code");

        FakeCamera noRecording = new FakeCamera();
        noRecording.recordCode = 0x2019;
        Run turnedDown = new Run(noRecording) {
            @Override public void onFrame(byte[] jpeg, long received) {
                if (++frames == 1) test.requestRecording(true);
                if (frames == 10) test.stop();
            }
        }.go();
        check(turnedDown.refused.equals(Arrays.asList(true)) && !turnedDown.recording.contains(true),
                "a refused recording start is reported and never shown as recording");
        check(good.refused.isEmpty(), "accepted starts and stops are not reported as refused");

        FakeCamera silent = new FakeCamera();
        silent.silent = true;
        check("USB read failed (-1)".equals(new Run(silent).go().failure), "silent camera gives a clear error");

        FakeCamera early = new FakeCamera();
        Run left = new Run(early) {
            @Override public void onFrame(byte[] jpeg, long received) {
                frames++;
                if (frames == 1) test.requestRecording(true);
                if (frames == 60) test.stop();
                try { Thread.sleep(10); } catch (InterruptedException ignored) { }
            }
        };
        left.go();
        check(early.recordValue == 4, "disconnecting does not stop a recording started on the phone");
        check(left.logged("last recording report: RECORDING. Look at the camera"), "the report says the camera was recording at the end");

        for (int value : new int[] {4, 0}) {
            FakeCamera tells = new FakeCamera();
            tells.recordEvents.add(value);
            Run told = new Run(tells) {
                @Override public void onFrame(byte[] jpeg, long received) { if (++frames == 5) test.stop(); }
            };
            told.go();
            check(told.logged("first recording report says " + (value == 4 ? "RECORDING" : "NOT RECORDING")),
                    "a report on connecting is logged, value " + value);
            check(told.recording.equals(Arrays.asList(value == 4)),
                    "the border matches the first report, value " + value);
        }

        Run untold = new Run(new FakeCamera()) {
            @Override public void onFrame(byte[] jpeg, long received) {
                if (++frames == 330) test.stop();
                try { Thread.sleep(10); } catch (InterruptedException ignored) { }
            }
        };
        untold.go();
        check(untold.logged("no recording report 3 s after connecting"), "a camera that says nothing is noted");
        check(untold.recording.equals(Arrays.asList(false)), "silence clears an old recording time");

        for (boolean stillRecording : new boolean[] {false, true}) {
            FakeCamera plain = new FakeCamera();
            Run survives = new Run(plain) {
                @Override public void onFrame(byte[] jpeg, long received) {
                    if (++frames == 1 && stillRecording) test.requestRecording(true);
                    if (frames == 60) test.stop();
                    try { Thread.sleep(10); } catch (InterruptedException ignored) { }
                }
            };
            survives.test.remoteControl = false;
            survives.go();
            check(survives.failure == null && !plain.calls.contains(0x9114), "remote control is never used when switched off");
            check(plain.outputs.equals(stillRecording ? Arrays.asList(2) : Arrays.asList(2, 0)),
                    "without it, the camera's settings are left alone only during a recording: " + stillRecording);
        }

        FakeCamera both = new FakeCamera();
        both.reportAtOnce = true;
        both.recordEvents.addAll(Arrays.asList(4, 3, 3));
        Run latest = new Run(both) {
            @Override public void onFrame(byte[] jpeg, long received) { if (++frames == 5) test.stop(); }
        };
        latest.go();
        check(latest.recording.equals(Arrays.asList(false)), "several values at once: only the last one counts");

        FakeCamera busy = new FakeCamera();
        busy.recordEvents.add(4);
        Run joins = new Run(busy) {
            @Override public void onFrame(byte[] jpeg, long received) { if (++frames == 5) test.stop(); }
        };
        joins.test.endWaitMs = 300;
        joins.test.remoteControl = false;
        joins.go();
        check(joins.failure == null && joins.logged("STILL RECORDING") && busy.outputs.equals(Arrays.asList(2)),
                "a recording that runs on is noted, then the picture is asked for the normal way");

        FakeCamera saving = new FakeCamera();
        saving.recordEvents.addAll(Arrays.asList(4, 3));
        Run waits = new Run(saving) {
            @Override public void onFrame(byte[] jpeg, long received) { if (++frames == 5) test.stop(); }
            @Override public void onLog(String line) {
                super.onLog(line);
                if (line.contains("recording ended after")) check(saving.outputs.isEmpty()
                        && !saving.calls.contains(0x9153), "no picture is asked for until the recording has ended");
            }
        };
        waits.test.saveWaitMs = 300;
        waits.go();
        check(waits.failure == null && waits.frames == 5 && waits.recording.equals(Arrays.asList(true, false))
                && waits.logged("recording ended after"), "the picture comes once the recording has been saved");
        check(Collections.frequency(saving.calls, 0x911C) == 1 && !good.camera.calls.contains(0x911C),
                "the buttons are unlocked once, and only after joining a recording");

        FakeCamera sleepy = new FakeCamera();
        Run woken = new Run(sleepy) {
            @Override public void onFrame(byte[] jpeg, long received) {
                frames++;
                if (frames == 5) sleepy.asleep = true;
                if (frames == 50) test.stop();
                try { Thread.sleep(5); } catch (InterruptedException ignored) { }
            }
        };
        woken.go();
        check(woken.failure == null && woken.logged("Picture paused") && woken.logged("Picture is back"), "a paused picture is woken up");

        FakeCamera warned = new FakeCamera();
        Run stays = new Run(warned) {
            @Override public void onFrame(byte[] jpeg, long received) {
                frames++;
                if (frames == 20) warned.warn = true;
                if (frames == 120) test.stop();
                try { Thread.sleep(5); } catch (InterruptedException ignored) { }
            }
        };
        stays.go();
        check(Collections.frequency(warned.calls, 0x911D) == 2, "stay-awake sent at the start and on a shutdown warning");

        FakeCamera refuses = new FakeCamera();
        refuses.keepOnCode = 0x2005;
        refuses.warn = true;
        Run carriesOn = new Run(refuses).go();
        check(carriesOn.failure == null && Collections.frequency(refuses.calls, 0x911D) == 1, "an unsupported stay-awake is sent once only");

        FakeCamera dies = new FakeCamera();
        dies.dieAfter = 60;
        Run drops = new Run(dies) {
            @Override public void onFrame(byte[] jpeg, long received) {
                frames++;
                if (frames == 1) test.requestRecording(true);
                try { Thread.sleep(10); } catch (InterruptedException ignored) { }
            }
        };
        drops.test.giveUpAfterMs = 1500;
        drops.go();
        check(drops.failure != null && drops.failure.startsWith("No picture"), "a dead picture ends the run so the app can reconnect");
        check(dies.recordValue == 4, "a dropped connection does not stop the recording");
        System.out.println(checks + " checks passed");
    }
}
