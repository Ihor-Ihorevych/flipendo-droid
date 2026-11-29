package io.github.flipendo.spike;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;

/**
 * Updates from GitHub Releases: finds the newest published release of the app, downloads its light APK and hands it to the
 * system installer. What to offer is decided by UpdateRules; this class is the network, the file and the install session.
 * Everything here blocks: call it off the UI thread.
 */
final class Updater {
    static final String REPO = "Ihor-Ihorevych/flipendo-droid";
    private static final String RELEASES_URL = "https://api.github.com/repos/" + REPO + "/releases?per_page=20";
    private static final int TIMEOUT_MS = 12000;
    /** A download waits longer than the API calls for the next bytes, and is picked up again when they never come. */
    private static final int DOWNLOAD_READ_TIMEOUT_MS = 60000;
    private static final int RETRIES = 3;

    /** Receives the download's progress; returning true cancels it. */
    interface Progress {
        boolean update(long done, long total);
    }

    private Updater() {
    }

    /** The release to offer, or null when the installed version is the latest (or nothing usable is published). */
    static UpdateRules.Candidate check(Context context) throws IOException {
        String json = httpGet(RELEASES_URL);
        List<UpdateRules.Candidate> releases;
        try {
            releases = parseReleases(json);
        } catch (JSONException e) {
            throw new IOException("GitHub answered something else than a list of releases", e);
        }
        return UpdateRules.pick(releases, LogReport.version(context));
    }

    /** The releases in GitHub's answer, each with the APK among its assets (an empty url when it has none). */
    static List<UpdateRules.Candidate> parseReleases(String json) throws JSONException {
        List<UpdateRules.Candidate> out = new ArrayList<>();
        JSONArray array = new JSONArray(json);
        for (int i = 0; i < array.length(); i++) {
            JSONObject r = array.getJSONObject(i);
            UpdateRules.Candidate c = new UpdateRules.Candidate();
            c.tag = r.optString("tag_name", "");
            c.name = r.optString("name", "");
            c.notes = r.optString("body", "");
            c.draft = r.optBoolean("draft", false);
            JSONArray assets = r.optJSONArray("assets");
            for (int a = 0; assets != null && a < assets.length(); a++) {
                JSONObject asset = assets.getJSONObject(a);
                if (!UpdateRules.isApkAsset(asset.optString("name"))) {
                    continue;
                }
                c.apkUrl = asset.optString("browser_download_url", "");
                c.size = asset.optLong("size", 0);
                String digest = asset.optString("digest", ""); // "sha256:<hex>"
                c.sha256 = digest.startsWith("sha256:") ? digest.substring(7).toLowerCase(java.util.Locale.ROOT) : "";
                break;
            }
            out.add(c);
        }
        return out;
    }

    /** The files of the HD texture release (HdPack.TAG): name, download URL, size and SHA-256 of each. */
    static List<HdPack.Asset> hdAssets() throws IOException {
        String json = httpGet("https://api.github.com/repos/" + REPO + "/releases/tags/" + HdPack.TAG);
        List<HdPack.Asset> out = new ArrayList<>();
        try {
            JSONArray assets = new JSONObject(json).optJSONArray("assets");
            for (int i = 0; assets != null && i < assets.length(); i++) {
                JSONObject a = assets.getJSONObject(i);
                HdPack.Asset asset = new HdPack.Asset();
                asset.name = a.optString("name", "");
                asset.url = a.optString("browser_download_url", "");
                asset.size = a.optLong("size", 0);
                String digest = a.optString("digest", ""); // "sha256:<hex>"
                asset.sha256 = digest.startsWith("sha256:") ? digest.substring(7).toLowerCase(java.util.Locale.ROOT) : "";
                out.add(asset);
            }
        } catch (JSONException e) {
            throw new IOException("GitHub answered something else than a release", e);
        }
        return out;
    }

