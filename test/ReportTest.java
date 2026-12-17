package dev.lemoyne.synesthesia;

import java.util.Map;

/** ./build.sh test runs this to verify lamp test verdicts and summary formatting. */
public class ReportTest {
    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    static final String BASE = "stage=done\nv=0.9.0\nproduct=NEEV.USA.0000.V015.012.260507\nname=x\nusm=0\nhmg=1.1.0\nmods=auto-dst,nemesis-shortcut,wireless-carplay-aa\n"
            + "mode=synesthesia\nenabled=1\nrange=1-10\nloop=on\nrate=0\nsongs=4\npeak=-14\nsilence=-55\nsent=120/88\nchk=3/0/0/0\nsvc=00000000\nreply=1\nuser=382,471,277,7,1\ndim=1\nc=3/3\ndm=1\nb=3/3\nrestored=1\n";

    public static void main(String[] a) throws Exception {
        Map<String, String> m = Report.parse(BASE);
        Report ok = new Report(m, "yes", "yes");
        check(ok.heading.contains("work"), ok.heading);
        check(ok.detail.contains("-14"), ok.detail);
        check(new Report(Report.parse(BASE.replace("peak=-14", "peak=none")), "yes", "yes").detail.contains("no music"), "no music");

        Report seenNot = new Report(m, "no", "yes");
        check(seenNot.heading.contains("colour") && seenNot.detail.contains("didn't see"), seenNot.detail);
        Report ignored = new Report(Report.parse(BASE.replace("c=3/3", "c=0/3")), "no", "yes");
        check(ignored.detail.contains("factory colours"), ignored.detail);
        Report dim = new Report(Report.parse(BASE.replace("b=3/3", "b=1/3")), "yes", "no");
        check(dim.heading.contains("brightness") && !dim.heading.contains("colour"), dim.heading);
        check(dim.detail.contains("brightness levels"), dim.detail);
        Report silent = new Report(Report.parse(BASE.replace("reply=1", "reply=0").replace("restored=1", "restored=0")), "no", "no");
        check(silent.detail.contains("never answered") && silent.detail.contains("set it again"), silent.detail);
        check(silent.heading.contains("colour and brightness"), silent.heading);
        Report missing = new Report(Report.parse(BASE.replace("svc=00000000", "svc=missing")), "no", "no");
        check(missing.heading.contains("no lamp service"), missing.heading);
        Report dead = new Report(Report.parse(""), null, null);
        check(dead.heading.contains("didn't answer"), dead.heading);

        check(seenNot.title().equals("colour not changing on NEEV"), seenNot.title());
        String sum = ok.summary();
        check(sum.contains("SYN 0.9.0") && sum.contains("user 382,471,277,7,1"), sum);
        check(!sum.contains("github.com"), sum);
        System.out.println("report summary " + sum.length() + " characters; report tests passed");

        testScreenshotColorNormalization();
        testScreenshotHmgapidWireProtocol();
        System.out.println("screenshot color normalization & LFD1 protocol tests passed");
    }

    private static void verifyThemeSwapDetection(String themeName, int accentArgb, int bgArgb) {
        int w = 64, h = 24;
        int[] original = new int[w * h];
        for (int i = 0; i < original.length; i++) original[i] = bgArgb;

        // Paint a vibrant orange-red preset swatch outside the title ROI
        original[2 * w + 60] = 0xFFFF3C0F;

        // Paint synthetic title glyph pixels + anti-aliased edge pixels inside ROI [8, 4, 56, 20)
        int expR = (accentArgb >>> 16) & 0xFF;
        int expG = (accentArgb >>> 8) & 0xFF;
        int expB = accentArgb & 0xFF;
        int bgR = (bgArgb >>> 16) & 0xFF;
        int bgG = (bgArgb >>> 8) & 0xFF;
        int bgB = bgArgb & 0xFF;
        int aaEdge = 0xFF000000
                | (((expR * 3 + bgR) / 4) << 16)
                | (((expG * 3 + bgG) / 4) << 8)
                | ((expB * 3 + bgB) / 4);

        for (int y = 6; y < 18; y++) {
            for (int x = 10; x < 50; x += 2) {
                original[y * w + x] = accentArgb;
                if (x + 1 < 50 && (y % 3 == 0)) {
                    original[y * w + x + 1] = aaEdge;
                }
            }
        }

        // Normal RGBA pixels must NOT trigger R<->B swap
        check(!ScreenshotHelper.shouldSwapRedBlue(original, w, h, 8, 4, 56, 20, accentArgb),
                themeName + ": normal RGBA falsely detected as swapped");

        // Simulate Telechips TCC803x /system/bin/screencap BGRA_8888 -> RGBA_8888 channel swap
        int[] captured = original.clone();
        ScreenshotHelper.swapRedBlueInPlace(captured);
        check(captured[2 * w + 60] == 0xFF0F3CFF, themeName + ": swatch R<->B swap mismatch");
        check(ScreenshotHelper.shouldSwapRedBlue(captured, w, h, 8, 4, 56, 20, accentArgb),
                themeName + ": BGRA-swapped title glyphs not detected");

        // Apply correction and verify exact bit-for-bit restoration + idempotence
        ScreenshotHelper.swapRedBlueInPlace(captured);
        for (int i = 0; i < original.length; i++) {
            check(captured[i] == original[i], themeName + ": pixel mismatch after R<->B restoration at " + i);
        }
        check(!ScreenshotHelper.shouldSwapRedBlue(captured, w, h, 8, 4, 56, 20, accentArgb),
                themeName + ": restored RGBA falsely detected as swapped");
    }

