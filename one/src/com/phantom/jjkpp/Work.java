package com.phantom.jjkpp;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.WindowManager;
import com.winhub.hernandez.container.Container;
import com.winhub.hernandez.container.ContainerManager;
import com.winhub.hernandez.contents.AdrenotoolsManager;
import com.winhub.hernandez.contents.ContentProfile;
import com.winhub.hernandez.contents.ContentsManager;
import com.winhub.hernandez.core.AutoDefaults;
import com.winhub.hernandez.core.Callback;
import com.winhub.hernandez.core.DriverUpdateChecker;
import com.winhub.hernandez.core.FileUtils;
import com.winhub.hernandez.core.TarCompressorUtils;
import com.winhub.hernandez.ui.screens.ContainerDetailViewModel;
import com.winhub.hernandez.xenvironment.ImageFs;
import com.winhub.hernandez.xenvironment.ImageFsInstaller;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.json.JSONObject;

/** Everything between the first tap and the game: WinHub's own files and parts, a container for the game, the private server, the game. In the background. */
public final class Work extends Service {
    static final String TAG = "JJKPP";
    static final long PARTS = 141_000_000;                  // about: what WinHub loads for itself at its first start
    // The same parts WinHub 2.0 installs (SplashViewModel.FIRST_RUN_CONTENTS)
    private static final String BANNER = "https://github.com/The412Banner/";
    private static final String[] COMPONENTS = {
        BANNER + "winlator-contents/releases/download/bionic-layers-20261030-v16/GE-proton-11.0-9-arm64ec.wcp",
        BANNER + "Nightlies/releases/download/Dxvk-gplasync/dxvk-gplasync-2.4.1-1.wcp",
        BANNER + "Nightlies/releases/download/FexCore/FEXCore-2611.1-PPA-unix.wcp",
        BANNER + "Nightlies/releases/download/VKD3D-PROTON-ARM/vkd3d-proton-arm64ec-3.0.1.wcp"};
    static final String GAME = "JJKPP";                     // its folder on drive C

    // What the screen shows
    static volatile boolean running;                        // set by the screen already as it asks for the work
    private static volatile boolean busy;
    static volatile String step = "Setting up", failed;
    static volatile long missing;                           // bytes of space
    private static volatile Fetch fetch;
    private static volatile long parts;
    private static volatile boolean stop;

    static boolean checking() { Fetch f = fetch; return f != null && !f.loading() && step.startsWith("Down"); }

    static long done() { return Math.min(parts, PARTS) + (fetch == null ? 0 : fetch.done()); }

