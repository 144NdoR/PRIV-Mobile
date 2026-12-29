package com.phantom.jjkpp;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.RandomAccessFile;
import java.math.BigInteger;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.CRC32;
import java.util.zip.GZIPInputStream;
import org.tukaani.xz.LZMA2InputStream;
import org.tukaani.xz.X86Options;

/**
 * The first start's download: the untouched game and the files it needs, straight from the official servers (lists: needed.py).
 * Goes on where it stopped, however it stopped: what is there in its right size is not loaded again. No Android in here, so it runs on a PC too.
 */
public final class Fetch {
    /** Thrown for what trying again cannot cure. */
    public static final class Stop extends IOException {
        public final long missing;                          // bytes of space, or 0

        Stop(String why, long missing) {
            super(why);
            this.missing = missing;
        }
    }

    private static final class Item {
        String kind, name, md5, version;
        long size;
    }

    private static final class Block {
        String url;
        long at, size;
        int dictionary;
        boolean code;                                       // machine code, with its jumps rewritten to pack better
        final List<String[]> files = new ArrayList<>();     // {F or S (a newer package has it), name, size, crc}
    }

    private static final int THREADS = 8, TRIES = 6;
    private static final long TO_1970 = 62135596800L;

    private final File game;
    private final List<String> sites = new ArrayList<>();
    private final List<Item> items = new ArrayList<>();
    private final List<Block> blocks = new ArrayList<>();
    private final AtomicLong done = new AtomicLong();
    private long total;
    private volatile boolean stopped, loading;

    public Fetch(File game, InputStream needed, InputStream client) throws IOException {
        this.game = game;
        try (BufferedReader r = lines(needed)) {
            String line;
            while (!(line = r.readLine()).isEmpty()) sites.add(line);
            while ((line = r.readLine()) != null) {
                String[] p = line.split("\t");
                Item i = new Item();
                i.kind = p[0]; i.name = p[1]; i.md5 = p[2]; i.size = Long.parseLong(p[3]); i.version = p[4];
                items.add(i);
                total += i.size;
            }
        }
        try (BufferedReader r = lines(client)) {
            String line, url = null;
            while ((line = r.readLine()) != null) {
                String[] p = line.split("\t");
                if (p[0].equals("P")) {
                    url = p[1];
                } else if (p[0].equals("B")) {
                    Block b = new Block();
                    b.url = url; b.at = Long.parseLong(p[1]); b.size = Long.parseLong(p[2]);
                    b.dictionary = (int) Long.parseLong(p[3]); b.code = p[4].equals("1");
                    blocks.add(b);
                    total += b.size;
                } else {
                    blocks.get(blocks.size() - 1).files.add(p);
                }
            }
        }
    }

    private static BufferedReader lines(InputStream packed) throws IOException {
        return new BufferedReader(new InputStreamReader(new GZIPInputStream(packed), StandardCharsets.UTF_8));
    }

    public long total() { return total; }

    public long done() { return done.get(); }

    /** False while it only looks what is there. */
    public boolean loading() { return loading; }

    public void stop() { stopped = true; }

    /** Loads what is missing. Returns when all of it is there; an IOException means: later again. */
    public void run() throws IOException {
        done.set(0);
        if (!game.isDirectory() && !game.mkdirs()) throw new Stop("The folder for the game could not be made", 0);
        List<Block> open = new ArrayList<>();
        List<Item> missing = new ArrayList<>();
        long space = 200_000_000, largest = 0;              // some room for the game itself
        for (Block b : blocks) {
            if (whole(b)) {
                done.addAndGet(b.size);
                continue;
            }
            open.add(b);
            largest = Math.max(largest, b.size);
            for (String[] f : b.files) if (f[0].equals("F")) space += Long.parseLong(f[2]);
        }
        for (Item i : items) {
            if (new File(folder(i), i.md5).length() == i.size && i.size > 0 || i.size == 0 && new File(folder(i), i.md5).exists()) {
                done.addAndGet(i.size);
            } else {
                missing.add(i);
                space += i.size + 8192;
            }
        }
        if ((!open.isEmpty() || !missing.isEmpty()) && game.getUsableSpace() < space + largest) {
            throw new Stop("Not enough free space", space + largest - game.getUsableSpace());
        }
        loading = !open.isEmpty() || !missing.isEmpty();
        for (Block b : open) block(b);
        all(missing);
        if (done.get() != total) throw new IOException("Only " + done.get() + " of " + total);
    }

