package com.canonmonitor.livetest;

import android.annotation.TargetApi;
import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.Process;
import android.view.Display;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.RoundedCorner;
import android.view.Surface;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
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
    private SharedPreferences settings;
    private SurfaceView picture;
    private TextView log, timer, numbers, hint, cardTitle, cardBody, cardWarning;
    private Button connect, disconnect;
    private RecordButton record;
    private TallyBorder border;
    private View card, debugText, developerSettings, settingsLayer;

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

    static volatile String backgroundProblem;

    private static final int AMBER = 0xFFFFC04D, RED = 0xFFFF3B30, SOFT_WHITE = 0xB3FFFFFF;
    private static final int BORDER = 3, PICTURE_GAP = 2, RECORD_SIZE = 72;     // in dp
    private int pictureWidth = 16, pictureHeight = 9;     // the camera's picture, or its usual shape until one arrives
    private int holeLeft, holeRight;     // how far the phone's own camera hole reaches in from each side
    private static final int PANEL = 0xF2161618, ROW = 0x14FFFFFF;
    private static final String SHOW_DEBUG = "show_debug_text", SURVIVE_PULL = "keep_recording_if_unplugged";
    private static final long PICTURE_LATE_NANOS = 2_000_000_000L;
    private static final String PICTURE_LATE = "Picture paused, waiting for the camera";
    private volatile long lastPictureAt;     // 0 until the first picture of a connection
    private String tapWord = "Connect";
    private float touchX, touchY;
    private boolean touchedAtTop;
    private ScrollView settingsPanel;

    // Reconnecting after a drop
    private static final String CONNECT_WARNING = 
            "If the camera is recording, stop it on the camera first. Connecting ends the recording and can lock the camera's buttons.";
    private static final String LOST_WHILE_RECORDING =
            "If it is still recording, stop it on the camera before you reconnect. Reconnecting ends the recording and can lock the camera's buttons.";
    private static final long KEEP_TRYING_MS = 120_000;
    private boolean wanted;
    private volatile boolean visible;
    private long tryUntil, takeStartedBeforeDrop;
    private String askedFor = "";

    // Used only on the decoder thread. Three bitmaps take turns, so none is reused while still on its way out.
    private final Bitmap[] bitmaps = new Bitmap[3];
    private final BitmapFactory.Options decodeOptions = new BitmapFactory.Options();
    private final Paint smooth = new Paint(Paint.FILTER_BITMAP_FLAG);
    private int turn, shownWidth, shownHeight;
    private Surface ratedSurface;
    private Boost boost;
    private LiveTest shownRun;

    private static final class Frame {
        final byte[] jpeg;
        final long receivedNanos;
        final LiveTest run;
        Frame(LiveTest run, byte[] jpeg, long receivedNanos) {
            this.run = run;
            this.jpeg = jpeg;
            this.receivedNanos = receivedNanos;
        }
    }

    private final BroadcastReceiver permissionReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            UsbDevice device = findCamera();
            if (device != null && usb.hasPermission(device)) start(device);
            else {
                addLog("Camera access was not allowed");
                if (!wanted) problem("Camera access needed", "Allow access when Android asks, so the app can show the picture.");
            }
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
            if (++ticks % 15 == 0) {
                if (lastTest != null && debugText.getVisibility() == View.VISIBLE) numbers.setText(numbers(lastTest));
                // A frozen picture must never pass for a live one.
                if (test != null && lastPictureAt != 0) {
                    boolean late = System.nanoTime() - lastPictureAt > PICTURE_LATE_NANOS;
                    boolean saysLate = hint.getVisibility() == View.VISIBLE && PICTURE_LATE.contentEquals(hint.getText());
                    if (late && !saysLate) showHint(PICTURE_LATE, 0);
                    else if (!late && saysLate) hint.setVisibility(View.GONE);
                }
            }
            main.postDelayed(this, 33);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        usb = (UsbManager) getSystemService(USB_SERVICE);
        settings = getSharedPreferences("settings", MODE_PRIVATE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        useFastestDisplayMode();
        useWholeScreen();
        buildScreen();
        IntentFilter filter = new IntentFilter(USB_PERMISSION);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(permissionReceiver, filter, RECEIVER_NOT_EXPORTED);
        else registerReceiver(permissionReceiver, filter);
        waitForTap("Connect", CONNECT_WARNING);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) hideSystemBars();
    }

    @Override public void onBackPressed() {
        if (settingsLayer.getVisibility() == View.VISIBLE) showSettings(false);
        else super.onBackPressed();
    }

    @Override protected void onStart() {
        super.onStart();
        visible = true;
        if (lastPictureAt != 0) lastPictureAt = System.nanoTime();     // no pictures are shown while the app is away
        main.post(tick);
        if (test != null && recording) addLog("Back in the app, still connected and recording");
    }

    @Override protected void onStop() {
        visible = false;
        main.removeCallbacks(tick);
        main.removeCallbacks(reconnect);
        if (test != null) {
            // Coming back would mean connecting again, and that ends a recording. So stay connected during one.
            if (recording) addLog("App left while recording, staying connected"
                    + (backgroundProblem == null ? "" : " (background problem: " + backgroundProblem + ")"));
            else test.stop();
        } else if (wanted) {
            waitForTap("Connect", CONNECT_WARNING);
        }
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (test != null) test.stop();
        unregisterReceiver(permissionReceiver);
        decoder.shutdown();
        super.onDestroy();
    }

    private void buildScreen() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.setOnTouchListener((v, event) -> { if (swipe(event) < 0) showSettings(true); return true; });
        root.setOnApplyWindowInsetsListener((v, insets) -> { readScreenShape(insets); return insets; });
        root.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (r - l != oldR - oldL || b - t != oldB - oldT) v.post(this::arrange);
        });

        picture = new SurfaceView(this);
        picture.getHolder().setFormat(PixelFormat.RGBX_8888);
        root.addView(picture, new FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER));

        card = buildCard();
        root.addView(card, new FrameLayout.LayoutParams(MATCH, MATCH));

        border = new TallyBorder(this, dp(BORDER), RED);
        border.setVisibility(View.GONE);
        root.addView(border, new FrameLayout.LayoutParams(MATCH, MATCH));

        debugText = buildDebugText();
        FrameLayout.LayoutParams left = new FrameLayout.LayoutParams(dp(430), WRAP, Gravity.LEFT | Gravity.BOTTOM);
        left.bottomMargin = dp(16);
        root.addView(debugText, left);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.VERTICAL);
        top.setGravity(Gravity.CENTER_HORIZONTAL);
        timer = text(20, Color.WHITE);
        timer.setTypeface(Typeface.MONOSPACE);
        timer.setPadding(dp(14), dp(4), dp(14), dp(4));
        timer.setBackground(rounded(0x99000000, 10));
        timer.setVisibility(View.GONE);
        top.addView(timer, new LinearLayout.LayoutParams(WRAP, WRAP));
        hint = text(14, AMBER);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(dp(14), dp(8), dp(14), dp(8));
        hint.setBackground(rounded(0xCC000000, 10));
        hint.setMaxWidth(dp(440));
        hint.setVisibility(View.GONE);
        LinearLayout.LayoutParams below = new LinearLayout.LayoutParams(WRAP, WRAP);
        below.topMargin = dp(8);
        top.addView(hint, below);
        FrameLayout.LayoutParams topPlace = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        topPlace.topMargin = dp(12);
        root.addView(top, topPlace);

        record = new RecordButton(this);
        record.setOnClickListener(v -> { if (test != null) test.requestRecording(!recording); });
        record.setVisibility(View.GONE);

        // The bar shows that there is something below; a tap opens it for anyone who can't swipe.
        FrameLayout handle = new FrameLayout(this);
        handle.setContentDescription("Settings");
        View bar = new View(this);
        bar.setBackground(rounded(0x99FFFFFF, 2));
        handle.addView(bar, new FrameLayout.LayoutParams(dp(44), dp(4), Gravity.CENTER));
        handle.setOnClickListener(v -> showSettings(true));
        handle.setOnTouchListener((v, event) -> { if (swipe(event) < 0) showSettings(true); return false; });
        root.addView(handle, new FrameLayout.LayoutParams(dp(120), dp(48), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));

        settingsLayer = buildSettings();
        settingsLayer.setVisibility(View.GONE);
        root.addView(settingsLayer, new FrameLayout.LayoutParams(MATCH, MATCH));

        // On top of the settings, so recording can be started and stopped while they are open.
        root.addView(record, new FrameLayout.LayoutParams(dp(RECORD_SIZE), dp(RECORD_SIZE)));     // placed by arrange()

        setContentView(root);
    }

    /** Covers the picture whenever it isn't live, so an old picture can't be mistaken for the current one. */
    private View buildCard() {
        FrameLayout back = new FrameLayout(this);
        back.setBackgroundColor(0xFF0B0B0D);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        cardTitle = text(28, Color.WHITE);
        cardTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        cardBody = text(16, SOFT_WHITE);
        cardWarning = text(14, AMBER);
        for (TextView words : new TextView[] {cardTitle, cardBody, cardWarning}) {
            words.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(MATCH, WRAP);
            place.bottomMargin = dp(10);
            box.addView(words, place);
        }
        connect = button("Connect", Color.WHITE, Color.BLACK, v -> toggleConnection());
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(dp(200), dp(48));
        place.topMargin = dp(10);
        box.addView(connect, place);
        back.addView(box, new FrameLayout.LayoutParams(dp(440), WRAP, Gravity.CENTER));
        return back;
    }

    private View buildDebugText() {
        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(dp(12), dp(8), dp(12), dp(8));
        words.setBackground(rounded(0x99000000, 10));
        numbers = text(12, Color.WHITE);
        log = text(11, SOFT_WHITE);
        words.addView(numbers);
        words.addView(log);
        words.setVisibility(settings.getBoolean(SHOW_DEBUG, false) ? View.VISIBLE : View.GONE);
        return words;
    }

    private View buildSettings() {
        FrameLayout layer = new FrameLayout(this);
        layer.setOnTouchListener((v, event) -> {
            // A tap above the panel or a swipe down closes it.
            float moved = swipe(event);
            if (event.getAction() == MotionEvent.ACTION_UP && moved >= 0) showSettings(false);
            return true;
        });

        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setPadding(dp(24), dp(16), dp(24), dp(20));

        LinearLayout heading = row();
        heading.setBackground(null);
        heading.setPadding(0, 0, 0, 0);
        heading.addView(text("Settings", 20), new LinearLayout.LayoutParams(0, WRAP, 1));
        heading.addView(button("Close", ROW, Color.WHITE, v -> showSettings(false)), new LinearLayout.LayoutParams(dp(110), dp(48)));
        rows.addView(heading, rowPlace());

        LinearLayout camera = row();
        camera.addView(text("Camera connection", 16), new LinearLayout.LayoutParams(0, WRAP, 1));
        disconnect = button("Disconnect", ROW, Color.WHITE, v -> { showSettings(false); toggleConnection(); });
        camera.addView(disconnect, new LinearLayout.LayoutParams(dp(150), dp(48)));
        rows.addView(camera, rowPlace());

        rows.addView(toggle("Keep recording if the cable is pulled out", SURVIVE_PULL, null), rowPlace());
        TextView surviveNote = text(13, SOFT_WHITE);
        surviveNote.setText("When this is on, the camera's own buttons say \"busy\" while connected. Record from the phone instead. "
                + "Used from the next time you connect.");
        surviveNote.setPadding(dp(16), 0, dp(16), dp(12));
        rows.addView(surviveNote);

        LinearLayout developer = row();
        TextView arrow = text("Show", 14);
        arrow.setTextColor(SOFT_WHITE);
        developer.addView(text("Developer settings", 16), new LinearLayout.LayoutParams(0, WRAP, 1));
        developer.addView(arrow);
        rows.addView(developer, rowPlace());

        LinearLayout tools = new LinearLayout(this);
        tools.setOrientation(LinearLayout.VERTICAL);
        tools.setPadding(dp(16), 0, 0, 0);
        tools.setVisibility(View.GONE);
        developerSettings = tools;
        developer.setOnClickListener(v -> {
            boolean open = developerSettings.getVisibility() != View.VISIBLE;
            developerSettings.setVisibility(open ? View.VISIBLE : View.GONE);
            arrow.setText(open ? "Hide" : "Show");
            if (open) settingsPanel.post(() -> settingsPanel.smoothScrollTo(0, developer.getTop()));
        });

        tools.addView(toggle("Show debug text", SHOW_DEBUG,
                () -> debugText.setVisibility(settings.getBoolean(SHOW_DEBUG, false) ? View.VISIBLE : View.GONE)), rowPlace());

        LinearLayout report = row();
        report.addView(text("Connection report", 16), new LinearLayout.LayoutParams(0, WRAP, 1));
        report.addView(button("Copy", ROW, Color.WHITE, v -> copyReport()), new LinearLayout.LayoutParams(dp(110), dp(48)));
        tools.addView(report, rowPlace());
        rows.addView(tools, new LinearLayout.LayoutParams(MATCH, WRAP));

        ScrollView panel = new ScrollView(this);
        settingsPanel = panel;
        panel.setOnTouchListener((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_DOWN) touchedAtTop = panel.getScrollY() == 0;
            if (swipe(event) > 0 && touchedAtTop) showSettings(false);
            return false;
        });
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(PANEL);
        float r = dp(20);
        shape.setCornerRadii(new float[] {r, r, r, r, 0, 0, 0, 0});
        panel.setBackground(shape);
        panel.setClickable(true);
        panel.addView(rows);
        // No more than the lower 60% of the screen, so the picture stays in view.
        LinearLayout split = new LinearLayout(this);
        split.setOrientation(LinearLayout.VERTICAL);
        split.addView(new View(this), new LinearLayout.LayoutParams(MATCH, 0, 4));
        LinearLayout.LayoutParams lower = new LinearLayout.LayoutParams(dp(560), 0, 6);
        lower.gravity = Gravity.CENTER_HORIZONTAL;
        split.addView(panel, lower);
        layer.addView(split, new FrameLayout.LayoutParams(MATCH, MATCH));
        return layer;
    }

    /** How far a finished touch moved down, or below zero for a clear swipe up. Anything unclear counts as 0. */
    private float swipe(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            touchX = event.getX();
            touchY = event.getY();
        } else if (event.getAction() == MotionEvent.ACTION_UP) {
            float across = event.getX() - touchX, down = event.getY() - touchY;
            if (Math.abs(down) > dp(48) && Math.abs(down) > Math.abs(across)) return down;
        }
        return 0;
    }

    private void showSettings(boolean show) {
        settingsLayer.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    @SuppressWarnings("deprecation") // The replacement needs Android 11; this works on every version the app supports.
    private void hideSystemBars() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    private void showCard(String title, String body, String warning, String button) {
        cardTitle.setText(title);
        cardBody.setText(body);
        cardWarning.setText(warning);
        cardWarning.setVisibility(warning.isEmpty() ? View.GONE : View.VISIBLE);
        connect.setText(button);
        card.setVisibility(View.VISIBLE);
        record.setVisibility(View.GONE);
        hint.setVisibility(View.GONE);
        disconnect.setEnabled(wanted);
        disconnect.setAlpha(wanted ? 1 : 0.4f);
    }

    /** Says what went wrong while keeping the warning and the button that belong to the current situation. */
    private void problem(String title, String body) {
        showCard(title, body, cardWarning.getText().toString(), tapWord);
    }

    private final Runnable hideHint = () -> hint.setVisibility(View.GONE);

    /** Shows a short message over the picture, for good if ms is 0. */
    private void showHint(String words, long ms) {
        main.removeCallbacks(hideHint);
        hint.setText(words);
        hint.setVisibility(View.VISIBLE);
        if (ms > 0) main.postDelayed(hideHint, ms);
    }

    private void pictureArrived(LiveTest run) {
        if (test != run || !wanted) return;
        card.setVisibility(View.GONE);
        record.setVisibility(View.VISIBLE);
    }

    private void toggleConnection() {
        if (wanted) {
            wanted = false;
            main.removeCallbacks(reconnect);
            if (test != null) {
                test.stop();
                showCard("Disconnecting\u2026", "", "", "Disconnect");
                connect.setEnabled(false);
            } else {
                waitForTap("Connect", CONNECT_WARNING);
                takeStartedBeforeDrop = 0;
                addLog("Stopped trying to reconnect");
            }
            return;
        }
        UsbDevice device = findCamera();
        if (device == null) {
            addLog("No Canon camera found");
            problem("No camera found", "Check that the camera is on and that the cable carries data, not only power.");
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

    /** Connecting ends a recording that is already running, so only the person at the camera can decide to do it. */
    private void waitForTap(String button, String why) {
        wanted = false;
        main.removeCallbacks(reconnect);
        tapWord = button;
        if (button.equals("Reconnect")) showCard("Connection lost", lastTest != null && lastTest.remoteControl
                ? "The camera has probably stopped and saved the recording. Check it." : "The camera may still be recording.", why, button);
        else showCard("Canon Monitor", "Plug in the camera and switch it on in movie mode.", why, button);
    }

    private void keepTrying() {
        tryUntil = SystemClock.elapsedRealtime() + KEEP_TRYING_MS;
        main.removeCallbacks(reconnect);
        main.postDelayed(reconnect, 1000);
    }

    private void tryReconnect() {
        if (!wanted || !visible || test != null) return;
        if (SystemClock.elapsedRealtime() > tryUntil) {
            takeStartedBeforeDrop = 0;
            waitForTap("Connect", CONNECT_WARNING);
            problem("Could not reconnect", "Check the camera and the cable, then try again.");
            addLog("Could not reconnect within 2 minutes");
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
            if (!wanted) problem("Could not open the camera", "Unplug the cable, plug it in again and retry.");
            return;
        }
        final LiveTest run = new LiveTest(pipe, new LiveTest.Listener() {
            @Override public void onLog(String line) { main.post(() -> addLog(line)); }
            @Override public void onFrame(byte[] jpeg, long received) { showFrame(new Frame(test, jpeg, received)); }
            @Override public void onRecording(boolean on) { main.post(() -> recordingReported(on)); }
            @Override public void onRecordingRefused(boolean start) {
                main.post(() -> showHint(start ? "The camera did not start recording" : "The camera did not stop recording", 4000));
            }
        });
        run.remoteControl = !settings.getBoolean(SURVIVE_PULL, false);
        lastPictureAt = 0;
        backgroundProblem = null;
        startService(new Intent(this, StayConnected.class));
        test = run;
        lastTest = run;
        wanted = true;
        showCard("Connecting\u2026", "Waiting for the camera's picture.", "", "Cancel");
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
        stopService(new Intent(this, StayConnected.class));
        boolean lostWhileRecording = wanted && recording;
        if (lostWhileRecording) takeStartedBeforeDrop = recordingSince;
        showRecording(false);
        connect.setEnabled(true);
        if (!wanted) {
            takeStartedBeforeDrop = 0;
            waitForTap("Connect", CONNECT_WARNING);
        } else if (lostWhileRecording) {
            addLog("Connection lost during a recording. Not reconnecting until you tap Reconnect.");
            waitForTap("Reconnect", LOST_WHILE_RECORDING);
        } else if (!visible) {
            waitForTap("Connect", CONNECT_WARNING);
        } else {
            addLog("Connection lost, trying to reconnect");
            showCard("Connection lost", "Trying to reconnect\u2026", "", "Stop trying");
            // Only a connection that worked earns a fresh two minutes, so a dead camera can't loop forever.
            if (run.standby.any() || run.recordingStats.any() || tryUntil == 0) keepTrying();
            else main.postDelayed(reconnect, 1000);
        }
    }

    /** Decoding runs off the camera thread and skips to the newest frame, so it can't slow the camera down. */
    private void showFrame(Frame frame) {
        if (!visible) return;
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
        lastPictureAt = drawn;
        if (frame.run != shownRun) {
            shownRun = frame.run;
            main.post(() -> pictureArrived(frame.run));
        }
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

    /** Makes the buffer exactly the camera's size; arrange() gives the view the same shape so nothing is stretched. */
    private void fitPicture(int width, int height) {
        pictureWidth = width;
        pictureHeight = height;
        picture.getHolder().setFixedSize(width, height);
        arrange();
    }

    /** Fits the whole picture inside the red line, and puts the record button beside it when there is room. */
    private void arrange() {
        View screen = (View) picture.getParent();
        int edge = dp(BORDER + PICTURE_GAP);
        if (screen.getWidth() <= 2 * edge || screen.getHeight() <= 2 * edge) return;     // not laid out yet
        float scale = Math.min((float) (screen.getWidth() - 2 * edge) / pictureWidth,
                (float) (screen.getHeight() - 2 * edge) / pictureHeight);
        int width = Math.round(pictureWidth * scale);
        picture.setLayoutParams(new FrameLayout.LayoutParams(width, Math.round(pictureHeight * scale), Gravity.CENTER));

        // On the side away from the phone's own camera, which would otherwise sit in the middle of the button.
        boolean onLeft = holeRight > holeLeft;
        int beside = (screen.getWidth() - width) / 2, size = dp(RECORD_SIZE);
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(size, size,
                (onLeft ? Gravity.LEFT : Gravity.RIGHT) | Gravity.CENTER_VERTICAL);
        int margin = beside >= size + 2 * edge ? (beside - size) / 2 : dp(20);
        if (onLeft) place.leftMargin = margin;
        else place.rightMargin = margin;
        record.setLayoutParams(place);

        FrameLayout.LayoutParams words = (FrameLayout.LayoutParams) debugText.getLayoutParams();
        words.leftMargin = dp(24) + holeLeft;
        debugText.setLayoutParams(words);
    }

    /** Without this, Android keeps the strip next to the phone's own camera black and moves everything off centre. */
    private void useWholeScreen() {
        if (Build.VERSION.SDK_INT < 28) return;
        WindowManager.LayoutParams params = getWindow().getAttributes();
        params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        getWindow().setAttributes(params);
    }

    private void readScreenShape(WindowInsets insets) {
        if (Build.VERSION.SDK_INT >= 28) {
            DisplayCutout hole = insets.getDisplayCutout();
            holeLeft = hole == null ? 0 : hole.getSafeInsetLeft();
            holeRight = hole == null ? 0 : hole.getSafeInsetRight();
        }
        if (Build.VERSION.SDK_INT >= 31) {
            border.setCorners(corner(insets, RoundedCorner.POSITION_TOP_LEFT), corner(insets, RoundedCorner.POSITION_TOP_RIGHT),
                    corner(insets, RoundedCorner.POSITION_BOTTOM_RIGHT), corner(insets, RoundedCorner.POSITION_BOTTOM_LEFT));
        } else {
            // Older Android has no official way to ask; most phones with rounded screens set this value.
            int id = getResources().getIdentifier("rounded_corner_radius", "dimen", "android");
            float corner = id == 0 ? 0 : getResources().getDimension(id);
            border.setCorners(corner, corner, corner, corner);
        }
        picture.post(this::arrange);
    }

    @TargetApi(31)
    private static float corner(WindowInsets insets, int position) {
        RoundedCorner corner = insets.getRoundedCorner(position);
        return corner == null ? 0 : corner.getRadius();
    }

    private void recordingReported(boolean on) {
        if (recording && !on && wanted && card.getVisibility() == View.VISIBLE) {
            showHint("Connecting stopped the recording. If the camera's buttons stay locked, unplug the cable and connect again.", 10_000);
        }
        showRecording(on);
        // The first report after a drop settles it: either the same take goes on, or the old time is finished with.
        takeStartedBeforeDrop = 0;
        if (!on && !visible && test != null) test.stop();     // nothing left to stay connected for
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
        record.show(on);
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
        String report = "Canon Monitor 0.12\nPhone: " + Build.MANUFACTURER + " " + Build.MODEL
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

    private TextView text(int size, int color) {
        TextView view = new TextView(this);
        view.setTextColor(color);
        view.setTextSize(size);
        return view;
    }

    private TextView text(String words, int size) {
        TextView view = text(size, Color.WHITE);
        view.setText(words);
        return view;
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(56));
        row.setPadding(dp(16), dp(4), dp(8), dp(4));
        row.setBackground(rounded(ROW, 12));
        return row;
    }

    /** An on/off setting that is remembered. Starts off. */
    private Switch toggle(String label, String key, Runnable changed) {
        Switch view = new Switch(this);
        view.setText(label);
        view.setTextColor(Color.WHITE);
        view.setTextSize(16);
        view.setMinHeight(dp(56));
        view.setPadding(dp(16), 0, dp(16), 0);
        view.setBackground(rounded(ROW, 12));
        view.setChecked(settings.getBoolean(key, false));
        view.setOnCheckedChangeListener((v, on) -> {
            settings.edit().putBoolean(key, on).apply();
            if (changed != null) changed.run();
        });
        return view;
    }

    private LinearLayout.LayoutParams rowPlace() {
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(MATCH, WRAP);
        place.bottomMargin = dp(8);
        return place;
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private Button button(String label, int color, int textColor, View.OnClickListener action) {
        Button view = new Button(this);
        view.setText(label);
        view.setTextColor(textColor);
        view.setTextSize(15);
        view.setAllCaps(false);
        view.setStateListAnimator(null);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40808080), rounded(color, 24), null));
        view.setOnClickListener(action);
        return view;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