    /** Downloads the release's APK into the app's cache and checks it; null when {@code progress} cancelled it. */
    static File download(Context context, UpdateRules.Candidate release, Progress progress) throws IOException {
        File dir = new File(context.getCacheDir(), "update");
        deleteOld(dir);
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("cannot make " + dir);
        }
        File target = new File(dir, "flipendo-droid-" + release.version() + ".apk");
        if (fetch(release.apkUrl, target, release.size, release.sha256, progress) == null) {
            return null;
        }
        if (!sameSigner(context, target)) {
            target.delete();
            throw new IOException(Tr.tr("This update is signed with another key than the installed app, so Android will not replace it. "
                    + "Uninstall Flipendo first (the games and saves on the phone stay), then install the update from GitHub."));
        }
        return target;
    }

    /**
     * Downloads {@code url} to {@code target} through "<target>.part" and checks it: the byte count against the length the
     * server (or else {@code size}) names, and the SHA-256 against {@code sha256} (skipped only when that is empty).
     * Returns null when {@code progress} cancelled it. Any failure or cancel removes the partial file.
     *
     * A connection that breaks or stalls while the body is coming in is picked up again where it stopped (Range), up to
     * RETRIES times: 700 MB over a mobile connection are minutes in which that happens. A server that ignores the Range header
     * starts the file over (HdPack.resumeFrom). A wrong checksum, a short file and a cancel are final, as before.
     */
    static File fetch(String url, File target, long size, String sha256, Progress progress) throws IOException {
        File parent = target.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("cannot make " + parent);
        }
        File part = new File(target.getPath() + ".part");
        part.delete(); // every call starts a fresh download; only the retries below carry on from what they wrote
        boolean ok = false;
        try {
            MessageDigest sha = newDigest();
            long total = size;
            long done = 0;
            for (int attempt = 0; ; attempt++) {
                HttpURLConnection c = null;
                try {
                    c = open(url, done, DOWNLOAD_READ_TIMEOUT_MS);
                    long from = HdPack.resumeFrom(c.getResponseCode(), done);
                    if (from < done) {
                        sha = newDigest(); // the whole file is coming again: the bytes so far count for nothing
                        done = 0;
                    }
                    total = HdPack.totalFrom(c.getContentLengthLong(), from, total);
                    try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(part, from > 0)) {
                        byte[] buf = new byte[64 * 1024];
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            out.write(buf, 0, n);
                            sha.update(buf, 0, n);
                            done += n;
                            if (progress != null && progress.update(done, total)) {
                                return null;
                            }
                        }
                    }
                    break; // the body ended: the checks below say whether it is whole
                } catch (IOException e) {
                    if (done == 0 || attempt >= RETRIES) {
                        throw e; // nothing to carry on from, or tried often enough
                    }
                    truncate(part, done); // the file holds exactly what the digest has seen, and that is where it goes on
                } finally {
                    if (c != null) {
                        c.disconnect();
                    }
                }
            }
            if (total > 0 && done != total) {
                throw new IOException("the download ended early (" + done + " of " + total + " bytes)");
            }
            String got = hex(sha.digest());
            if (!sha256.isEmpty() && !sha256.equals(got)) {
                throw new IOException("the downloaded file does not match the checksum GitHub lists for it");
            }
            if (!part.renameTo(target)) {
                throw new IOException("cannot move the download into place");
            }
            ok = true;
            return target;
        } finally {
            if (!ok) {
                part.delete();
            }
        }
    }

    /**
     * Whether the APK is signed by the key of the installed app: Android only replaces an app with a build of the same key.
     * True when the signatures cannot be read (the installer then has the last word).
     */
    static boolean sameSigner(Context context, File apk) {
        try {
            android.content.pm.PackageManager pm = context.getPackageManager();
            android.content.pm.PackageInfo archive = pm.getPackageArchiveInfo(apk.getPath(), android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES);
            android.content.pm.PackageInfo installed = pm.getPackageInfo(context.getPackageName(), android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES);
            if (archive == null || archive.signingInfo == null || installed.signingInfo == null) {
                return true;
            }
            android.content.pm.Signature[] a = archive.signingInfo.getApkContentsSigners();
            android.content.pm.Signature[] b = installed.signingInfo.getApkContentsSigners();
            if (a == null || b == null || a.length == 0 || b.length == 0) {
                return true;
            }
            for (android.content.pm.Signature x : a) {
                for (android.content.pm.Signature y : b) {
                    if (x.equals(y)) {
                        return true;
                    }
                }
            }
            return false;
        } catch (android.content.pm.PackageManager.NameNotFoundException | RuntimeException e) {
            return true;
        }
    }

    /** Hands the APK to the system installer; its answer comes to UpdateReceiver. The app is replaced and restarted by the system. */
    static void install(Context context, File apk) throws IOException {
        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(context.getPackageName());
        int id = installer.createSession(params);
        try (PackageInstaller.Session session = installer.openSession(id)) {
            try (InputStream in = new FileInputStream(apk); OutputStream out = session.openWrite("flipendo-droid.apk", 0, apk.length())) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
                session.fsync(out);
            }
            Intent status = new Intent(context, UpdateReceiver.class).setAction(UpdateReceiver.ACTION).setPackage(context.getPackageName());
            int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            session.commit(PendingIntent.getBroadcast(context, id, status, flags).getIntentSender());
        } catch (IOException | RuntimeException e) {
            installer.abandonSession(id);
            throw e;
        }
    }

    /** Removes what an earlier update left in the cache. */
    private static void deleteOld(File dir) {
        File[] files = dir.listFiles();
        for (int i = 0; files != null && i < files.length; i++) {
            files[i].delete();
        }
    }

    private static HttpURLConnection open(String url) throws IOException {
        return open(url, 0, TIMEOUT_MS);
    }

    /**
     * A connection to GitHub. {@code from} above zero asks for the rest of the file from that byte on (Range), and then 206 is
     * as good an answer as 200 (which means the header was ignored); without it only 200 is taken, as before.
     */
    private static HttpURLConnection open(String url, long from, int readTimeoutMs) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(TIMEOUT_MS);
        c.setReadTimeout(readTimeoutMs);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "Flipendo-Updater");
        c.setRequestProperty("Accept", "application/vnd.github+json");
        if (from > 0) {
            c.setRequestProperty("Range", "bytes=" + from + "-");
        }
        int code = c.getResponseCode();
        if (code != HttpURLConnection.HTTP_OK && !(from > 0 && code == HttpURLConnection.HTTP_PARTIAL)) {
            c.disconnect();
            throw new IOException("GitHub answered " + code);
        }
        return c;
    }

    private static MessageDigest newDigest() throws IOException {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    /** Cuts the partial download back to the bytes the digest has seen, so the two agree before the download goes on. */
    private static void truncate(File file, long length) {
        try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(file, "rw")) {
            if (raf.length() > length) {
                raf.setLength(length);
            }
        } catch (IOException e) {
            // the next write appends to whatever is there; the size and checksum checks have the last word
        }
    }

    private static String httpGet(String url) throws IOException {
        HttpURLConnection c = open(url);
        try (InputStream in = c.getInputStream()) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        } finally {
            c.disconnect();
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder s = new StringBuilder();
        for (byte b : bytes) {
            s.append(String.format(java.util.Locale.ROOT, "%02x", b & 0xff));
        }
        return s.toString();
    }
}