    // ---- the game's files --------------------------------------------------------------------
    private File folder(Item i) {
        String h = hex(md5().digest((i.kind + i.name).getBytes(StandardCharsets.UTF_8)));
        return new File(game, "octo/v1/1/" + h.charAt(31) + "/" + h);
    }

    private void all(final List<Item> missing) throws IOException {
        final AtomicInteger next = new AtomicInteger();
        final IOException[] failed = new IOException[1];
        Thread[] threads = new Thread[THREADS];
        for (int t = 0; t < THREADS; t++) {
            threads[t] = new Thread(new Runnable() {
                @Override
                public void run() {
                    int n;
                    while (failed[0] == null && !stopped && (n = next.getAndIncrement()) < missing.size()) {
                        try {
                            one(missing.get(n));
                        } catch (IOException e) {
                            failed[0] = e;
                        } catch (Throwable e) {             // out of memory, say: never taken for finished
                            failed[0] = new IOException(e);
                        }
                    }
                }
            });
            threads[t].start();
        }
        for (Thread t : threads) join(t);
        if (failed[0] != null) throw failed[0];
        check();
    }

    private void one(Item i) throws IOException {
        String path = "/" + i.version + (i.kind.equals("A") ? "-assetbundle/" : "-resources/") + i.md5;
        File to = folder(i), part = new File(to, i.md5 + ".new");
        to.mkdirs();
        IOException last = null;
        for (int n = 0; n < TRIES; n++) {
            long counted = 0;
            try (InputStream in = open(sites.get(n % sites.size()) + path, 0, -1); FileOutputStream out = new FileOutputStream(part)) {
                MessageDigest sum = md5();
                byte[] b = new byte[1 << 16];
                int k;
                while (counted < i.size && (k = in.read(b, 0, (int) Math.min(b.length, i.size - counted))) >= 0) {
                    check();
                    out.write(b, 0, k);
                    sum.update(b, 0, k);
                    counted += k;
                    done.addAndGet(k);
                }
                if (counted != i.size || !hex(sum.digest()).equals(i.md5)) throw new IOException("Damaged on the way: " + i.name);
            } catch (IOException e) {
                done.addAndGet(-counted);
                last = e;
                rest(n);
                continue;
            }
            // As the game writes them: the name, and when it was used, as .NET's local time
            write(new File(to, "hex.txt"), hex((i.kind + i.name).getBytes(StandardCharsets.UTF_8)).toUpperCase().getBytes(StandardCharsets.US_ASCII));
            long ticks = (System.currentTimeMillis() / 1000 + TO_1970) * 10_000_000L | 1L << 63;
            byte[] meta = new byte[8];
            for (int k = 0; k < 8; k++) meta[k] = (byte) (ticks >>> 8 * k);
            write(new File(to, ".meta"), meta);
            Files.move(part.toPath(), new File(to, i.md5).toPath(), StandardCopyOption.REPLACE_EXISTING);
            return;
        }
        part.delete();
        throw last;
    }

    // ---- the game itself ---------------------------------------------------------------------
    private File file(String name) throws IOException {
        File f = new File(game, name);
        if (!f.getCanonicalPath().startsWith(game.getCanonicalPath() + File.separator)) throw new Stop("A strange name in the package", 0);
        return f;
    }

    /** Its files are only put in place together, when all their check sums were right. */
    private File mark(Block b) { return new File(game, "octo/have-" + b.url.substring(b.url.lastIndexOf('/') + 1) + "-" + b.at); }

    private boolean whole(Block b) throws IOException {
        if (!mark(b).exists()) return false;
        for (String[] f : b.files) {
            if (f[0].equals("F") && !file(f[1]).exists()) return false;
        }
        return true;
    }

