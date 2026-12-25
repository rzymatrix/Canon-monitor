package com.canonmonitor.livetest;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.Process;
import android.view.Display;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

public final class MainActivity extends Activity {
    private static final String USB_PERMISSION = "com.canonmonitor.livetest.USB_PERMISSION";
    private static final int CANON = 0x04A9;
    private static final int MATCH = FrameLayout.LayoutParams.MATCH_PARENT;
    private static final int WRAP = FrameLayout.LayoutParams.WRAP_CONTENT;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService decoder = Executors.newSingleThreadExecutor();
    private final AtomicReference<Frame> waitingFrame = new AtomicReference<>();
    private final StringBuilder fullLog = new StringBuilder();
    private final ArrayDeque<String> recentLines = new ArrayDeque<>();

    private final long openedAt = SystemClock.elapsedRealtime();
    private UsbManager usb;
    private SurfaceView picture;
    private TextView log, timer, numbers;
    private Button connect, record;
    private View border;

    private LiveTest test;          // the current run, or null; only touched on the main thread
    private LiveTest lastTest;      // kept so the report still works after disconnecting
    private boolean recording;
    private long recordingSince;
    private volatile String frameSize = "none";
    private volatile LiveTest.Average waitTime = new LiveTest.Average(), decodeTime = new LiveTest.Average(),
            drawTime = new LiveTest.Average();
    private volatile int frameKilobytes;
    private volatile boolean boosted;
    private volatile String readSize = "?";
    private float fastestRefresh;

    // Reconnecting after a drop
    private static final long KEEP_TRYING_MS = 120_000;
    private boolean visible, wanted;
    private long tryUntil, takeStartedBeforeDrop;
    private String askedFor = "";

    // Used only on the decoder thread. Three bitmaps take turns, so none is reused while still on its way out.
    private final Bitmap[] bitmaps = new Bitmap[3];
    private final BitmapFactory.Options decodeOptions = new BitmapFactory.Options();
    private final Paint smooth = new Paint(Paint.FILTER_BITMAP_FLAG);
    private int turn, shownWidth, shownHeight;
    private Surface ratedSurface;
    private Boost boost;

    private static final class Frame {
        final byte[] jpeg;
        final long receivedNanos;
        Frame(byte[] jpeg, long receivedNanos) { this.jpeg = jpeg; this.receivedNanos = receivedNanos; }
    }

