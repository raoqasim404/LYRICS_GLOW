package com.glowlyrics.app.util;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Downloads Google Fonts TTFs on-device (via the css2 API with a legacy UA,
 * which returns TTF URLs) so the theme engine can offer real Google fonts.
 * Falls back gracefully to a similar system family until the file arrives.
 */
public final class FontDownloader {
    public interface Callback { void onDone(boolean ok); }

    private FontDownloader() {}

    public static void download(Context ctx, String family, final File outFile, final Callback cb) {
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            boolean ok = false;
            HttpURLConnection conn = null;
            try {
                String urlStr = "https://fonts.googleapis.com/css2?family="
                        + URLEncoder.encode(family, "UTF-8") + "&display=swap";
                conn = (HttpURLConnection) new URL(urlStr).openConnection();
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(15000);
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/534.30");
                if (conn.getResponseCode() == 200) {
                    String css = readAll(conn.getInputStream());
                    String ttf = findUrl(css, "\\.ttf");
                    if (ttf == null) ttf = findUrl(css, "");
                    if (ttf != null) {
                        File parent = outFile.getParentFile();
                        if (parent != null) parent.mkdirs();
                        HttpURLConnection c2 = (HttpURLConnection) new URL(ttf).openConnection();
                        c2.setConnectTimeout(10000);
                        c2.setReadTimeout(20000);
                        c2.setRequestProperty("User-Agent", "Mozilla/5.0");
                        try {
                            if (c2.getResponseCode() == 200) {
                                File tmp = new File(parent, outFile.getName() + ".tmp");
                                InputStream in = c2.getInputStream();
                                FileOutputStream fos = new FileOutputStream(tmp);
                                byte[] buf = new byte[8192];
                                int n;
                                while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
                                fos.close();
                                in.close();
                                if (outFile.exists()) outFile.delete();
                                ok = tmp.renameTo(outFile) && outFile.exists() && outFile.length() > 1000;
                                if (!ok) tmp.delete();
                            }
                        } finally {
                            c2.disconnect();
                        }
                    }
                }
            } catch (Throwable ignored) {
                ok = false;
            } finally {
                if (conn != null) conn.disconnect();
            }
            final boolean success = ok;
            new Handler(Looper.getMainLooper()).post(() -> {
                if (cb != null) cb.onDone(success);
            });
        }).start();
    }

    private static String findUrl(String css, String suffixRegex) {
        Pattern p = suffixRegex.isEmpty()
                ? Pattern.compile("https://[^)\\s]+")
                : Pattern.compile("https://[^)\\s]+" + suffixRegex);
        Matcher m = p.matcher(css);
        return m.find() ? m.group() : null;
    }

    private static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        in.close();
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }
}