    private void block(Block b) throws IOException {
        File packed = new File(game, "octo/part-" + b.at + "-" + b.size);
        packed.getParentFile().mkdirs();
        done.addAndGet(packed.length());
        IOException last = null;
        for (int n = 0; packed.length() < b.size; ) {
            check();
            long had = packed.length();
            try (InputStream in = open(b.url, b.at + had, b.at + b.size - 1); RandomAccessFile out = new RandomAccessFile(packed, "rw")) {
                out.seek(had);
                byte[] buffer = new byte[1 << 16];
                int k;
                while (had < b.size && (k = in.read(buffer, 0, (int) Math.min(buffer.length, b.size - had))) >= 0) {
                    check();
                    out.write(buffer, 0, k);
                    had += k;
                    n = 0;
                    done.addAndGet(k);
                }
                if (had < b.size) throw new EOFException("The connection ended early");
            } catch (IOException e) {
                last = e;
                rest(n);
                if (++n >= TRIES) throw last;
            }
        }
        try (InputStream raw = new java.io.BufferedInputStream(new FileInputStream(packed), 1 << 16);
             InputStream plain = b.code ? new X86Options().getInputStream(new LZMA2InputStream(raw, b.dictionary)) : new LZMA2InputStream(raw, b.dictionary)) {
            byte[] buffer = new byte[1 << 16];
            for (String[] f : b.files) {
                boolean keep = f[0].equals("F");
                File to = new File(file(f[1]).getPath() + ".new");
                if (keep) to.getParentFile().mkdirs();
                CRC32 sum = new CRC32();
                try (FileOutputStream out = keep ? new FileOutputStream(to) : null) {
                    for (long left = Long.parseLong(f[2]); left > 0; ) {
                        check();
                        int k = plain.read(buffer, 0, (int) Math.min(buffer.length, left));
                        if (k < 0) throw new IOException("The package ends early");
                        if (keep) out.write(buffer, 0, k);
                        sum.update(buffer, 0, k);
                        left -= k;
                    }
                }
                if (sum.getValue() != Long.parseLong(f[3], 16)) throw new IOException("Damaged on the way: " + f[1]);
            }
        } catch (IOException e) {
            if (!stopped) {                                 // damaged: the whole block again
                done.addAndGet(-packed.length());
                packed.delete();
            }
            throw e;
        }
        for (String[] f : b.files) {
            if (!f[0].equals("F")) continue;
            File to = file(f[1]), from = new File(to.getPath() + ".new");
            if (f[1].endsWith("/boot.config")) lighter(from);
            Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        write(mark(b), new byte[0]);
        packed.delete();
    }

    /** Without this line the game clears its memory in one go instead of bit by bit, and needs less of it (as in the PC app's optimized mode). */
    private static void lighter(File config) throws IOException {
        String text = new String(Files.readAllBytes(config.toPath()), StandardCharsets.UTF_8);
        write(config, text.replaceAll("(?m)^gc-max-time-slice=.*\\R?", "").getBytes(StandardCharsets.UTF_8));
    }

    // ---- small things ------------------------------------------------------------------------
    private InputStream open(String url, long from, long to) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15_000);
        c.setReadTimeout(20_000);
        c.setRequestProperty("Accept-Encoding", "identity");
        if (to >= 0) c.setRequestProperty("Range", "bytes=" + from + "-" + to);
        int status = c.getResponseCode();
        if (status != (to >= 0 ? 206 : 200)) {
            InputStream e = c.getErrorStream();
            if (e != null) e.close();
            throw new IOException("The server answered " + status);
        }
        return c.getInputStream();
    }

    private void check() throws IOException {
        if (stopped) throw new Stop("Stopped", 0);
    }

    private void rest(int n) throws IOException {
        for (int k = 0; k < 5 << Math.min(n, 5); k++) {     // half a second, then longer
            check();
            sleep(100);
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void join(Thread t) {
        while (t.isAlive()) {
            try {
                t.join();
            } catch (InterruptedException e) {
                sleep(50);
            }
        }
    }

    private static void write(File to, byte[] data) throws IOException {
        try (FileOutputStream out = new FileOutputStream(to)) {
            out.write(data);
        }
    }

    private static MessageDigest md5() {
        try {
            return MessageDigest.getInstance("MD5");
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hex(byte[] b) {
        return String.format("%0" + b.length * 2 + "x", new BigInteger(1, b));
    }
}
