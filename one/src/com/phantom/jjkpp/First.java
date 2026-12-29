package com.phantom.jjkpp;

import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.util.Log;
import java.lang.reflect.Field;

/**
 * Provides nothing, only sets Keyboard to work: Android makes providers before the app's own start-up code, and two things of WinHub's must not run in here:
 * its update notice (it would lead players to another app) and WinhubPing, which loads ten dummy files of WinHub's releases at every opening.
 */
public final class First extends ContentProvider {
    @Override
    public boolean onCreate() {
        getContext().getSharedPreferences(getContext().getPackageName() + "_preferences", Context.MODE_PRIVATE).edit().putBoolean("update_notify_enabled", false)
            .putBoolean("smart_default_touch_optout", true).commit();       // no gamepad drawn over a game that is played by touch
        if (getContext().getApplicationContext() instanceof Application) ((Application) getContext().getApplicationContext()).registerActivityLifecycleCallbacks(new Keyboard());
        already("com.winhub.hernandez.core.WinhubPing", "running");
        already("com.winhub.hernandez.core.ComposeNotifier", "shownThisSession");
        return true;
    }

    private static void already(String type, String flag) {
        try {
            Field f = Class.forName(type).getDeclaredField(flag);
            f.setAccessible(true);
            f.setBoolean(null, true);
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.e(Work.TAG, type, e);
        }
    }

    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
