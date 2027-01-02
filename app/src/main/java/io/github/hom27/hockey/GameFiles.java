package io.github.hom27.hockey;

import android.content.Context;
import android.webkit.WebResourceResponse;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * The game lives inside the app (assets/game). The server and the game must be of the same version,
 * so at every start the number of the live version is asked first. The same number: the copy on the phone
 * is opened at once. Another number: the new version is downloaded once and kept on the phone.
 */
final class GameFiles {
    static final String HOST = "hom27.github.io";
    static final String HOME = "https://" + HOST + "/";
    private static final int LIMIT = 24 * 1024 * 1024;

    private final Context context;
    private final File dir;

    GameFiles(Context context) {
        this.context = context;
        this.dir = new File(context.getFilesDir(), "game");
    }

    /** The page of the game, or null when there is no internet. Called outside the main thread. */
    WebResourceResponse page() {
        String live;
        try {
            live = new String(load(HOME + "version.txt?n=" + System.currentTimeMillis(), 64), StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            return null;
        }
        if (!live.matches("[0-9]{12}")) return null;
        try {
            if (live.equals(text(context.getAssets().open("game/version.txt"))))
                return html(context.getAssets().open("game/index.html"));
        } catch (IOException ignored) {
            // no copy in the app: go on
        }
        File kept = new File(dir, live + ".html");
        try {
            if (!kept.isFile()) {
                byte[] fresh = load(HOME + "index.html?v=" + live, LIMIT);
                String start = new String(fresh, 0, Math.min(fresh.length, 20000), StandardCharsets.UTF_8);
                // the site may still give the previous page for a minute after an update: show it, but do not keep it
                if (!start.contains("HOM_BUILD=\"" + live + "\"")) return html(new ByteArrayInputStream(fresh));
                keep(kept, fresh);
                return html(new ByteArrayInputStream(fresh));
            }
            return html(new FileInputStream(kept));
        } catch (IOException e) {
            return null;
        }
    }

    private void keep(File file, byte[] data) {
        try {
            if (!dir.isDirectory() && !dir.mkdirs()) return;
            File part = new File(dir, "part");
            try (FileOutputStream out = new FileOutputStream(part)) {
                out.write(data);
                out.getFD().sync();
            }
            File[] old = dir.listFiles((d, name) -> name.endsWith(".html"));
            if (part.renameTo(file) && old != null) for (File f : old) if (!f.equals(file)) f.delete();
        } catch (IOException ignored) {
            // no room on the phone: the page is simply downloaded again next time
        }
    }

    private static byte[] load(String address, int limit) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(20000);
        c.setUseCaches(false);
        try {
            if (c.getResponseCode() != 200 || !HOST.equals(c.getURL().getHost())) throw new IOException("answer " + c.getResponseCode());
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] b = new byte[65536];
                int n;
                while ((n = in.read(b)) > 0) {
                    out.write(b, 0, n);
                    if (out.size() > limit) throw new IOException("too long");
                }
                return out.toByteArray();
            }
        } finally {
            c.disconnect();
        }
    }

    private static String text(InputStream in) throws IOException {
        try (BufferedReader r = new BufferedReader(new java.io.InputStreamReader(in, StandardCharsets.UTF_8))) {
            String s = r.readLine();
            return s == null ? "" : s.trim();
        }
    }

    private static WebResourceResponse html(InputStream in) {
        Map<String, String> h = new HashMap<>();
        h.put("Cache-Control", "no-store");
        return new WebResourceResponse("text/html", "utf-8", 200, "OK", h, in);
    }
}
