package com.winhub.hernandez.xserver; public class XServer {
    public enum Lockable { WINDOW_MANAGER, PIXMAP_MANAGER, DRAWABLE_MANAGER, GRAPHIC_CONTEXT_MANAGER, INPUT_DEVICE, CURSOR_MANAGER, SHMSEGMENT_MANAGER, COLORMAP_MANAGER }
    public final android.util.SparseArray<com.winhub.hernandez.xserver.extensions.Extension> extensions = null;
    public final WindowManager windowManager = null; public final PixmapManager pixmapManager = null; public final DrawableManager drawableManager = null;
    public XLock lock(Lockable... l) { return null; }
}
