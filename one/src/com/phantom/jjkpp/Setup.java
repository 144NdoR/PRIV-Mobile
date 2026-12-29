package com.phantom.jjkpp;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.core.content.FileProvider;
import com.winhub.hernandez.container.Container;
import com.winhub.hernandez.container.ContainerManager;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Locale;

/** What opens with the app: the download the first time, the game every time after. */
public final class Setup extends Activity {
    private static final int BACK = 0xFF120B1C, TEXT = 0xFFF3ECFF, DIM = 0xFFB3A5C9, ACCENT = 0xFF9D4DFF;
    private static final String FIRST = "The first start takes a few minutes and the screen can stay black for a while. When the terms of use appear, tap \"Agree to all and Start\".";
    private final Handler ticks = new Handler();
    private TextView title, detail, other, report;
    private ProgressBar bar;
    private Button button;
    private EditText name;
    private long total, lastDone, lastTime;
    private double speed;
    private volatile Gpu gpu;                               // read beside the screen: it takes a moment
    private boolean busy;

    @Override
    protected void onCreate(Bundle state) {
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        super.onCreate(state);
        SharedPreferences prefs = Work.prefs(this);
        boolean back = Work.ready(this) && prefs.getBoolean("playing", false);          // WinHub opens the app again when the game was closed; an update goes on by itself
        prefs.edit().putBoolean("playing", false).commit();
        if (Work.ready(this) && !Work.running && !back && play()) return;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        setContentView(view());
        try {
            total = Work.PARTS + Work.lists(this, new File(getFilesDir(), "none")).total();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        new Thread(() -> {
            gpu = Gpu.of(this);
            runOnUiThread(this::show);
        }).start();
        // A new version of the app, or something is gone: what is there stays, so this takes a moment only
        if (prefs.contains("ready") && !Work.running && !back) begin();
        else show();
    }

    /** False when something of it is gone: then the setup looks after it. */
    private boolean play() {
        try {
            Container c = new ContainerManager(this).getContainers().get(0);
            File desktop = Work.desktop(c);
            if (!desktop.isFile() || !new File(c.getRootDir(), ".wine/drive_c/" + Work.GAME + "/jujutsuphanpara.exe").isFile()) return false;
            Work.name(this, new File(c.getRootDir(), ".wine/drive_c/" + Work.GAME));
            Work.prefs(this).edit().putBoolean("playing", true).commit();
            startActivity(new Intent().setClassName(this, "com.winhub.hernandez.XServerDisplayActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra("container_id", c.id).putExtra("shortcut_path", desktop.getPath()).putExtra("shortcut_name", "JJKPP").putExtra("disableXinput", "0"));
            finish();
            return true;
        } catch (RuntimeException e) {
            Log.e(Work.TAG, "play", e);
            return false;
        }
    }

    // ---- the screen --------------------------------------------------------------------------
    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView text(float size, int colour, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(size);
        t.setTextColor(colour);
        t.setGravity(Gravity.CENTER);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private static GradientDrawable round(int colour, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(colour);
        d.setCornerRadius(radius);
        return d;
    }

    private void add(LinearLayout to, View v, int width, int height, int above) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(width, height);
        p.topMargin = dp(above);
        to.addView(v, p);
    }

    private View view() {
        getWindow().setStatusBarColor(BACK);
        getWindow().setNavigationBarColor(BACK);
        LinearLayout all = new LinearLayout(this);
        all.setOrientation(LinearLayout.VERTICAL);
        all.setGravity(Gravity.CENTER);
        all.setBackgroundColor(BACK);
        all.setPadding(dp(28), dp(16), dp(28), dp(16));
        ImageView icon = new ImageView(this);
        try {
            icon.setImageBitmap(BitmapFactory.decodeStream(getAssets().open("jjkpp/icon.png")));
        } catch (IOException e) {
            icon.setVisibility(View.GONE);
        }
        icon.setBackground(round(BACK, dp(22)));
        icon.setClipToOutline(true);
        add(all, icon, dp(96), dp(96), 0);
        title = text(22, TEXT, true);
        add(all, title, -1, -2, 18);
        detail = text(15, DIM, false);
        add(all, detail, -1, -2, 8);
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        LayerDrawable look = new LayerDrawable(new Drawable[] {round(0xFF2B1D3F, dp(5)), new ClipDrawable(round(ACCENT, dp(5)), Gravity.LEFT, ClipDrawable.HORIZONTAL)});
        look.setId(0, android.R.id.background);
        look.setId(1, android.R.id.progress);
        bar.setProgressDrawable(look);
        add(all, bar, Math.min(dp(420), getResources().getDisplayMetrics().widthPixels - dp(56)), dp(10), 22);
        name = new EditText(this);                          // typed here, where a keyboard opens
        name.setHint("Your name in the game");
        name.setText(Work.prefs(this).getString("name", ""));
        name.setFilters(new InputFilter[] {new InputFilter.LengthFilter(12)});
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        name.setSingleLine(true);
        name.setGravity(Gravity.CENTER);
        name.setTextSize(17);
        name.setTextColor(TEXT);
        name.setHintTextColor(DIM);
        name.setBackground(round(0xFF2B1D3F, dp(12)));
        name.setPadding(dp(16), 0, dp(16), 0);
        name.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { Work.prefs(Setup.this).edit().putString("name", s.toString()).apply(); }
        });
        add(all, name, dp(260), dp(48), 20);
        button = new Button(this);
        button.setAllCaps(false);
        button.setTextSize(17);
        button.setTextColor(Color.WHITE);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setBackground(round(ACCENT, dp(26)));
        button.setPadding(dp(34), 0, dp(34), 0);
        button.setStateListAnimator(null);
        button.setOnClickListener(v -> tap());
        add(all, button, -2, dp(52), 26);
        other = link(v -> other());
        add(all, other, -2, dp(44), 14);
        report = link(v -> report());
        report.setText("Something wrong? Send a report");
        add(all, report, -2, dp(44), 0);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BACK);
        scroll.setFillViewport(true);
        scroll.addView(all);
        return scroll;
    }