    private final BroadcastReceiver permissionReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            UsbDevice device = findCamera();
            if (device != null && usb.hasPermission(device)) start(device);
            else addLog("Camera access was not allowed. Tap Connect to try again.");
        }
    };

    private final Runnable reconnect = this::tryReconnect;

    private final Runnable tick = new Runnable() {
        private int ticks;

        @Override public void run() {
            if (recording) {
                long ms = SystemClock.elapsedRealtime() - recordingSince;
                timer.setText(String.format(Locale.US, "%02d:%02d.%03d", ms / 60000, ms / 1000 % 60, ms % 1000));
            }
            // The numbers change slowly: redrawing them for every frame would compete with the picture.
            if (lastTest != null && ++ticks % 15 == 0) numbers.setText(numbers(lastTest));
            main.postDelayed(this, 33);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        usb = (UsbManager) getSystemService(USB_SERVICE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        useFastestDisplayMode();
        buildScreen();
        IntentFilter filter = new IntentFilter(USB_PERMISSION);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(permissionReceiver, filter, RECEIVER_NOT_EXPORTED);
        else registerReceiver(permissionReceiver, filter);
        addLog("Plug in the camera, switch it on in movie mode, then tap Connect.");
    }

    @Override protected void onStart() {
        super.onStart();
        visible = true;
        main.post(tick);
        if (wanted) keepTrying();
    }

    @Override protected void onStop() {
        visible = false;
        main.removeCallbacks(tick);
        main.removeCallbacks(reconnect);
        if (test != null) test.stop();
        super.onStop();
    }

    @Override protected void onDestroy() {
        unregisterReceiver(permissionReceiver);
        decoder.shutdown();
        super.onDestroy();
    }

    private void buildScreen() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        picture = new SurfaceView(this);
        picture.getHolder().setFormat(PixelFormat.RGBX_8888);
        root.addView(picture, new FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER));

        border = new View(this);
        GradientDrawable line = new GradientDrawable();
        line.setStroke(dp(3), Color.RED);
        border.setBackground(line);
        border.setVisibility(View.GONE);
        root.addView(border, new FrameLayout.LayoutParams(MATCH, MATCH));

        timer = text(22);
        timer.setTypeface(Typeface.MONOSPACE);
        timer.setVisibility(View.GONE);
        FrameLayout.LayoutParams top = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        top.topMargin = dp(10);
        root.addView(timer, top);

        LinearLayout side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        connect = button("Connect", v -> toggleConnection());
        record = button("Record", v -> { if (test != null) test.requestRecording(!recording); });
        record.setEnabled(false);
        side.addView(connect);
        side.addView(record);
        side.addView(button("Hide text", v -> {
            boolean hide = log.getVisibility() == View.VISIBLE;
            log.setVisibility(hide ? View.GONE : View.VISIBLE);
            ((Button) v).setText(hide ? "Show text" : "Hide text");
        }));
        side.addView(button("Copy report", v -> copyReport()));
        FrameLayout.LayoutParams right = new FrameLayout.LayoutParams(dp(130), WRAP, Gravity.END | Gravity.CENTER_VERTICAL);
        right.rightMargin = dp(16);
        root.addView(side, right);

        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        numbers = text(13);
        log = text(12);
        words.addView(numbers);
        words.addView(log);
        FrameLayout.LayoutParams left = new FrameLayout.LayoutParams(dp(430), WRAP, Gravity.START | Gravity.BOTTOM);
        left.leftMargin = dp(40);
        left.bottomMargin = dp(16);
        root.addView(words, left);

        setContentView(root);
    }

    private void toggleConnection() {
        if (wanted) {
            wanted = false;
            main.removeCallbacks(reconnect);
            if (test != null) {
                test.stop();
                connect.setEnabled(false);
            } else {
                connect.setText("Connect");
                addLog("Stopped trying to reconnect");
            }
            return;
        }
        UsbDevice device = findCamera();
        if (device == null) {
            addLog("No Canon camera found. Check that it is on and the cable carries data.");
        } else if (usb.hasPermission(device)) {
            start(device);
        } else {
            askPermission(device);
        }
    }

    private void askPermission(UsbDevice device) {
        // Mutable because Android adds the user's answer to it; limited to this app by setPackage.
        int flags = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0;
        Intent answer = new Intent(USB_PERMISSION).setPackage(getPackageName());
        usb.requestPermission(device, PendingIntent.getBroadcast(this, 0, answer, flags));
    }

    private void keepTrying() {
        tryUntil = SystemClock.elapsedRealtime() + KEEP_TRYING_MS;
        main.removeCallbacks(reconnect);
        main.postDelayed(reconnect, 1000);
    }

    private void tryReconnect() {
        if (!wanted || !visible || test != null) return;
        if (SystemClock.elapsedRealtime() > tryUntil) {
            wanted = false;
            takeStartedBeforeDrop = 0;
            connect.setText("Connect");
            addLog("Could not reconnect within 2 minutes. Tap Connect to try again.");
            return;
        }
        UsbDevice device = findCamera();
        if (device != null && usb.hasPermission(device)) {
            start(device);
        } else if (device != null && !askedFor.equals(device.getDeviceName())) {
            // A camera that switched off and on again counts as new, so Android wants the user's OK again.
            askedFor = device.getDeviceName();
            askPermission(device);
        }
        if (test == null) main.postDelayed(reconnect, 1000);
    }

    /** A faster screen refresh means a new picture waits less before it is shown. */
    private void useFastestDisplayMode() {
        Display display = getWindowManager().getDefaultDisplay();
        Display.Mode best = display.getMode();
        for (Display.Mode mode : display.getSupportedModes()) {
            if (mode.getPhysicalWidth() == best.getPhysicalWidth() && mode.getPhysicalHeight() == best.getPhysicalHeight()
                    && mode.getRefreshRate() > best.getRefreshRate()) best = mode;
        }
        WindowManager.LayoutParams params = getWindow().getAttributes();
        params.preferredDisplayModeId = best.getModeId();
        fastestRefresh = best.getRefreshRate();
        getWindow().setAttributes(params);
    }

    private UsbDevice findCamera() {
        for (UsbDevice device : usb.getDeviceList().values()) {
            if (device.getVendorId() == CANON && UsbPipe.findPtp(device) != null) return device;
        }
        return null;
    }

    private void start(UsbDevice device) {
        if (test != null) return;
        if (fullLog.length() > 200_000) fullLog.delete(0, 100_000);
        fullLog.append("--- new connection ---\n");
        frameSize = "none";
        waitTime = new LiveTest.Average();
        decodeTime = new LiveTest.Average();
        drawTime = new LiveTest.Average();
        addLog(String.format("Found %s (USB %04X:%04X)", device.getProductName(), device.getVendorId(), device.getProductId()));
        final UsbPipe pipe;
        try {
            pipe = UsbPipe.open(usb, device);
        } catch (Exception e) {
            addLog("FAILED: " + e.getMessage());
            return;
        }
        final LiveTest run = new LiveTest(pipe, new LiveTest.Listener() {
            @Override public void onLog(String line) { main.post(() -> addLog(line)); }
            @Override public void onFrame(byte[] jpeg, long received) { showFrame(new Frame(jpeg, received)); }
            @Override public void onRecording(boolean on) { main.post(() -> showRecording(on)); }
        });
        test = run;
        lastTest = run;
        wanted = true;
        connect.setText("Disconnect");
        record.setEnabled(true);
        new Thread(() -> {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY);
            String failure = null;
            try {
                run.run();
            } catch (Exception e) {
                failure = "FAILED: " + e.getMessage();
            } finally {
                readSize = pipe.readSize();
                pipe.close();
            }
            final String message = failure;
            main.post(() -> finished(run, message));
        }, "camera").start();
    }

    private void finished(LiveTest run, String failure) {
        if (failure != null) addLog(failure);
        addLog("Session standby: " + run.standby.summary());
        addLog("Session recording: " + run.recordingStats.summary());
        test = null;
        boolean dropped = wanted;
        if (dropped && recording) takeStartedBeforeDrop = recordingSince;
        showRecording(false);
        connect.setEnabled(true);
        record.setEnabled(false);
        if (!wanted) {
            takeStartedBeforeDrop = 0;
            connect.setText("Connect");
        } else if (visible) {
            addLog("Connection lost, trying to reconnect");
            // Only a connection that worked earns a fresh two minutes, so a dead camera can't loop forever.
            if (run.standby.any() || run.recordingStats.any() || tryUntil == 0) keepTrying();
            else main.postDelayed(reconnect, 1000);
        }
    }

    /** Decoding runs off the camera thread and skips to the newest frame, so it can't slow the camera down. */
    private void showFrame(Frame frame) {
        if (waitingFrame.getAndSet(frame) != null || decoder.isShutdown()) return;
        decoder.execute(this::drawNewestFrame);
    }

    /**
     * Copies the picture unscaled into the screen's own buffer and lets the display hardware enlarge it.
     * That skips both the app's normal screen update and a trip through the graphics chip.
     */
    private void drawNewestFrame() {
        if (boost == null && Build.VERSION.SDK_INT >= 31) {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY);
            boost = new Boost(this);
            boosted = boost.active();
        }
        long started = System.nanoTime();
        Frame frame = waitingFrame.getAndSet(null);
        Bitmap bitmap = decode(frame.jpeg);
        if (bitmap == null) return;
        long decoded = System.nanoTime();

        int width = bitmap.getWidth(), height = bitmap.getHeight();
        if (width != shownWidth || height != shownHeight) {
            shownWidth = width;
            shownHeight = height;
            main.post(() -> fitPicture(width, height));
        }
        // Set for every picture because each new connection clears it.
        frameSize = width + " x " + height;
        Surface surface = picture.getHolder().getSurface();
        if (!surface.isValid()) return;
        try {
            if (surface != ratedSurface && Build.VERSION.SDK_INT >= 30) {
                // Keeps the screen refreshing fast; at 30 fps Android might otherwise slow it down.
                surface.setFrameRate(fastestRefresh, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT);
                ratedSurface = surface;
            }
            Canvas canvas = surface.lockCanvas(null);
            try {
                canvas.drawBitmap(bitmap, null, new Rect(0, 0, canvas.getWidth(), canvas.getHeight()), smooth);
            } finally {
                surface.unlockCanvasAndPost(canvas);
            }
        } catch (RuntimeException surfaceGone) {
            return; // The screen was closed while drawing; the next frame will find a new surface.
        }
        long drawn = System.nanoTime();
        waitTime.add(started - frame.receivedNanos);
        decodeTime.add(decoded - started);
        drawTime.add(drawn - decoded);
        frameKilobytes = frame.jpeg.length / 1024;
        if (boost != null) boost.worked(drawn - started);
    }

    private Bitmap decode(byte[] jpeg) {
        turn = (turn + 1) % bitmaps.length;
        decodeOptions.inMutable = true;
        decodeOptions.inBitmap = bitmaps[turn];
        try {
            bitmaps[turn] = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, decodeOptions);
        } catch (IllegalArgumentException sizeChanged) {
            decodeOptions.inBitmap = null;
            bitmaps[turn] = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length, decodeOptions);
        }
        return bitmaps[turn];
    }

    /** Makes the buffer exactly the camera's size, and the view the same shape so nothing is stretched. */
    private void fitPicture(int width, int height) {
        View parent = (View) picture.getParent();
        float scale = Math.min((float) parent.getWidth() / width, (float) parent.getHeight() / height);
        picture.getHolder().setFixedSize(width, height);
        picture.setLayoutParams(new FrameLayout.LayoutParams(
                Math.round(width * scale), Math.round(height * scale), Gravity.CENTER));
    }

    private void showRecording(boolean on) {
        if (on && !recording) {
            // Carry on counting if this is the same take after a reconnect.
            recordingSince = takeStartedBeforeDrop != 0 ? takeStartedBeforeDrop : SystemClock.elapsedRealtime();
            takeStartedBeforeDrop = 0;
        }
        recording = on;
        border.setVisibility(on ? View.VISIBLE : View.GONE);
        timer.setVisibility(on ? View.VISIBLE : View.GONE);
        record.setText(on ? "Stop" : "Record");
    }

    private String numbers(LiveTest run) {
        return "Picture size: " + frameSize
                + String.format(Locale.US, " (%d KB)\nPhone side: %.1f ms = USB %.1f + wait %.1f + decode %.1f + draw %.1f",
                        frameKilobytes, run.usbTime.ms() + waitTime.ms() + decodeTime.ms() + drawTime.ms(),
                        run.usbTime.ms(), waitTime.ms(), decodeTime.ms(), drawTime.ms())
                + "\nStandby: " + run.standby.summary()
                + "\nRecording: " + run.recordingStats.summary();
    }

    private void copyReport() {
        String report = "R6 Live View Test 0.4\nPhone: " + Build.MANUFACTURER + " " + Build.MODEL
                + ", Android " + Build.VERSION.RELEASE
                + String.format(Locale.US, "\nScreen: %.0f Hz now, %.0f Hz fastest. Processor boost: %s. USB reads: %s",
                        getWindowManager().getDefaultDisplay().getRefreshRate(), fastestRefresh, boosted ? "on" : "off", readSize)
                + (lastTest == null ? "\nNot connected yet" : "\nCamera: " + lastTest.camera + "\n" + numbers(lastTest))
                + "\n\nLog:\n" + fullLog;
        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("R6 test report", report));
        Toast.makeText(this, "Report copied", Toast.LENGTH_SHORT).show();
    }

    private void addLog(String line) {
        fullLog.append(String.format(Locale.US, "%8.1f  ", (SystemClock.elapsedRealtime() - openedAt) / 1000.0)).append(line).append('\n');
        recentLines.add(line);
        if (recentLines.size() > 9) recentLines.remove();
        log.setText(String.join("\n", recentLines));
    }

    private TextView text(int size) {
        TextView view = new TextView(this);
        view.setTextColor(Color.WHITE);
        view.setTextSize(size);
        view.setShadowLayer(4, 0, 0, Color.BLACK);
        return view;
    }

    private Button button(String label, View.OnClickListener action) {
        Button view = new Button(this);
        view.setText(label);
        view.setOnClickListener(action);
        return view;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
