package com.glowlyrics.app.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.database.Cursor;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.glowlyrics.app.Settings;
import com.glowlyrics.app.lyrics.LyricsRepository;
import com.glowlyrics.app.model.Track;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Automatic lyrics: scans the device music library and downloads missing
 * lyrics one song at a time (your files -> saved cache -> LRCLIB).
 * Songs with no confident match land in "Needs your pick" for manual choice.
 * Saved lyrics, chosen matches and sync offsets can be exported/imported.
 */
public class AutoLyricsActivity extends Activity {
    private static final int REQ_EXPORT = 951;
    private static final int REQ_IMPORT = 952;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private volatile boolean running;
    private volatile boolean cancelFlag;

    private ProgressBar progressBar;
    private TextView statusView;
    private TextView downloadBtn;
    private TextView cancelBtn;
    private TextView retryBtn;
    private LinearLayout needsPickBox;
    private TextView needsPickTitle;

    private final List<Track> needsPick = new ArrayList<>();

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Settings.init(this);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);
        buildUi();
        loadNeedsPickFromRetry();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int side = Ui.dp(this, 18);
        root.setPadding(side, Ui.dp(this, 16), side, Ui.dp(this, 28));
        scroll.addView(root);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = Ui.text(this, "←", 20, Ui.TEXT, true);
        back.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 14), Ui.dp(this, 4));
        back.setClickable(true);
        back.setOnClickListener(v -> finish());
        top.addView(back);
        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.addView(Ui.text(this, "Automatic lyrics", 22, Ui.TEXT, true));
        titleCol.addView(Ui.text(this, "Downloads missing lyrics for your whole library, one song at a time", 12, Ui.TEXT_DIM));
        top.addView(titleCol);
        root.addView(top);

        LinearLayout card = Ui.card(this);
        card.addView(Ui.sectionTitle(this, "Your library"));
        card.addView(Ui.toggleRow(this, "Wi-Fi only", "Wait for Wi-Fi before downloading (mobile data stays untouched)",
                Settings.wifiOnlyDownloads(), on -> Settings.setWifiOnlyDownloads(on)));

        downloadBtn = Ui.primaryButton(this, "Download all now", v -> startDownload(false));
        LinearLayout.LayoutParams dlLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlLp.topMargin = Ui.dp(this, 12);
        downloadBtn.setLayoutParams(dlLp);
        card.addView(downloadBtn);

        cancelBtn = Ui.ghostButton(this, "Cancel download", v -> {
            cancelFlag = true;
            toast("Cancelling after the current song…");
        });
        LinearLayout.LayoutParams cnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cnLp.topMargin = Ui.dp(this, 10);
        cancelBtn.setLayoutParams(cnLp);
        cancelBtn.setVisibility(View.GONE);
        card.addView(cancelBtn);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgress(0);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pbLp.topMargin = Ui.dp(this, 16);
        progressBar.setLayoutParams(pbLp);
        progressBar.setVisibility(View.GONE);
        card.addView(progressBar);

        statusView = Ui.text(this, "", 12, Ui.TEXT_DIM);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = Ui.dp(this, 8);
        statusView.setLayoutParams(stLp);
        statusView.setVisibility(View.GONE);
        card.addView(statusView);

        root.addView(card);

        // retries + needs pick
        LinearLayout pickCard = Ui.card(this);
        needsPickTitle = Ui.sectionTitle(this, "Needs your pick");
        pickCard.addView(needsPickTitle);
        retryBtn = Ui.ghostButton(this, "Retry failed songs", v -> startDownload(true));
        LinearLayout.LayoutParams rtLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rtLp.bottomMargin = Ui.dp(this, 10);
        retryBtn.setLayoutParams(rtLp);
        pickCard.addView(retryBtn);
        needsPickBox = new LinearLayout(this);
        needsPickBox.setOrientation(LinearLayout.VERTICAL);
        pickCard.addView(needsPickBox);
        root.addView(pickCard);

        // export / import
        LinearLayout ioCard = Ui.card(this);
        ioCard.addView(Ui.sectionTitle(this, "Backup"));
        ioCard.addView(Ui.text(this,
                "Export every saved lyric, your chosen matches and per-song sync offsets into one file — handy when switching phones.",
                12, Ui.TEXT_DIM));
        LinearLayout ioRow = new LinearLayout(this);
        ioRow.setOrientation(LinearLayout.HORIZONTAL);
        TextView exportBtn = Ui.ghostButton(this, "Export lyrics", v -> startExport());
        exportBtn.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView importBtn = Ui.ghostButton(this, "Import lyrics…", v -> startImport());
        LinearLayout.LayoutParams imLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        imLp.leftMargin = Ui.dp(this, 10);
        importBtn.setLayoutParams(imLp);
        ioRow.addView(exportBtn);
        ioRow.addView(importBtn);
        LinearLayout.LayoutParams ioLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ioLp.topMargin = Ui.dp(this, 12);
        ioRow.setLayoutParams(ioLp);
        ioCard.addView(ioRow);
        root.addView(ioCard);

        setContentView(scroll);
        refreshNeedsPickUi();
    }

    // ---------------- scanning + downloading ----------------

    private List<Track> scanLibrary() {
        List<Track> out = new ArrayList<>();
        Cursor c = null;
        try {
            String[] proj = {
                    MediaStore.Audio.Media.TITLE,
                    MediaStore.Audio.Media.ARTIST,
                    MediaStore.Audio.Media.DURATION,
            };
            c = getContentResolver().query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, proj,
                    MediaStore.Audio.Media.IS_MUSIC + "=1 AND " + MediaStore.Audio.Media.DURATION + ">=30000",
                    null, MediaStore.Audio.Media.TITLE + " ASC");
            if (c != null) {
                while (c.moveToNext()) {
                    Track t = new Track();
                    t.title = c.getString(0) == null ? "" : c.getString(0);
                    t.artist = c.getString(1) == null ? "" : c.getString(1);
                    t.durationMs = c.getLong(2);
                    if (!t.title.trim().isEmpty()) out.add(t);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.close();
        }
        return out;
    }

    private boolean isOnWifi() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            android.net.Network n = cm.getActiveNetwork();
            if (n == null) return false;
            NetworkCapabilities cap = cm.getNetworkCapabilities(n);
            return cap != null && cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String retryKey(Track t) {
        return (t.title == null ? "" : t.title.trim()) + "|" + (t.artist == null ? "" : t.artist.trim())
                + "|" + Math.max(0, t.durationMs / 1000);
    }

    private void startDownload(final boolean retryOnly) {
        if (running) return;
        cancelFlag = false;
        running = true;
        setRunningUi(true);
        new Thread(() -> {
            List<Track> tracks;
            if (retryOnly) {
                tracks = retryTracks();
            } else {
                tracks = scanLibrary();
            }
            LyricsRepository repo = new LyricsRepository(this);
            int total = tracks.size();
            int done = 0, already = 0, failed = 0;
            Set<String> retry = Settings.autoRetryKeys();
            for (int i = 0; i < total; i++) {
                if (cancelFlag) break;
                final Track t = tracks.get(i);
                final int idx = i;
                // Wi-Fi only: wait (politely) until Wi-Fi appears
                if (Settings.wifiOnlyDownloads()) {
                    boolean announced = false;
                    while (!cancelFlag && !isOnWifi()) {
                        if (!announced) {
                            postStatus(total, idx, "Waiting for Wi-Fi…");
                            announced = true;
                        }
                        try { Thread.sleep(1500); } catch (Throwable ignored) { break; }
                    }
                    if (cancelFlag) break;
                }
                postStatus(total, idx, t.title + " — " + t.artist);
                boolean ok;
                try {
                    if (repo.isCached(t)) {
                        ok = true;
                        already++;
                        retry.remove(retryKey(t));
                    } else {
                        java.util.List<com.glowlyrics.app.model.LyricLine> lines = repo.load(t);
                        ok = lines != null && !lines.isEmpty();
                        if (ok) {
                            done++;
                            retry.remove(retryKey(t));
                        } else {
                            failed++;
                            retry.add(retryKey(t));
                            addNeedsPick(t);
                        }
                    }
                } catch (Throwable e) {
                    failed++;
                    retry.add(retryKey(t));
                    addNeedsPick(t);
                }
                Settings.setAutoRetryKeys(retry);
                final int fDone = done, fAlready = already, fFailed = failed;
                handler.post(() -> {
                    progressBar.setProgress(total == 0 ? 100 : Math.round((idx + 1) * 100f / total));
                    statusView.setText("Downloaded " + fDone + " · already saved " + fAlready
                            + " · needs your pick " + fFailed + "  (" + (idx + 1) + "/" + total + ")");
                });
            }
            final int fDone = done, fAlready = already, fFailed = failed, fTotal = total;
            handler.post(() -> {
                running = false;
                setRunningUi(false);
                refreshNeedsPickUi();
                if (cancelFlag) {
                    toast("Stopped. Downloaded " + fDone + " so far.");
                } else if (fTotal == 0) {
                    toast("No music found on this phone yet");
                } else {
                    toast("Done — downloaded " + fDone + ", already saved " + fAlready
                            + ", needs your pick " + fFailed);
                }
            });
        }).start();
    }

    private void postStatus(int total, int idx, String text) {
        handler.post(() -> {
            progressBar.setProgress(total == 0 ? 0 : Math.round(idx * 100f / Math.max(1, total)));
            statusView.setText(text + "  (" + idx + "/" + total + ")");
        });
    }

    private void setRunningUi(boolean r) {
        progressBar.setVisibility(r ? View.VISIBLE : View.GONE);
        statusView.setVisibility(r ? View.VISIBLE : View.GONE);
        cancelBtn.setVisibility(r ? View.VISIBLE : View.GONE);
        downloadBtn.setEnabled(!r);
        downloadBtn.setAlpha(r ? 0.5f : 1f);
        if (r) {
            progressBar.setProgress(0);
            statusView.setText("Scanning your library…");
        }
    }

    private List<Track> retryTracks() {
        List<Track> out = new ArrayList<>();
        for (String k : Settings.autoRetryKeys()) {
            String[] p = k.split("\\|", -1);
            if (p.length < 3) continue;
            Track t = new Track();
            t.title = p[0];
            t.artist = p[1];
            try { t.durationMs = Long.parseLong(p[2]) * 1000L; } catch (Throwable ignored) {}
            out.add(t);
        }
        return out;
    }

    private synchronized void addNeedsPick(Track t) {
        for (Track x : needsPick) {
            if (retryKey(x).equals(retryKey(t))) return;
        }
        needsPick.add(t);
    }

    private void loadNeedsPickFromRetry() {
        needsPick.clear();
        LyricsRepository repo = new LyricsRepository(this);
        Set<String> retry = Settings.autoRetryKeys();
        Set<String> keep = new HashSet<>();
        for (Track t : retryTracks()) {
            if (!repo.isCached(t)) {
                needsPick.add(t);
                keep.add(retryKey(t));
            }
        }
        if (keep.size() != retry.size()) Settings.setAutoRetryKeys(keep);
        refreshNeedsPickUi();
    }

    private void refreshNeedsPickUi() {
        if (needsPickBox == null) return;
        needsPickBox.removeAllViews();
        retryBtn.setText("Retry failed songs (" + needsPick.size() + ")");
        retryBtn.setEnabled(!needsPick.isEmpty() && !running);
        retryBtn.setAlpha(needsPick.isEmpty() ? 0.5f : 1f);
        needsPickTitle.setText(needsPick.isEmpty() ? "Needs your pick" : "Needs your pick · " + needsPick.size());
        if (needsPick.isEmpty()) {
            needsPickBox.addView(Ui.text(this,
                    "Nothing waiting. Songs without a confident match will appear here.", 12, Ui.TEXT_FAINT));
            return;
        }
        for (final Track t : new ArrayList<>(needsPick)) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.topMargin = Ui.dp(this, 8);
            rowLp.bottomMargin = Ui.dp(this, 8);
            row.setLayoutParams(rowLp);
            TextView label = Ui.text(this, t.title + " — " + t.artist, 13, Ui.TEXT, true);
            label.setSingleLine(true);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(Ui.smallButton(this, "Pick match", v -> openPickFor(t)));
            needsPickBox.addView(row);
        }
    }

    private void openPickFor(final Track t) {
        final AlertDialog progress = new AlertDialog.Builder(this)
                .setTitle("Finding matches…")
                .setMessage("Searching LRCLIB for “" + t.title + "”")
                .setCancelable(true)
                .create();
        progress.show();
        new Thread(() -> {
            final List<LyricsRepository.Candidate> cands;
            try {
                cands = new LyricsRepository(this).fetchCandidates(t);
            } catch (Throwable e) {
                handler.post(() -> {
                    progress.dismiss();
                    toast("Couldn’t reach the lyrics database");
                });
                return;
            }
            handler.post(() -> {
                progress.dismiss();
                if (cands.isEmpty()) {
                    toast("Still no matches for this song");
                    return;
                }
                String[] labels = new String[cands.size()];
                for (int i = 0; i < cands.size(); i++) {
                    LyricsRepository.Candidate c = cands.get(i);
                    labels[i] = c.title + " — " + c.artist
                            + "  ·  " + (c.durationSec > 0 ? Ui.formatMs(c.durationSec * 1000) : "?")
                            + (c.synced ? "  ·  synced" : "  ·  plain")
                            + "  ·  " + Math.round(c.score) + "% match";
                }
                new AlertDialog.Builder(this)
                        .setTitle("Pick the right lyrics")
                        .setItems(labels, (dialog, which) -> applyPick(t, cands.get(which)))
                        .setNegativeButton("Cancel", null)
                        .show();
            });
        }).start();
    }

    private void applyPick(final Track t, final LyricsRepository.Candidate c) {
        new Thread(() -> {
            try {
                new LyricsRepository(this).applyCandidate(t, c);
            } catch (Throwable ignored) {}
            handler.post(() -> {
                synchronized (this) {
                    needsPick.remove(t);
                }
                Set<String> retry = Settings.autoRetryKeys();
                retry.remove(retryKey(t));
                Settings.setAutoRetryKeys(retry);
                refreshNeedsPickUi();
                toast("Saved lyrics for “" + t.title + "”");
            });
        }).start();
    }

    // ---------------- export / import ----------------

    private void startExport() {
        try {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, "lyricsglow-library.json");
            startActivityForResult(i, REQ_EXPORT);
        } catch (Throwable e) {
            toast("No file picker on this phone");
        }
    }

    private void startImport() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/json", "text/plain"});
            startActivityForResult(i, REQ_IMPORT);
        } catch (Throwable e) {
            toast("No file picker on this phone");
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        if (requestCode == REQ_EXPORT) {
            new Thread(() -> {
                try {
                    String json = new LyricsRepository(this).exportLibraryJson();
                    OutputStream os = getContentResolver().openOutputStream(uri);
                    if (os != null) {
                        os.write(json.getBytes(StandardCharsets.UTF_8));
                        os.close();
                    }
                    handler.post(() -> toast("Library exported"));
                } catch (Throwable e) {
                    handler.post(() -> toast("Export failed"));
                }
            }).start();
        } else if (requestCode == REQ_IMPORT) {
            new Thread(() -> {
                try {
                    InputStream in = getContentResolver().openInputStream(uri);
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n, totalBytes = 0;
                    while (in != null && (n = in.read(buf)) > 0) {
                        bos.write(buf, 0, n);
                        totalBytes += n;
                        if (totalBytes > 32 * 1024 * 1024) break;
                    }
                    if (in != null) in.close();
                    int count = new LyricsRepository(this).importLibraryJson(
                            new String(bos.toByteArray(), StandardCharsets.UTF_8));
                    handler.post(() -> {
                        toast("Imported " + count + " saved lyrics");
                        loadNeedsPickFromRetry();
                    });
                } catch (Throwable e) {
                    handler.post(() -> toast("Import failed — is that a LyricsGlow export?"));
                }
            }).start();
        }
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    @Override protected void onDestroy() {
        cancelFlag = true;
        super.onDestroy();
    }
}