    private TextView link(View.OnClickListener tap) {
        TextView t = text(14, ACCENT, false);
        t.setPadding(dp(12), 0, dp(12), 0);
        t.setOnClickListener(tap);
        return t;
    }

    /** The next way to draw the game, for a black or wrong picture. Only the shortcut is written anew. */
    private void other() {
        if (busy || gpu == null) return;
        try {
            Container c = new ContainerManager(this).getContainers().get(0);
            List<String> ways = gpu.ways();
            Work.prefs(this).edit().putString("graphics", ways.get((ways.indexOf(Work.way(this, c)) + 1) % ways.size())).commit();
            Work.shortcut(this, c);
            show();
            detail.setText("The next start uses other graphics. Tap Play to try it.");
        } catch (IOException | RuntimeException e) {
            Log.e(Work.TAG, "other", e);
        }
    }

    /** The player chooses where it goes. */
    private void report() {
        if (busy) return;
        busy = true;
        report.setText("Collecting…");
        new Thread(() -> {
            Uri file = null;
            try {
                file = FileProvider.getUriForFile(this, getPackageName() + ".tileprovider", Work.report(this));
            } catch (Throwable e) {
                Log.e(Work.TAG, "report", e);
            }
            final Uri made = file;
            runOnUiThread(() -> {
                busy = false;
                report.setText(made == null ? "The report could not be made" : "Something wrong? Send a report");
                if (made == null || isFinishing()) return;
                Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, made).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                send.setClipData(ClipData.newRawUri("", made));
                startActivity(Intent.createChooser(send, "Report: phone model, logs, your name in the game"));
            });
        }).start();
    }

    private void begin() {
        Work.failed = null;
        Work.running = true;                                // it is, from here on: the service follows
        speed = lastTime = 0;
        Work.prefs(this).edit().putBoolean("started", true).commit();
        startForegroundService(new Intent(this, Work.class));
        show();
    }

    private void tap() {
        if (Work.running) {
            Work.halt();
            show();
        } else if (Work.ready(this)) {
            if (play()) return;
            Work.prefs(this).edit().remove("ready").commit();
            begin();
        } else {
            begin();
        }
    }

    static String size(long bytes) { return bytes >= 950_000_000 ? String.format(Locale.US, "%.1f GB", bytes / 1e9) : Math.max(1, bytes / 1_000_000) + " MB"; }

    private String left(long bytes) {
        long now = SystemClock.elapsedRealtime(), done = Work.done();
        if (lastTime == 0 || done < lastDone) {
            lastTime = now;
            lastDone = done;
        } else if (now - lastTime >= 2000) {
            double v = (done - lastDone) * 1000.0 / (now - lastTime);
            if (v < 60_000_000) speed = speed == 0 ? v : speed * 0.8 + v * 0.2;         // more: files that were there already
            lastTime = now;
            lastDone = done;
        }
        if (speed < 20_000) return "";
        long minutes = Math.round(bytes / speed / 60);
        return "\n" + String.format(Locale.US, "%.1f MB/s", speed / 1e6) + "  ·  " + (minutes < 1 ? "almost done" : "about " + minutes + " min left");
    }

    private void show() {
        ticks.removeCallbacksAndMessages(null);
        if (isFinishing() || title == null) return;
        long done = Work.done();
        boolean ready = Work.ready(this), started = Work.prefs(this).getBoolean("started", false);
        bar.setVisibility(ready || !Work.running && !started ? View.GONE : View.VISIBLE);
        bar.setProgress((int) (done * 1000 / total));
        name.setVisibility(ready || Work.prefs(this).contains("ready") ? View.GONE : View.VISIBLE);
        report.setVisibility(Work.running ? View.GONE : View.VISIBLE);
        other.setVisibility(ready && !Work.running && gpu != null ? View.VISIBLE : View.GONE);
        button.setVisibility(View.VISIBLE);
        if (Work.running) {
            boolean checking = Work.checking(), loading = !checking && (Work.step.startsWith("Down") || Work.step.startsWith("Load"));
            title.setText(checking ? "Checking the files" : Work.step);
            detail.setText(loading ? size(done) + " of " + size(total) + left(total - done) : checking ? "This takes a few seconds" : "This takes a minute or two");
            if (loading) detail.append("\n\n" + FIRST);
            button.setText("Pause");
            ticks.postDelayed(this::show, 500);
        } else if (ready) {
            String why = null;
            try {
                Container c = new ContainerManager(this).getContainers().get(0);
                why = Work.why(c);
                if (gpu != null) other.setText("Black or wrong picture? Try other graphics (" + (gpu.ways().indexOf(Work.way(this, c)) + 1) + " of " + gpu.ways().size() + ")");
            } catch (RuntimeException e) {
                Log.e(Work.TAG, "why", e);
            }
            title.setText(why == null ? "Ready" : "The game could not start");
            detail.setText(why == null ? FIRST : why);
            button.setText("Play");
            if (Work.failed == null && started && !name.hasFocus()) {               // just finished while he was watching
                Work.prefs(this).edit().remove("started").commit();
                play();
            }
        } else if (Work.missing > 0) {
            title.setText("Not enough free space");
            detail.setText("Free up " + size(Work.missing) + " more, then go on. Nothing that was loaded is lost.");
            button.setText("Try again");
        } else if (Work.failed != null && !Work.failed.isEmpty()) {
            title.setText("The download stopped");
            detail.setText(Work.failed + "\nIt goes on where it stopped.");
            button.setText("Try again");
        } else if (started) {
            title.setText("Paused");
            detail.setText("It goes on where it stopped.");
            button.setText("Continue");
        } else if (gpu != null && gpu.cannot(this)) {
            title.setText("This phone can't run the game");
            detail.setText("Its graphics chip is too old: " + gpu.name + ", Vulkan " + gpu.version);
            button.setVisibility(View.GONE);
            name.setVisibility(View.GONE);
        } else {
            title.setText("One download, then you can play");
            detail.setText(size(total) + " to download. It takes " + Work.SPACE / 1_000_000_000 + " GB on your phone."
                + (gpu != null && !gpu.turnip() ? "\nIt is only tested on Snapdragon phones. On yours (" + gpu.name + ") it may not work." : "") + (getSystemService(ConnectivityManager.class).isActiveNetworkMetered() ? "\nYou are on mobile data: better use Wi-Fi" : ""));
            button.setText("Download");
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (title != null) show();
    }

    @Override
    protected void onPause() {
        super.onPause();
        ticks.removeCallbacksAndMessages(null);
    }
}
