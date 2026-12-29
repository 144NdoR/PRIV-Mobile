package com.phantom.jjkpp;

import android.app.Activity;
import android.util.Log;
import android.util.SparseArray;
import com.winhub.hernandez.XServerDisplayActivity;
import com.winhub.hernandez.xconnector.XInputStream;
import com.winhub.hernandez.xconnector.XOutputStream;
import com.winhub.hernandez.xserver.Drawable;
import com.winhub.hernandez.xserver.Pixmap;
import com.winhub.hernandez.xserver.Window;
import com.winhub.hernandez.xserver.XClient;
import com.winhub.hernandez.xserver.XLock;
import com.winhub.hernandez.xserver.XServer;
import com.winhub.hernandez.xserver.errors.XRequestError;
import com.winhub.hernandez.xserver.extensions.DRI3Extension;
import com.winhub.hernandez.xserver.extensions.Extension;
import com.winhub.hernandez.xserver.extensions.PresentExtension;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * WinHub takes the game's picture buffers over from the game's process. Now and then the phone refuses one ("validateBufferSize failed", S22+,
 * 2026-12-29: one of 29); WinHub then goes on with an image of no size, and the whole app closes with an OutOfMemoryError "for 0 bytes". An X11 error
 * instead closes the game. So an empty picture takes the refused one's place, and whenever the game shows it, that one frame is left out.
 */
final class Buffers extends DRI3Extension {
    private final Set<Integer> refused;

    private Buffers(Set<Integer> refused) { this.refused = refused; }

    /** Before the game connects: right after WinHub's screen made its X server. */
    static void guard(Activity a) {
        try {
            Set<Integer> refused = ConcurrentHashMap.newKeySet();
            Frames frames = new Frames(refused);            // first: without it the other would only bring an empty picture on the screen
            SparseArray<Extension> all = ((XServerDisplayActivity) a).getXServer().extensions;
            for (int i = 0; i < all.size(); i++) {
                if (all.valueAt(i).getClass() == DRI3Extension.class) all.setValueAt(i, new Buffers(refused));
                else if (all.valueAt(i).getClass() == PresentExtension.class) all.setValueAt(i, frames);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {      // the game runs without it, as before
            Log.e(Work.TAG, "buffers", e);
        }
    }

    @Override
    public void handleRequest(XClient client, XInputStream in, XOutputStream out) throws IOException, XRequestError {
        if (client.getRequestData() != 7) {                 // PixmapFromBuffers
            super.handleRequest(client, in, out);
            return;
        }
        int start = in.getActivePosition(), id = in.readInt();
        in.skip(8);
        short width = in.readShort(), height = in.readShort();
        in.skip(32);
        byte depth = in.readByte();
        in.setActivePosition(start);
        refused.remove(id);
        try {
            super.handleRequest(client, in, out);
        } catch (OutOfMemoryError e) {
            Log.w(Work.TAG, "a picture buffer was refused, " + width + " x " + height + ": " + e.getMessage());
            client.skipRequest();                           // what is left of it
            try (XLock lock = client.xServer.lock(XServer.Lockable.WINDOW_MANAGER, XServer.Lockable.PIXMAP_MANAGER, XServer.Lockable.DRAWABLE_MANAGER)) {
                Drawable empty = client.xServer.drawableManager.createDrawable(id, width, height, depth);
                Pixmap pixmap = empty == null ? null : client.xServer.pixmapManager.createPixmap(empty);
                if (pixmap == null) return;
                client.registerAsOwnerOfResource(pixmap);
                refused.add(id);
            }
        }
    }

    /** Showing a picture: one that never came is reported as shown and free again, and the screen keeps the last one. */
    static final class Frames extends PresentExtension {
        private final Set<Integer> refused;
        private final Method complete, idle;

        Frames(Set<Integer> refused) throws ReflectiveOperationException {
            this.refused = refused;
            complete = PresentExtension.class.getDeclaredMethod("sendCompleteNotify", Window.class, int.class, Kind.class, Mode.class, long.class, long.class);
            idle = PresentExtension.class.getDeclaredMethod("sendIdleNotify", Window.class, Pixmap.class, int.class, int.class);
            complete.setAccessible(true);
            idle.setAccessible(true);
        }

        @Override
        public void handleRequest(XClient client, XInputStream in, XOutputStream out) throws IOException, XRequestError {
            if (refused.isEmpty() || client.getRequestData() != 1) {                // PresentPixmap
                super.handleRequest(client, in, out);
                return;
            }
            int start = in.getActivePosition(), window = in.readInt(), id = in.readInt(), serial = in.readInt();
            in.skip(20);
            int fence = in.readInt();
            in.setActivePosition(start);
            if (!refused.contains(id)) {
                super.handleRequest(client, in, out);
                return;
            }
            client.skipRequest();
            try (XLock lock = client.xServer.lock(XServer.Lockable.WINDOW_MANAGER, XServer.Lockable.PIXMAP_MANAGER)) {
                Window w = client.xServer.windowManager.getWindow(window);
                Pixmap p = client.xServer.pixmapManager.getPixmap(id);
                if (w == null || p == null) return;
                long now = System.nanoTime() / 1000;
                complete.invoke(this, w, serial, Kind.PIXMAP, Mode.COPY, now, now * 60 / 1_000_000);
                idle.invoke(this, w, p, serial, fence);
            } catch (ReflectiveOperationException e) {
                Log.e(Work.TAG, "frames", e);
            }
        }
    }
}
