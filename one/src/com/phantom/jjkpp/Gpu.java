package com.phantom.jjkpp;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import com.winhub.hernandez.core.GPUInformation;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What this phone's own graphics driver says of itself, and the ways to draw the game that suit it. The game knows Direct3D 11 only, which DXVK
 * turns into Vulkan. WinHub's own choice (DXVK 2.4.1, on Snapdragon with the Turnip driver) is what the S22+ was tested with; WinHub itself
 * names DXVK 1.10.3 for Mali chips (GameDoctor, DefaultVersion).
 */
final class Gpu {
    static final String OWN = "own", OLD = "1.10.3", SAREK = "1.11.1-sarek", LEEGAO = "leegao", EGL = "egl";
    private static Gpu known;
    final String name, version;
    final int adreno, minor;                                // adreno: 0 = another make; minor: of 1.x, -1 = not readable
    final List<String> can;

    Gpu(String name, String version, String... can) {
        this.name = name == null || name.isEmpty() ? "Unknown" : name;
        this.version = version == null || version.isEmpty() ? "Unknown" : version;
        this.can = can == null ? Arrays.<String>asList() : Arrays.asList(can);
        Matcher m = Pattern.compile("adreno[^0-9]*(\\d{3})", Pattern.CASE_INSENSITIVE).matcher(this.name);
        adreno = m.find() ? Integer.parseInt(m.group(1)) : 0;
        Matcher v = Pattern.compile("^1\\.(\\d+)").matcher(this.version);
        minor = v.find() ? Integer.parseInt(v.group(1)) : -1;
    }

    /** WinHub's native look at the driver keeps its state in globals: never two at a time. A driver that crashes under it is not asked again. */
    static synchronized Gpu of(Context c) {
        if (known != null) return known;
        SharedPreferences prefs = Work.prefs(c);
        if (prefs.getBoolean("asking", false)) return known = new Gpu(null, null);
        prefs.edit().putBoolean("asking", true).commit();
        try {
            known = new Gpu(GPUInformation.getRenderer(null, c), GPUInformation.getVulkanVersion(null, c), GPUInformation.enumerateExtensions(null, c));
        } catch (Throwable e) {
            android.util.Log.e(Work.TAG, "gpu", e);
            known = new Gpu(null, null);
        }
        prefs.edit().remove("asking").commit();
        return known;
    }

    boolean read() { return minor >= 0; }

    /** The Turnip driver begins at Adreno 600. */
    boolean turnip() { return adreno >= 600; }

    /** Only what is certain: the driver was read and is Vulkan 1.0, or the phone itself lists no Vulkan 1.1. */
    boolean cannot(Context c) {
        return !turnip() && (read() ? minor < 1 : !c.getPackageManager().hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, 0x401000));
    }

    /** The ways worth trying here, the likeliest first. */
    List<String> ways() { return turnip() ? Arrays.asList(OWN, OLD, EGL) : Arrays.asList(OLD, LEEGAO, SAREK, OWN, EGL); }

    /** A way as lines for the shortcut's [Extra Data], which win over the container. dx, driver: the container's settings. */
    String extras(String way, String dx, String driver) {
        String base = way.equals(EGL) ? ways().get(0) : way;
        // only a lid: the game itself draws as many frames as Heat.java says
        String lines = "dxwrapperConfig=" + set(set(dx, ",", "version", base.equals(OWN) ? Work.DXVK : base.equals(SAREK) ? SAREK : OLD), ",", "framerate", "75") + "\n";
        if (!base.equals(OWN)) {
            if (adreno > 0) lines += "graphicsDriverConfig=" + set(driver, ";", "version", "System") + "\n";
            if (base.equals(LEEGAO)) lines += "graphicsDriver=wrapper-leegao\n";
        }
        return lines + (way.equals(EGL) || !shows() ? "renderer=egl\n" : "");
    }

    /** WinHub's Vulkan screen asks for these two without looking, and stays black where they are missing. */
    private boolean shows() {
        return can.isEmpty() || can.contains("VK_ANDROID_external_memory_android_hardware_buffer") && (can.contains("VK_EXT_filter_cubic") || !can.contains("VK_IMG_filter_cubic"));
    }

    static String set(String config, String by, String key, String value) {
        StringBuilder out = new StringBuilder();
        boolean had = false;
        for (String part : (config == null ? "" : config).split(by)) {
            if (part.isEmpty()) continue;
            if (part.startsWith(key + "=")) {
                part = key + "=" + value;
                had = true;
            }
            out.append(out.length() == 0 ? "" : by).append(part);
        }
        return had ? out.toString() : out + (out.length() == 0 ? "" : by) + key + "=" + value;
    }
}
