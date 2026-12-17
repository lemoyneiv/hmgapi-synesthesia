package dev.lemoyne.synesthesia;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Screenshot helper ported from FitcamX Gen5W:
 * - Triggered by tapping the top-left Synesthesia logo header.
 * - Primary path: invokes HMG-API's manual root "screenshot" service (/system/bin/screencap -p)
 *   over @hmgapid so the full 1920x720 display (including system bar and dialogs) is captured,
 *   waits until the PNG is atomically finalized, auto-corrects Telechips TCC803x BGRA<->RGBA
 *   channel swaps against the active Day/Night ACCENT title color, and then posts a Toast.
 * - Destination: attached USB flash drive (<usb>/SynesthesiaScreenshots/) when present, or RAM
 *   tmpfs (/dev/synesthesia-screenshots/) for Wireless ADB retrieval with zero /data eMMC writes.
 * - Fallback path (if @hmgapid is unavailable): renders the window DecorView into ARGB_8888 PNG.
 */
public final class ScreenshotHelper {
    public static final String USB_FOLDER_NAME = "SynesthesiaScreenshots";
    public static final String RAM_FALLBACK_DIR = "/dev/synesthesia-screenshots";
    public static final String HMGAPID_SOCKET = "hmgapid";

    private static final String[] USB_MOUNT_POINTS = {
        "/storage/usb0",
        "/storage/usb1",
        "/storage/usb2",
        "/mnt/media_rw/usb0",
        "/mnt/media_rw/usb1",
        "/mnt/usb0",
        "/mnt/usb1",
        "/storage/usbotg",
        "/storage/udisk",
        "/storage/udisk0",
        "/storage/udisk1",
        "/mnt/udisk",
        "/storage/ext_sd"
    };

    private static final AtomicBoolean CAPTURING = new AtomicBoolean(false);
    private static final long HMGAPID_POLL_INTERVAL_MS = 100L;
    private static final long HMGAPID_TIMEOUT_MS = 7000L;
    private static final long HMGAPID_MAX_INFLIGHT_MS = 12000L;

    public interface CompletionListener {
        void onComplete(File savedFile, boolean savedToUsb, String errorMessage);
    }

    private ScreenshotHelper() {}

    /**
     * Theme-aware pixel detector for Telechips TCC803x /system/bin/screencap BGRA <-> RGBA swap.
     * Compares foreground glyph pixels inside the Synesthesia title ROI against the active theme's
     * expected RGB color (Night 0xFF4FDAD0, Day 0xFF006A63) vs its R<->B swapped counterpart.
     */
    public static boolean shouldSwapRedBlue(int[] argbPixels, int imgWidth, int imgHeight,
                                            int roiLeft, int roiTop, int roiRight, int roiBottom,
                                            int expectedArgbColor) {
        if (argbPixels == null || imgWidth <= 0 || imgHeight <= 0) return false;
        if (argbPixels.length < imgWidth * imgHeight) return false;

        int left = Math.max(0, Math.min(imgWidth, roiLeft));
        int right = Math.max(0, Math.min(imgWidth, roiRight));
        int top = Math.max(0, Math.min(imgHeight, roiTop));
        int bottom = Math.max(0, Math.min(imgHeight, roiBottom));
        if (right <= left || bottom <= top) return false;

        int expR = (expectedArgbColor >>> 16) & 0xFF;
        int expG = (expectedArgbColor >>> 8) & 0xFF;
        int expB = expectedArgbColor & 0xFF;
        if (Math.abs(expR - expB) < 25) {
            return false;
        }

        int swappedVotes = 0;
        int normalVotes = 0;

        for (int y = top; y < bottom; y++) {
            int rowBase = y * imgWidth;
            for (int x = left; x < right; x++) {
                int p = argbPixels[rowBase + x];
                int a = (p >>> 24) & 0xFF;
                if (a < 180) continue;
                int r = (p >>> 16) & 0xFF;
                int g = (p >>> 8) & 0xFF;
                int b = p & 0xFF;

                int drN = r - expR;
                int dgN = g - expG;
                int dbN = b - expB;
                int dNormal = drN * drN + dgN * dgN + dbN * dbN;

                int drS = r - expB;
                int dgS = g - expG;
                int dbS = b - expR;
                int dSwapped = drS * drS + dgS * dgS + dbS * dbS;

                int minDist = Math.min(dNormal, dSwapped);
                if (minDist <= 9500) {
                    if (dSwapped + 1000 < dNormal) {
                        swappedVotes++;
                    } else if (dNormal + 1000 < dSwapped) {
                        normalVotes++;
                    }
                }
            }
        }
        return swappedVotes >= 12 && swappedVotes > (normalVotes * 3);
    }

