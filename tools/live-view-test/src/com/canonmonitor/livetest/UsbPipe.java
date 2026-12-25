package com.canonmonitor.livetest;

import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbEndpoint;
import android.hardware.usb.UsbInterface;
import android.hardware.usb.UsbManager;
import java.io.Closeable;
import java.io.IOException;

/** Opens the camera's PTP interface plainly: no USB resets, large reads, 10 second timeout. */
final class UsbPipe implements Ptp.Pipe, Closeable {
    private static final int TIMEOUT_MS = 10_000, SMALL_READ = 16 * 1024;
    private static final long INSTANT_FAILURE_NANOS = 50_000_000;

    private final UsbDeviceConnection connection;
    private final UsbInterface usbInterface;
    private final UsbEndpoint in, out;
    private volatile boolean largeReads = true;

    private UsbPipe(UsbDeviceConnection connection, UsbInterface usbInterface, UsbEndpoint in, UsbEndpoint out) {
        this.connection = connection;
        this.usbInterface = usbInterface;
        this.in = in;
        this.out = out;
    }

    static UsbInterface findPtp(UsbDevice device) {
        for (int i = 0; i < device.getInterfaceCount(); i++) {
            UsbInterface candidate = device.getInterface(i);
            if (candidate.getInterfaceClass() == UsbConstants.USB_CLASS_STILL_IMAGE) return candidate;
        }
        return null;
    }

    static UsbPipe open(UsbManager manager, UsbDevice device) throws IOException {
        UsbInterface ptp = findPtp(device);
        if (ptp == null) throw new IOException("The camera has no photo/PTP connection");
        UsbEndpoint in = null, out = null;
        for (int i = 0; i < ptp.getEndpointCount(); i++) {
            UsbEndpoint e = ptp.getEndpoint(i);
            if (e.getType() != UsbConstants.USB_ENDPOINT_XFER_BULK) continue;
            if (e.getDirection() == UsbConstants.USB_DIR_IN) in = e; else out = e;
        }
        if (in == null || out == null) throw new IOException("The camera's USB channels are missing");
        UsbDeviceConnection connection = manager.openDevice(device);
        if (connection == null) throw new IOException("Android could not open the camera");
        if (!connection.claimInterface(ptp, true)) {
            connection.close();
            throw new IOException("Another app is holding the camera");
        }
        return new UsbPipe(connection, ptp, in, out);
    }

    @Override public void write(byte[] data) throws IOException {
        int sent = 0;
        while (sent < data.length) {
            int n = connection.bulkTransfer(out, data, sent, data.length - sent, TIMEOUT_MS);
            if (n <= 0) throw new IOException("USB write failed (" + n + ")");
            sent += n;
        }
    }

    @Override public int read(byte[] buffer) throws IOException {
        int size = largeReads ? buffer.length : Math.min(buffer.length, SMALL_READ);
        long started = System.nanoTime();
        int n = connection.bulkTransfer(in, buffer, size, TIMEOUT_MS);
        if (n < 0 && size > SMALL_READ && System.nanoTime() - started < INSTANT_FAILURE_NANOS) {
            // Failing at once means the phone refused the size, before any data moved. Small reads always fit.
            largeReads = false;
            n = connection.bulkTransfer(in, buffer, SMALL_READ, TIMEOUT_MS);
        }
        if (n < 0) throw new IOException("USB read failed (" + n + ")");
        return n;
    }

    String readSize() { return largeReads ? "large" : "small"; }

    @Override public void close() {
        connection.releaseInterface(usbInterface);
        connection.close();
    }
}
