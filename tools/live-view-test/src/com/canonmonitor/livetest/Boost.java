package com.canonmonitor.livetest;

import android.annotation.TargetApi;
import android.content.Context;
import android.os.PerformanceHintManager;
import android.os.Process;

/** Tells Android 12+ how quickly the calling thread must finish, so the processor doesn't idle between frames. */
@TargetApi(31)
final class Boost {
    private static final long TARGET_NANOS = 5_000_000;
    private final PerformanceHintManager.Session session;

    /** Call on the thread that does the work. */
    Boost(Context context) {
        PerformanceHintManager manager = context.getSystemService(PerformanceHintManager.class);
        session = manager == null ? null : manager.createHintSession(new int[] {Process.myTid()}, TARGET_NANOS);
    }

    boolean active() { return session != null; }

    void worked(long nanos) {
        if (session != null && nanos > 0) session.reportActualWorkDuration(nanos);
    }
}
