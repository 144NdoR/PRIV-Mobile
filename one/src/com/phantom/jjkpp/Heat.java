package com.phantom.jjkpp;

import android.app.Activity;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;
import com.winhub.hernandez.container.ContainerManager;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * How many frames per second the game draws: 60 on a cool phone, 45 once Android calls the heat moderate, 30 when it is severe. Down at once, up again
 * after two minutes that allow it. Without the step between, an S22+ went from 60 to 30 two and a half minutes after its start. The number goes into
 * phantom/fps.txt, and our launcher gives it to the running game (phantom.c, frames).
 */
final class Heat implements Runnable {
    static final int FAST = 60, WARM = 45, HOT = 30;
    private static final long EVERY = 5_000, BACK = 120_000;    // looks every 5 s
    private final Handler ticks = new Handler(Looper.getMainLooper());
    private final PowerManager power;
    private final File file;
    private int now;
    private long coolSince;

    Heat(Activity a) {
        power = a.getSystemService(PowerManager.class);
        file = new File(Work.game(new ContainerManager(a).getContainers().get(0)), "phantom/fps.txt");
    }

    void start() {
        coolSince = 0;
        run();
    }

    void stop() { ticks.removeCallbacksAndMessages(null); }

    /** status: Android's own, 0 none, 1 light, 2 moderate, 3 severe. ms: a clock. */
    static int next(int now, int status, long ms, long[] coolSince) {
        int may = status >= 3 ? HOT : status == 2 ? WARM : FAST;
        if (now != 0 && may > now) {
            if (coolSince[0] == 0) coolSince[0] = Math.max(1, ms);
            if (ms - coolSince[0] < BACK) return now;
        }
        coolSince[0] = 0;
        return may;
    }

    @Override
    public void run() {
        long[] since = {coolSince};
        int want = next(now, Build.VERSION.SDK_INT >= 29 ? power.getCurrentThermalStatus() : 3, android.os.SystemClock.elapsedRealtime(), since);
        coolSince = since[0];
        if (want != now) {
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write((want + " " + want).getBytes());
                now = want;
            } catch (IOException e) {                       // the game keeps what it has
                Log.w(Work.TAG, "frames", e);
            }
        }
        ticks.postDelayed(this, EVERY);
    }
}