    /**
     * Swaps Red (bits 16..23) and Blue (bits 0..7) channels in-place across ARGB_8888 pixels.
     */
    public static void swapRedBlueInPlace(int[] argbPixels) {
        if (argbPixels == null) return;
        for (int i = 0; i < argbPixels.length; i++) {
            int p = argbPixels[i];
            argbPixels[i] = (p & 0xFF00FF00)
                    | ((p & 0x00FF0000) >>> 16)
                    | ((p & 0x000000FF) << 16);
        }
    }

    /**
     * Encodes an LFD1 command request payload for @hmgapid.
     */
    public static byte[] encodeHmgapidRequest(String... args) throws IOException {
        if (args == null || args.length == 0) {
            throw new IllegalArgumentException("LFD1 args must not be empty");
        }
        ByteArrayOutputStream req = new ByteArrayOutputStream();
        req.write(new byte[] { 'L', 'F', 'D', '1' });
        writeU32LE(req, args.length);
        for (String arg : args) {
            byte[] bytes = (arg != null ? arg : "").getBytes("UTF-8");
            writeU32LE(req, bytes.length);
            req.write(bytes);
        }
        return req.toByteArray();
    }

    /**
     * Reads LFD1 response frames ('O' output and 'X' exit code) from @hmgapid.
     */
    public static int readHmgapidExitCode(InputStream in) {
        byte[] header = new byte[5];
        while (readFully(in, header, 5)) {
            int type = header[0] & 0xFF;
            long len = ((long) (header[1] & 0xFF))
                    | (((long) (header[2] & 0xFF)) << 8)
                    | (((long) (header[3] & 0xFF)) << 16)
                    | (((long) (header[4] & 0xFF)) << 24);
            if (type == 'O') {
                if (!skipFully(in, len)) return -1;
            } else if (type == 'X') {
                if (len != 4L) return -1;
                byte[] codeBuf = new byte[4];
                if (!readFully(in, codeBuf, 4)) return -1;
                long code = ((long) (codeBuf[0] & 0xFF))
                        | (((long) (codeBuf[1] & 0xFF)) << 8)
                        | (((long) (codeBuf[2] & 0xFF)) << 16)
                        | (((long) (codeBuf[3] & 0xFF)) << 24);
                return (int) code;
            } else {
                return -1;
            }
        }
        return -1;
    }

