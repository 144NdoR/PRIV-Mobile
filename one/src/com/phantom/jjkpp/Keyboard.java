package com.phantom.jjkpp;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.os.FileObserver;
import android.util.Log;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import com.winhub.hernandez.container.ContainerManager;
import java.io.File;

/**
 * The phone's keyboard opens when a text field of the game is tapped, and closes when it is left. Windows games expect a real keyboard, so nothing did
 * that. Our launcher sees it inside the game and writes 1 or 0 into phantom/keyboard.txt (phantom.c); the letters then go WinHub's usual way.
 */
final class Keyboard implements Application.ActivityLifecycleCallbacks {
    private static final String GAME_SCREEN = "com.winhub.hernandez.XServerDisplayActivity";
    private FileObserver watch;
    private Heat heat;

    @Override
    public void onActivityResumed(Activity a) {
        if (!a.getClass().getName().equals(GAME_SCREEN) || watch != null) return;
        try {
            File folder = new File(Work.game(new ContainerManager(a).getContainers().get(0)), "phantom"), file = new File(folder, "keyboard.txt");
            if (!folder.isDirectory()) return;
            watch = new FileObserver(folder.getPath(), FileObserver.CLOSE_WRITE) {
                @Override
                public void onEvent(int event, String name) {
                    if (!"keyboard.txt".equals(name)) return;
                    String now = Work.tail(file, 8).trim();
                    if (!now.isEmpty()) a.runOnUiThread(() -> show(a, now.startsWith("1")));
                }
            };
            watch.startWatching();
            heat = new Heat(a);
            heat.start();
        } catch (RuntimeException e) {                      // the game is playable without: WinHub's side menu has a keyboard button
            Log.e(Work.TAG, "keyboard", e);
        }
    }

    @Override
    public void onActivityPaused(Activity a) {
        if (watch == null || !a.getClass().getName().equals(GAME_SCREEN)) return;
        watch.stopWatching();
        watch = null;
        if (heat != null) heat.stop();
        heat = null;
    }

    private static void show(Activity a, boolean wanted) {
        if (a.isFinishing()) return;
        InputMethodManager keys = (InputMethodManager) a.getSystemService(Context.INPUT_METHOD_SERVICE);
        android.view.View all = a.getWindow().getDecorView();
        if (Build.VERSION.SDK_INT >= 30) {                  // before that nobody can tell whether it is open
            WindowInsets in = all.getRootWindowInsets();
            if (in != null && in.isVisible(WindowInsets.Type.ime()) == wanted) return;
        }
        if (wanted) keys.toggleSoftInput(InputMethodManager.SHOW_FORCED, 0);            // as WinHub's own button does it
        else keys.hideSoftInputFromWindow(all.getWindowToken(), 0);
    }

    @Override public void onActivityCreated(Activity a, Bundle b) { }
    @Override public void onActivityStarted(Activity a) { if (a.getClass().getName().equals(GAME_SCREEN)) Buffers.guard(a); }      // its X server is there, the game is not yet
    @Override public void onActivityStopped(Activity a) { }
    @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
    @Override public void onActivityDestroyed(Activity a) { }
}