    private static void testScreenshotColorNormalization() {
        // Night palette: ACCENT = 0xFF4FDAD0 on SURFACE_LOW = 0xFF161D1E
        verifyThemeSwapDetection("night", 0xFF4FDAD0, 0xFF161D1E);
        // Day palette: ACCENT = 0xFF006A63 on SURFACE_LOW = 0xFFECF3F4
        verifyThemeSwapDetection("day", 0xFF006A63, 0xFFECF3F4);

        // Neutral grey text (|R - B| < 25) must never trigger a swap
        int[] neutral = new int[32 * 16];
        for (int i = 0; i < neutral.length; i++) neutral[i] = 0xFFDEE4E4;
        check(!ScreenshotHelper.shouldSwapRedBlue(neutral, 32, 16, 0, 0, 32, 16, 0xFFDEE4E4),
                "neutral colour must not trigger swap");

        check(ScreenshotHelper.isScreenshotPng("synesthesia_screenshot_20261216_220500.png"), "valid png name");
        check(!ScreenshotHelper.isScreenshotPng(".synesthesia_shot_20261216_220500.part"), "part file rejected");
        check(!ScreenshotHelper.isScreenshotPng("synesthesia_screenshot_20261216_220500.png.part"), "fix part rejected");
    }

    private static void testScreenshotHmgapidWireProtocol() throws Exception {
        byte[] req = ScreenshotHelper.encodeHmgapidRequest("service-start", "screenshot");
        // "LFD1" (4) + argc=2 (4) + len=13 (4) + "service-start" (13) + len=10 (4) + "screenshot" (10) = 39 bytes
        check(req.length == 39, "LFD1 request length: " + req.length);
        check(req[0] == 'L' && req[1] == 'F' && req[2] == 'D' && req[3] == '1', "LFD1 magic");
        check(req[4] == 2 && req[5] == 0 && req[6] == 0 && req[7] == 0, "LFD1 argc=2");
        check(req[8] == 13 && req[9] == 0 && req[10] == 0 && req[11] == 0, "LFD1 arg0 len=13");
        check(new String(req, 12, 13, "UTF-8").equals("service-start"), "LFD1 arg0");
        check(req[25] == 10 && req[26] == 0 && req[27] == 0 && req[28] == 0, "LFD1 arg1 len=10");
        check(new String(req, 29, 10, "UTF-8").equals("screenshot"), "LFD1 arg1");

        byte[] okResp = new byte[] {
            'O', 3, 0, 0, 0, 'o', 'k', '\n',
            'X', 4, 0, 0, 0, 0, 0, 0, 0
        };
        check(ScreenshotHelper.readHmgapidExitCode(new java.io.ByteArrayInputStream(okResp)) == 0, "LFD1 exit 0");

        byte[] errResp = new byte[] {
            'X', 4, 0, 0, 0, 2, 0, 0, 0
        };
        check(ScreenshotHelper.readHmgapidExitCode(new java.io.ByteArrayInputStream(errResp)) == 2, "LFD1 exit 2");
        check(ScreenshotHelper.readHmgapidExitCode(new java.io.ByteArrayInputStream(new byte[] { 'O', 5, 0, 0, 0, 'a' })) == -1,
                "LFD1 truncated stream");
    }
}