    public static void capture(final Activity activity, final View accentTitleAnchor,
                               final CompletionListener listener) {
        if (activity == null || activity.isFinishing()) return;
        if (!CAPTURING.compareAndSet(false, true)) {
            return;
        }

        final Handler uiHandler = new Handler(Looper.getMainLooper());
        final int roiLeft;
        final int roiTop;
        final int roiRight;
        final int roiBottom;
        final int expectedTitleColor = (accentTitleAnchor instanceof TextView)
                ? ((TextView) accentTitleAnchor).getCurrentTextColor()
                : Ui.ACCENT;
        if (accentTitleAnchor != null && accentTitleAnchor.getWidth() > 0 && accentTitleAnchor.getHeight() > 0) {
            int[] loc = new int[2];
            accentTitleAnchor.getLocationOnScreen(loc);
            roiLeft = loc[0];
            roiTop = loc[1];
            roiRight = loc[0] + accentTitleAnchor.getWidth();
            roiBottom = loc[1] + accentTitleAnchor.getHeight();
        } else {
            roiLeft = 0;
            roiTop = 0;
            roiRight = 0;
            roiBottom = 0;
        }

        new Thread(new Runnable() {
            @Override
            public void run() {
                File savedFile = null;
                boolean savedToUsb = false;
                String errMsg = null;
                try {
                    List<File> watchDirs = collectCandidateScreenshotDirs(true);
                    Set<String> existingPaths = new HashSet<String>();
                    for (File dir : watchDirs) {
                        File[] list = dir.listFiles();
                        if (list != null) {
                            for (File f : list) {
                                if (f != null && f.isFile() && isScreenshotPng(f.getName())) {
                                    existingPaths.add(f.getAbsolutePath());
                                }
                            }
                        }
                    }

                    long triggerWallMs = System.currentTimeMillis();
                    boolean hmgapidStarted = requestHmgapidScreenshot();
                    if (hmgapidStarted) {
                        savedFile = waitForHmgapidScreenshot(existingPaths, triggerWallMs);
                        if (savedFile != null) {
                            savedToUsb = !savedFile.getAbsolutePath().startsWith(RAM_FALLBACK_DIR);
                            normalizeScreenshotColorsIfNeeded(
                                    savedFile, roiLeft, roiTop, roiRight, roiBottom, expectedTitleColor);
                        }
                    }

                    if (savedFile == null) {
                        File fallbackDir = findWritableFallbackDir();
                        if (fallbackDir != null) {
                            savedFile = captureDecorViewToDir(activity, uiHandler, fallbackDir);
                            if (savedFile != null) {
                                savedToUsb = !savedFile.getAbsolutePath().startsWith(RAM_FALLBACK_DIR);
                            } else {
                                errMsg = "Failed to save screenshot";
                            }
                        } else {
                            errMsg = "No USB drive attached (and root screenshot service unavailable)";
                        }
                    }
                } catch (Throwable t) {
                    errMsg = "Screenshot error: " + t.getMessage();
                } finally {
                    CAPTURING.set(false);
                    final File finalSaved = savedFile;
                    final boolean finalUsb = savedToUsb;
                    final String finalErr = errMsg;
                    uiHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (!activity.isFinishing()) {
                                if (finalSaved != null) {
                                    String where = finalUsb ? "USB" : "ADB (" + RAM_FALLBACK_DIR + ")";
                                    Toast.makeText(activity,
                                            "Screenshot saved to " + where + ": " + finalSaved.getName(),
                                            Toast.LENGTH_SHORT).show();
                                } else if (finalErr != null) {
                                    Toast.makeText(activity, finalErr, Toast.LENGTH_SHORT).show();
                                }
                            }
                            if (listener != null) {
                                listener.onComplete(finalSaved, finalUsb, finalErr);
                            }
                        }
                    });
                }
            }
        }, "SynesthesiaScreenshot").start();
    }

    static boolean isScreenshotPng(String name) {
        return name != null
                && name.startsWith("synesthesia_screenshot_")
                && name.endsWith(".png")
                && !name.endsWith(".part");
    }

    private static boolean requestHmgapidScreenshot() {
        LocalSocket socket = null;
        try {
            socket = new LocalSocket();
            socket.connect(new LocalSocketAddress(HMGAPID_SOCKET, LocalSocketAddress.Namespace.ABSTRACT));
            socket.setSoTimeout(3000);
            OutputStream out = socket.getOutputStream();
            out.write(encodeHmgapidRequest("service-start", "screenshot"));
            out.flush();
            return readHmgapidExitCode(socket.getInputStream()) == 0;
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (socket != null) {
                try { socket.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private static List<File> collectCandidateScreenshotDirs(boolean createUsbSubdir) {
        List<File> dirs = new ArrayList<File>();
        Set<String> seen = new HashSet<String>();
        for (File mount : discoverMountedUsbRoots()) {
            File sub = new File(mount, USB_FOLDER_NAME);
            if (!sub.exists() && createUsbSubdir && mount.canWrite()) {
                sub.mkdirs();
            }
            if (seen.add(sub.getAbsolutePath())) {
                dirs.add(sub);
            }
        }
        File ramDir = new File(RAM_FALLBACK_DIR);
        if (seen.add(ramDir.getAbsolutePath())) {
            dirs.add(ramDir);
        }
        return dirs;
    }

    private static File findWritableFallbackDir() {
        for (File mount : discoverMountedUsbRoots()) {
            if (mount.exists() && mount.canWrite()) {
                File sub = new File(mount, USB_FOLDER_NAME);
                if (!sub.exists()) sub.mkdirs();
                if (sub.exists() && sub.canWrite()) return sub;
                return mount;
            }
        }
        File ramDir = new File(RAM_FALLBACK_DIR);
        if (ramDir.exists() && ramDir.canWrite()) return ramDir;
        return null;
    }

    private static List<File> discoverMountedUsbRoots() {
        List<File> roots = new ArrayList<File>();
        Set<String> mountedSet = new HashSet<String>();
        File procMounts = new File("/proc/mounts");
        if (procMounts.exists()) {
            BufferedReader br = null;
            try {
                br = new BufferedReader(new FileReader(procMounts));
                String line;
                while ((line = br.readLine()) != null) {
                    String[] tok = line.split("\\s+");
                    if (tok.length >= 3) {
                        String mp = tok[1];
                        String fs = tok[2];
                        if (isUsbFilesystem(fs) && isUsbMountPath(mp)) {
                            mountedSet.add(mp);
                        }
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                if (br != null) {
                    try { br.close(); } catch (Throwable ignored) {}
                }
            }
        }

        Set<String> added = new HashSet<String>();
        for (String p : USB_MOUNT_POINTS) {
            File f = new File(p);
            if (mountedSet.contains(p) || (f.isDirectory() && f.canWrite() && new File(f, USB_FOLDER_NAME).isDirectory())) {
                if (added.add(p)) roots.add(f);
            }
        }
        for (String mp : mountedSet) {
            if (added.add(mp)) roots.add(new File(mp));
        }
        return roots;
    }

    private static boolean isUsbFilesystem(String fs) {
        return "vfat".equals(fs) || "exfat".equals(fs) || "texfat".equals(fs)
                || "sdfat".equals(fs) || "msdos".equals(fs) || "ntfs".equals(fs) || "fuseblk".equals(fs);
    }

    private static boolean isUsbMountPath(String mp) {
        return mp != null && (mp.startsWith("/storage/usb")
                || mp.startsWith("/mnt/media_rw/usb")
                || mp.startsWith("/mnt/usb")
                || mp.startsWith("/storage/udisk")
                || mp.startsWith("/mnt/udisk")
                || mp.startsWith("/storage/usbotg")
                || mp.startsWith("/storage/ext_sd"));
    }

    private static File waitForHmgapidScreenshot(Set<String> existingPaths, long triggerWallMs) {
        long startElapsed = SystemClock.elapsedRealtime();
        long maxDeadline = startElapsed + HMGAPID_MAX_INFLIGHT_MS;
        long deadline = startElapsed + HMGAPID_TIMEOUT_MS;
        while (SystemClock.elapsedRealtime() < deadline) {
            try {
                Thread.sleep(HMGAPID_POLL_INTERVAL_MS);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return null;
            }

            boolean partInFlight = false;
            File candidate = null;
            List<File> watchDirs = collectCandidateScreenshotDirs(false);
            for (File dir : watchDirs) {
                File[] files = dir.listFiles();
                if (files == null) continue;
                for (File f : files) {
                    if (f == null) continue;
                    String name = f.getName();
                    if (name.startsWith(".synesthesia_shot_") && name.endsWith(".part")) {
                        partInFlight = true;
                    } else if (f.isFile() && isScreenshotPng(name)) {
                        boolean isNew = !existingPaths.contains(f.getAbsolutePath());
                        boolean isFresh = f.lastModified() >= (triggerWallMs - 1500L);
                        if ((isNew || isFresh) && f.length() > 0L) {
                            if (candidate == null || f.lastModified() >= candidate.lastModified()) {
                                candidate = f;
                            }
                        }
                    }
                }
                if (candidate != null && !partInFlight) break;
            }

            if (candidate != null && !partInFlight && candidate.length() > 0L) {
                return candidate;
            }
            if (partInFlight) {
                deadline = Math.min(maxDeadline, Math.max(deadline, SystemClock.elapsedRealtime() + 2500L));
            }
        }
        return null;
    }

    private static void normalizeScreenshotColorsIfNeeded(File pngFile,
                                                          int roiLeft, int roiTop, int roiRight, int roiBottom,
                                                          int expectedTitleColor) {
        if (pngFile == null || !pngFile.exists() || roiRight <= roiLeft || roiBottom <= roiTop) {
            return;
        }
        Bitmap bmp = null;
        File tempFix = null;
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            opts.inMutable = true;
            bmp = BitmapFactory.decodeFile(pngFile.getAbsolutePath(), opts);
            if (bmp == null) return;

            int w = bmp.getWidth();
            int h = bmp.getHeight();
            if (w <= 0 || h <= 0) return;

            int[] pixels = new int[w * h];
            bmp.getPixels(pixels, 0, w, 0, 0, w, h);
            if (!shouldSwapRedBlue(pixels, w, h, roiLeft, roiTop, roiRight, roiBottom, expectedTitleColor)) {
                return;
            }

            swapRedBlueInPlace(pixels);
            if (!bmp.isMutable()) {
                Bitmap mutable = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                bmp.recycle();
                bmp = mutable;
            }
            bmp.setPixels(pixels, 0, w, 0, 0, w, h);

            tempFix = new File(pngFile.getParentFile(), "." + pngFile.getName() + ".fix.part");
            FileOutputStream fos = new FileOutputStream(tempFix);
            boolean ok;
            try {
                ok = bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
                fos.flush();
                try { fos.getFD().sync(); } catch (Exception ignored) {}
            } finally {
                try { fos.close(); } catch (Exception ignored) {}
            }

            if (ok && tempFix.exists() && tempFix.length() > 0L) {
                if (!tempFix.renameTo(pngFile)) {
                    pngFile.delete();
                    tempFix.renameTo(pngFile);
                }
            } else {
                tempFix.delete();
            }
        } catch (Throwable ignored) {
            if (tempFix != null && tempFix.exists()) {
                tempFix.delete();
            }
        } finally {
            if (bmp != null && !bmp.isRecycled()) {
                bmp.recycle();
            }
        }
    }

    private static File captureDecorViewToDir(final Activity activity, Handler uiHandler, File destDir) {
        final AtomicReference<Bitmap> bitmapRef = new AtomicReference<Bitmap>(null);
        final CountDownLatch latch = new CountDownLatch(1);
        uiHandler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    if (!activity.isFinishing() && activity.getWindow() != null) {
                        View decor = activity.getWindow().getDecorView();
                        int w = decor.getWidth();
                        int h = decor.getHeight();
                        if (w > 0 && h > 0) {
                            Bitmap opaque = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                            Canvas canvas = new Canvas(opaque);
                            canvas.drawColor(Ui.BG);
                            decor.draw(canvas);
                            bitmapRef.set(opaque);
                        }
                    }
                } catch (Throwable ignored) {
                } finally {
                    latch.countDown();
                }
            }
        });

        try {
            latch.await(2000L, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }

        Bitmap bmp = bitmapRef.get();
        if (bmp == null) return null;

        String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        File outFile = new File(destDir, "synesthesia_screenshot_" + ts + ".png");
        int suffix = 1;
        while (outFile.exists()) {
            outFile = new File(destDir, "synesthesia_screenshot_" + ts + "_" + suffix + ".png");
            suffix++;
        }
        File partFile = new File(destDir, ".synesthesia_shot_" + ts + "_ui.part");

        try {
            FileOutputStream fos = new FileOutputStream(partFile);
            boolean ok;
            try {
                ok = bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
                fos.flush();
                try { fos.getFD().sync(); } catch (Exception ignored) {}
            } finally {
                try { fos.close(); } catch (Exception ignored) {}
            }

            if (ok && partFile.exists() && partFile.length() > 0L) {
                if (partFile.renameTo(outFile)) {
                    return outFile;
                }
            }
            partFile.delete();
            return null;
        } catch (Throwable t) {
            partFile.delete();
            return null;
        } finally {
            if (!bmp.isRecycled()) {
                bmp.recycle();
            }
        }
    }

    private static void writeU32LE(OutputStream out, int v) throws IOException {
        out.write(v & 0xFF);
        out.write((v >>> 8) & 0xFF);
        out.write((v >>> 16) & 0xFF);
        out.write((v >>> 24) & 0xFF);
    }

    private static boolean readFully(InputStream in, byte[] buf, int count) {
        int off = 0;
        try {
            while (off < count) {
                int r = in.read(buf, off, count - off);
                if (r < 0) return false;
                off += r;
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean skipFully(InputStream in, long count) {
        long rem = count;
        byte[] scratch = new byte[512];
        try {
            while (rem > 0) {
                int toRead = (int) Math.min(scratch.length, rem);
                int r = in.read(scratch, 0, toRead);
                if (r < 0) return false;
                rem -= r;
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
}