    static Fetch lists(Context c, File game) throws IOException { return new Fetch(game, c.getAssets().open("jjkpp/needed.gz"), c.getAssets().open("jjkpp/client.gz")); }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("jjkpp", MODE_PRIVATE); }

    static boolean ready(Context c) { return prefs(c).getString("ready", "").equals(version(c)); }

    /** Our part's version: a new app brings a new server, which is unpacked over the old one. */
    static String version(Context c) {
        try {
            return "" + c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return "?";
        }
    }

    static void halt() {
        stop = true;
        Fetch f = fetch;
        if (f != null) f.stop();
    }

    @Override
    public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int id) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("setup", "Setup", NotificationManager.IMPORTANCE_LOW));
        startForeground(77, new Notification.Builder(this, "setup").setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("JJKPP is getting ready")
            .setContentText("Downloading the game").setOngoing(true).setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, Setup.class), PendingIntent.FLAG_IMMUTABLE)).build());
        if (busy) return START_NOT_STICKY;
        running = busy = true;
        failed = null;
        stop = false;
        missing = 0;
        fetch = null;
        parts = 0;
        final PowerManager.WakeLock awake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jjkpp:setup");
        final WifiManager.WifiLock wifi = ((WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE)).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "jjkpp:setup");
        awake.acquire(6 * 3600_000L);
        wifi.acquire();
        new Thread(() -> {
            try {
                all();
                prefs(this).edit().putString("ready", version(this)).commit();
            } catch (Throwable e) {
                if (stop) Log.i(TAG, "paused");
                else Log.e(TAG, step, e);
                missing = e instanceof Fetch.Stop ? ((Fetch.Stop) e).missing : 0;
                failed = stop ? "" : e.getMessage() == null ? e.toString() : e.getMessage();
            }
            running = busy = false;
            wifi.release();
            awake.release();
            stopForeground(true);
            stopSelf();
        }).start();
        return START_NOT_STICKY;
    }

    private void all() throws Exception {
        step = "Unpacking the system files";
        system();
        step = "Loading what runs the game";
        components();
        step = "Setting up";
        Container container = container();
        File game = new File(container.getRootDir(), ".wine/drive_c/" + GAME);
        server(game);
        step = "Downloading the game";
        fetch = lists(this, game);
        if (stop) throw new Fetch.Stop("Stopped", 0);
        for (int n = 0; ; n++) {
            try {
                fetch.run();
                break;
            } catch (Fetch.Stop e) {
                throw e;
            } catch (IOException e) {                       // the connection was gone for longer: a few minutes' patience
                Log.w(TAG, "again", e);
                if (n == 10 || stop) throw e;
                step = "Waiting for the connection";
                Thread.sleep(15_000);
                step = "Downloading the game";
            }
        }
        step = "Finishing";
        shortcut(container);
    }

    /** WinHub's ImageFsInstaller.installFromAssetsWithCallback, which only its own screen can call. */
    private void system() throws Exception {
        ImageFs fs = ImageFs.find(this);
        if (!fs.isValid() || fs.getVersion() < ImageFsInstaller.LATEST_VERSION) {
            File root = fs.getRootDir();
            root.mkdirs();
            if (!TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "imagefs.tar.zst", root)) throw new IOException("The system files could not be unpacked");
            AdrenotoolsManager drivers = new AdrenotoolsManager(this);
            for (String driver : getResources().getStringArray(getResources().getIdentifier("wrapper_graphics_driver_version_entries", "array", getPackageName()))) drivers.extractDriverFromResources(driver);
            fs.createImgVersionFile(ImageFsInstaller.LATEST_VERSION);
            FileUtils.symlink("libSDL2-2.0.so", new File(fs.getLibDir(), "libSDL2-2.0.so.0").getAbsolutePath());
        }
        ImageFsInstaller.stageBundledComponents(this, fs);
        getSharedPreferences(getPackageName() + "_preferences", MODE_PRIVATE).edit()
            .putBoolean("first_run_setup_done", true).putBoolean("move_cursor_to_touchpoint", true).commit();
        getSharedPreferences("save_manager_prefs", MODE_PRIVATE).edit().putBoolean("auto_backup_custom_on_exit", false).commit();
    }

    private void components() throws Exception {
        SharedPreferences had = prefs(this);
        List<String> urls = new ArrayList<>(java.util.Arrays.asList(COMPONENTS));
        String driver = DriverUpdateChecker.INSTANCE.firstRunUrl(this);
        if (driver != null) urls.add(driver);
        for (String url : urls) {
            if (had.getBoolean(url, false)) continue;
            File file = new File(getCacheDir(), "part.bin");
            load(url, file);
            if (url.equals(driver)) {
                String name = new AdrenotoolsManager(this).installDriver(Uri.fromFile(file));
                if (name == null || name.isEmpty()) throw new IOException("The graphics driver could not be installed");
            } else {
                install(file);
            }
            file.delete();
            had.edit().putBoolean(url, true).commit();
        }
        parts = PARTS;
    }

    private void load(String url, File to) throws IOException {
        IOException last = null;
        for (int n = 0; n < 5; n++) {
            long before = parts;
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(15_000);
                c.setReadTimeout(20_000);
                if (c.getResponseCode() != 200) throw new IOException("The server answered " + c.getResponseCode());
                long size = c.getContentLengthLong(), got = 0;
                try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(to)) {
                    byte[] b = new byte[1 << 16];
                    int k;
                    while ((k = in.read(b)) >= 0) {
                        if (stop) throw new Fetch.Stop("Stopped", 0);
                        out.write(b, 0, k);
                        got += k;
                        parts += k;
                    }
                }
                if (size >= 0 && got != size) throw new IOException("The connection ended early");
                return;
            } catch (Fetch.Stop e) {
                throw e;
            } catch (IOException e) {
                parts = before;
                last = e;
                try {
                    Thread.sleep(2000L << n);
                } catch (InterruptedException i) {
                    throw e;
                }
            }
        }
        throw last;
    }

    private void install(File file) throws IOException {
        final ContentsManager contents = new ContentsManager(this);
        final Object[] end = new Object[1];
        contents.extraContentFile(Uri.fromFile(file), new ContentsManager.OnInstallFinishedCallback() {
            private boolean unpacked;

            @Override
            public void onFailed(ContentsManager.InstallFailedReason why, Exception e) {
                end[0] = why == ContentsManager.InstallFailedReason.ERROR_EXIST ? "there" : why;
            }

            @Override
            public void onSucceed(ContentProfile profile) {
                if (unpacked) {
                    end[0] = "there";
                } else {
                    unpacked = true;
                    contents.finishInstallContent(profile, this);
                }
            }
        });
        contents.syncContents();
        if (!"there".equals(end[0])) throw new IOException("A part could not be installed: " + end[0]);
    }

    /** The display as the game sees it: 720 lines high, as wide as this screen's shape asks for. */
    static int[] size(Context c) {
        DisplayMetrics m = new DisplayMetrics();
        ((WindowManager) c.getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(m);
        int wide = Math.max(m.widthPixels, m.heightPixels), high = Math.min(m.widthPixels, m.heightPixels);
        return new int[] {Math.max(960, Math.round(720f * wide / high / 8) * 8), 720};
    }

    private Container container() throws Exception {
        final ContainerManager manager = new ContainerManager(this);
        if (!manager.getContainers().isEmpty()) return manager.getContainers().get(0);
        final ContentsManager contents = new ContentsManager(this);
        contents.syncContents();
        List<String> wines = new ArrayList<>();
        for (ContentProfile p : contents.getProfiles(ContentProfile.ContentType.CONTENT_TYPE_PROTON)) wines.add(ContentsManager.getEntryName(p));
        String wine = AutoDefaults.INSTANCE.wine(this, wines);
        if (wine == null && !wines.isEmpty()) wine = wines.get(0);
        if (wine == null) throw new IOException("Proton is missing");
        final JSONObject data = ContainerDetailViewModel.Companion.buildFreshCreateData(this, "JJKPP", wine, true);
        if (data == null) throw new IOException("WinHub gave no settings");
        int[] size = size(this);
        data.put("screenSize", size[0] + "x" + size[1]);
        data.put("dxwrapperConfig", data.optString("dxwrapperConfig").replaceAll("framerate=\\d+", "framerate=30"));     // more only heats the phone
        final Container[] made = new Container[1];
        final CountDownLatch wait = new CountDownLatch(1);
        new Handler(Looper.getMainLooper()).post(() -> manager.createContainerAsync(data, contents, new Callback<Container>() {
            @Override
            public void call(Container c) {
                made[0] = c;
                wait.countDown();
            }
        }));
        wait.await();
        if (made[0] == null) throw new IOException("The container could not be made");
        return made[0];
    }

    /** The launcher, the private server and its data beside the game. The player's account in there stays as it is. */
    private void server(File game) throws IOException {
        File[] old = new File(game, "phantom/app").listFiles();      // code of an older version must not stay beside the new one
        if (old != null) for (File f : old) if (!f.getName().equals("private-server")) FileUtils.delete(f);
        byte[] b = new byte[1 << 16];
        try (ZipInputStream zip = new ZipInputStream(new java.io.BufferedInputStream(getAssets().open("jjkpp/phantom.zip"), 1 << 16))) {
            for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                if (stop) throw new Fetch.Stop("Stopped", 0);
                File to = new File(game, e.getName());
                if (!to.getCanonicalPath().startsWith(game.getCanonicalPath() + File.separator)) throw new IOException(e.getName());
                to.getParentFile().mkdirs();
                try (FileOutputStream out = new FileOutputStream(to)) {
                    for (int k; (k = zip.read(b)) >= 0; ) out.write(b, 0, k);
                }
            }
        }
    }

    static File desktop(Container c) { return new File(c.getDesktopDir(), GAME + ".desktop"); }

    /** For the private server: the name of a new account (phone_session.py). */
    static void name(Context c, File game) {
        String name = prefs(c).getString("name", "").trim();
        try (FileOutputStream out = new FileOutputStream(new File(game, "phantom/name.txt"))) {
            out.write((name.isEmpty() ? "Player" : name).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            Log.e(TAG, "name", e);                          // the game asks for it, then
        }
    }

    private void shortcut(Container c) throws IOException {
        int[] size = size(this);
        String s = "\\\\\\\\";                                // WinHub unescapes the line twice
        desktop(c).getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(desktop(c))) {
            out.write(("[Desktop Entry]\nName=" + GAME + "\nExec=wine C:" + s + GAME + s + "jujutsuphanpara.exe\nIcon=" + GAME + "\nType=Application\nStartupWMClass=explorer\n\n[Extra Data]\n"
                + "storeSource=custom\ndisplayBackend=x11\nstartPrograms=0>C:\\" + GAME + "\\phantom.exe\n"
                + "execArgs=-popupwindow -screen-width " + (size[0] - 2) + " -screen-height " + size[1] + "\n").getBytes(StandardCharsets.UTF_8));
        }
    }
}
