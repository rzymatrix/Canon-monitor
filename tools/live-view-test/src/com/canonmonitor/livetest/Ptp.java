package com.canonmonitor.livetest;

import java.io.IOException;
import java.util.Arrays;

/**
 * Minimal PTP (Picture Transfer Protocol) client. No Android classes, so it can be tested on a PC.
 * Container layout, little endian: u32 length, u16 type, u16 code, u32 transaction id, payload.
 */
final class Ptp {
    static final int OK = 0x2001;
    static final int DEVICE_BUSY = 0x2019;
    static final int SESSION_ALREADY_OPEN = 0x201E;

    private static final int COMMAND = 1, DATA = 2, RESPONSE = 3, EVENT = 4;
    private static final int HEADER = 12;
    private static final int MAX_CONTAINER = 32 * 1024 * 1024;

    /** Raw USB pipe. Both methods throw on failure; read may return 0 for an empty packet. */
    interface Pipe {
        void write(byte[] data) throws IOException;
        int read(byte[] buffer) throws IOException;
    }

    static final class Reply {
        final int code;
        final byte[] data;
        Reply(int code, byte[] data) { this.code = code; this.data = data; }
        boolean ok() { return code == OK; }
    }

    private final Pipe pipe;
    private final byte[] chunk = new byte[128 * 1024];
    private int chunkPos, chunkEnd;
    private int nextTransaction = 1;

    Ptp(Pipe pipe) { this.pipe = pipe; }

    /** GetDeviceInfo and OpenSession must both use transaction id 0. */
    Reply callWithIdZero(int operation, int... params) throws IOException {
        return run(0, operation, null, params);
    }

    Reply call(int operation, int... params) throws IOException {
        return run(nextTransaction++, operation, null, params);
    }

    Reply send(int operation, byte[] payload) throws IOException {
        return run(nextTransaction++, operation, payload);
    }

    private Reply run(int id, int operation, byte[] out, int... params) throws IOException {
        byte[] command = container(COMMAND, operation, id, params.length * 4);
        for (int i = 0; i < params.length; i++) putU32(command, HEADER + i * 4, params[i]);
        pipe.write(command);
        if (out != null) {
            byte[] data = container(DATA, operation, id, out.length);
            System.arraycopy(out, 0, data, HEADER, out.length);
            pipe.write(data);
        }

        byte[] received = null;
        while (true) {
            byte[] header = readExactly(HEADER);
            long length = u32(header, 0) & 0xFFFFFFFFL;
            int type = u16(header, 4);
            int code = u16(header, 6);
            if (length < HEADER || length > MAX_CONTAINER) {
                throw new IOException("Bad packet length " + length + " while waiting for " + hex(operation));
            }
            byte[] payload = readExactly((int) length - HEADER);
            if (type == EVENT) continue;
            if (u32(header, 8) != id) {
                throw new IOException("Reply to a different request while waiting for " + hex(operation));
            }
            if (type == DATA) received = payload;
            else if (type == RESPONSE) return new Reply(code, received);
            else throw new IOException("Unexpected packet type " + type + " for " + hex(operation));
        }
    }

    private byte[] readExactly(int count) throws IOException {
        byte[] result = new byte[count];
        int done = 0, empty = 0;
        while (done < count) {
            if (chunkPos == chunkEnd) {
                chunkPos = 0;
                chunkEnd = 0;
                chunkEnd = pipe.read(chunk);
                if (chunkEnd == 0) {
                    if (++empty > 5) throw new IOException("Camera sent only empty packets");
                    continue;
                }
                empty = 0;
            }
            int n = Math.min(count - done, chunkEnd - chunkPos);
            System.arraycopy(chunk, chunkPos, result, done, n);
            chunkPos += n;
            done += n;
        }
        return result;
    }

    private static byte[] container(int type, int code, int id, int payloadLength) {
        byte[] b = new byte[HEADER + payloadLength];
        putU32(b, 0, b.length);
        b[4] = (byte) type;
        b[6] = (byte) code;
        b[7] = (byte) (code >>> 8);
        putU32(b, 8, id);
        return b;
    }

    static int u16(byte[] b, int at) { return (b[at] & 0xFF) | (b[at + 1] & 0xFF) << 8; }

    static int u32(byte[] b, int at) { return u16(b, at) | u16(b, at + 2) << 16; }

    static void putU32(byte[] b, int at, int value) {
        for (int i = 0; i < 4; i++) b[at + i] = (byte) (value >>> (8 * i));
    }

    static String hex(int value) { return String.format("0x%04X", value); }

    /** The parts of the DeviceInfo dataset this test needs. The serial number is never read. */
    static final class DeviceInfo {
        int vendorExtensionId;
        int[] operations;
        String manufacturer, model, version;

        static DeviceInfo parse(byte[] b) throws IOException {
            try {
                DeviceInfo info = new DeviceInfo();
                info.vendorExtensionId = u32(b, 2);
                int[] at = {8};
                string(b, at);              // vendor extension description
                at[0] += 2;                 // functional mode
                info.operations = u16Array(b, at);
                u16Array(b, at);            // events
                u16Array(b, at);            // device properties
                u16Array(b, at);            // capture formats
                u16Array(b, at);            // image formats
                info.manufacturer = string(b, at);
                info.model = string(b, at);
                info.version = string(b, at);
                return info;
            } catch (RuntimeException e) {
                throw new IOException("Could not read the camera's description", e);
            }
        }

        boolean supports(int operation) {
            for (int candidate : operations) if (candidate == operation) return true;
            return false;
        }

        private static int[] u16Array(byte[] b, int[] at) {
            int count = u32(b, at[0]);
            at[0] += 4;
            if (count < 0 || count > (b.length - at[0]) / 2) throw new IllegalArgumentException();
            int[] values = new int[count];
            for (int i = 0; i < count; i++, at[0] += 2) values[i] = u16(b, at[0]);
            return values;
        }

        private static String string(byte[] b, int[] at) {
            int count = b[at[0]++] & 0xFF;
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < count; i++, at[0] += 2) {
                char c = (char) u16(b, at[0]);
                if (c != 0) s.append(c);
            }
            return s.toString();
        }
    }

    /** Finds the JPEG inside a Canon viewfinder reply, or returns null if there isn't one. */
    static byte[] findJpeg(byte[] b) {
        int at = 0;
        while (at + 10 <= b.length) {
            int length = u32(b, at);
            int type = u32(b, at + 4);
            if (length < 8 || length > b.length - at) return null;
            boolean jpeg = length > 10 && (b[at + 8] & 0xFF) == 0xFF && (b[at + 9] & 0xFF) == 0xD8;
            if ((type == 1 || type == 11) && jpeg) return Arrays.copyOfRange(b, at + 8, at + length);
            at += length;
        }
        return null;
    }
}
