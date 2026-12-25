package com.therajesh.agent;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.media.ExifInterface;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Native passport-photo sheet maker for the Android Agent.
 *
 * <p>Matches the Windows agent's {@code passport_sheet.py} (sizes, sheet size,
 * margin/gap/border, grid fit and count splitting) so a sheet built on the
 * phone prints the same as a sheet built on the shop PC:</p>
 *
 * <pre>
 *   size key   photo px @300dpi   per 4x6 sheet        sheet px
 *   30x35      354 x 413          12 (3 cols x 4 rows) 1200 x 1800 portrait
 *   35x45      413 x 531           8 (4 x 2)           1800 x 1200 landscape
 *   2x2        600 x 600           2 (2 x 1)           1800 x 1200 landscape
 *   25x35      295 x 413          12 (3 x 4)           1200 x 1800 portrait
 *   4x6        1200 x 1800         1 (full photo)      1200 x 1800, no border
 * </pre>
 *
 * <p>Like Windows, both 4x6 orientations are tried and the one that fits more
 * photos wins (that is why 25x35/30x35 sheets come out portrait). An A4 sheet
 * option (2480x3508 portrait @300dpi) is added for the phone; its grid
 * capacity is larger than the website's sale packs (e.g. 35x45 fits 5x6=30,
 * while the website sells 5/10/15/20/25) — use {@link #allowedCounts} for the
 * customer-facing choices and {@link #perSheet} for the hard capacity.</p>
 *
 * <h3>Honest limits vs Windows</h3>
 * <ul>
 *   <li><b>No background removal is built in.</b> Windows runs rembg
 *       (~170&nbsp;MB model) or remove.bg. Android has no such model in the
 *       platform, so by default the customer's original background is kept
 *       (only the padded area gets {@code bgColor}). Plug a remover in via
 *       {@link #setBgRemover} / the {@link BgRemover} overload — e.g. ML Kit
 *       Subject/Selfie Segmentation, a MediaPipe/ONNX tflite model bundled
 *       with the app, or a remove.bg API call. The hook must return a bitmap
 *       with a transparent background; it is then composited over
 *       {@code bgColor}. If the hook throws or returns null the original
 *       photo is used, so printing never fails because of it.</li>
 *   <li><b>No face detection is built in.</b> Windows centres the face in the
 *       guide oval (centre 0.50/0.42, height 0.56 of the photo) using OpenCV
 *       or the rembg mask. Here the crop is a loose centre crop biased to the
 *       top of the frame (head room, shoulders cut first) and zoomed out 5%.
 *       A sideways/upside-down or off-centre photo can therefore crop badly —
 *       show the customer a preview and confirm before printing, exactly like
 *       the WhatsApp preview flow. If the caller does know where the face is
 *       (e.g. from ML Kit), use the focal-point overload of
 *       {@link #buildSheet(Bitmap, int, String, boolean, int, float, float)}.</li>
 *   <li><b>EXIF orientation is the caller's job</b> (a decoded Bitmap has lost
 *       it). Helpers are provided: read {@link #exifRotationDegrees} from the
 *       original file/stream <i>before</i> decoding, then
 *       {@link #rotate(Bitmap, int)} the decoded bitmap upright.</li>
 *   <li>JPEG/PNG written by {@link #saveJpeg} carries no DPI metadata
 *       (Bitmap.compress cannot write it). The bitmap's density is set to
 *       300dpi and the pixel size is exact, so size the print job from the
 *       paper (4x6 / A4), not from file metadata.</li>
 * </ul>
 *
 * <p>All methods are static and thread-safe except {@link #setBgRemover}
 * (set it once at startup). Bitmap work is CPU-heavy: call off the UI thread.
 * An A4 sheet bitmap is ~35&nbsp;MB in RAM (ARGB_8888).</p>
 */
public final class PassportSheet {

    private PassportSheet() { }

    // ------------------------------------------------------------------ constants (same as passport_sheet.py)
    public static final int DPI = 300;
    public static final int SHEET_W = 1800;          // 6in @300dpi
    public static final int SHEET_H = 1200;          // 4in @300dpi
    public static final int A4_W = 2480;             // A4 portrait @300dpi
    public static final int A4_H = 3508;
    public static final int MARGIN = 30;
    public static final int GAP = 24;
    public static final int BORDER = 2;
    public static final int BORDER_COLOR = 0xFFBEBEBE;   // rgb(190,190,190), literal so pure math runs on a JVM
    public static final String DEFAULT_SIZE = "30x35";   // 3x3.5cm, same default as website/Windows
    /** Guide-oval position the crop aims for (fraction of photo w/h), as on the website. */
    public static final float OVAL_CX = 0.50f, OVAL_CY = 0.42f, OVAL_H = 0.56f;
    /** Loose crop: frame 5% wider than the tightest aspect crop, padding with bgColor. */
    public static final float ZOOM_OUT = 1.05f;
    public static final int BG_WHITE = 0xFFFFFFFF;
    public static final int BG_BLUE = 0xFFD6E8FA;       // rgb(214,232,250), Windows BG["blue"]

    private static final String[] KEYS = {"35x45", "2x2", "25x35", "30x35", "4x6"};
    private static final int[][] PX = {{413, 531}, {600, 600}, {295, 413}, {354, 413}, {1200, 1800}};
    private static final String[] LABELS = {"35x45 mm", "2x2 inch", "25x35 mm", "3x3.5 cm", "4x6 Full Photo"};

    // ------------------------------------------------------------------ background-removal hook
    /**
     * Optional background remover. Return {@code src} (or a same-size copy)
     * with the background made transparent; it will be composited over the
     * requested bgColor. Return null / throw to fall back to the original
     * photo. Called on the caller's thread; may be slow (model/API).
     */
    public interface BgRemover {
        Bitmap remove(Bitmap src) throws Exception;
    }

    private static volatile BgRemover bgRemover;
    private static final ThreadLocal<float[]> RECT=new ThreadLocal<float[]>();
    public static Bitmap buildSheetRect(Bitmap photo,int count,String sizeKey,boolean a4,int bgColor,float[] rect){RECT.set(rect);try{return buildSheet(photo,count,sizeKey,a4,bgColor);}finally{RECT.remove();}}

    /** Install (or clear, with null) the process-wide background remover. Default: none. */
    public static void setBgRemover(BgRemover remover) { bgRemover = remover; }
    public static BgRemover getBgRemover() { return bgRemover; }

    // ------------------------------------------------------------------ size keys (pure, JVM-testable)
    /**
     * "35x45 mm" / "2x2 inch" / "3x3.5 cm" / "4x6 Full Photo" / WhatsApp menu
     * number 1-5 / null -&gt; canonical key. Unknown input -&gt; {@link #DEFAULT_SIZE}.
     * Same aliases as passport_sheet.py normalize_size().
     */
    public static String normalizeSize(String v) {
        if (v == null) return DEFAULT_SIZE;
        String s = v.toLowerCase().replace("\u00d7", "x").replace("*", "x")
                .replaceAll("[\\s_\\-]", "");
        if (s.equals("3x3.5") || s.equals("3x3.5cm") || s.equals("30x35")
                || s.equals("30x35mm") || s.equals("1")) return "30x35";
        if (s.equals("35x45") || s.equals("35x45mm") || s.equals("2")) return "35x45";
        if (s.equals("2x2") || s.equals("2x2in") || s.equals("2x2inch") || s.equals("3")) return "2x2";
        if (s.equals("25x35") || s.equals("25x35mm")) return "25x35";   // V2.40: menu 4 is now 4x6 full photo, not 25x35
        if (s.equals("4x6") || s.equals("4x6full") || s.equals("4x6fullphoto")
                || s.equals("full") || s.equals("fullphoto") || s.equals("4") || s.equals("5")) return "4x6";   // V2.40: inside passport 4 = 4x6 full photo (5 = old menu, compat)
        return DEFAULT_SIZE;
    }

    private static int indexOf(String sizeKey) {
        String k = normalizeSize(sizeKey);
        for (int i = 0; i < KEYS.length; i++) if (KEYS[i].equals(k)) return i;
        return 3; // 30x35
    }

    /** Photo size in px at 300dpi: {width, height}. */
    public static int[] photoSize(String sizeKey) {
        int[] p = PX[indexOf(sizeKey)];
        return new int[]{p[0], p[1]};
    }

    public static String label(String sizeKey) { return LABELS[indexOf(sizeKey)]; }

    /**
     * Sheet layout by grid fit (pure math, same formula as Windows _layout):
     * {sheetW, sheetH, cols, rows, perSheet}. For 4x6 paper both orientations
     * are tried and the fuller grid wins; A4 is always portrait 2480x3508.
     * "4x6" full photo is 1 per sheet (centred at native size on A4).
     */
    public static int[] layout(String sizeKey, boolean a4) {
        String k = normalizeSize(sizeKey);
        int[] p = photoSize(k);
        if (k.equals("4x6")) {
            return a4 ? new int[]{A4_W, A4_H, 1, 1, 1}
                      : new int[]{p[0], p[1], 1, 1, 1};
        }
        if (a4) {
            int cols = (A4_W - 2 * MARGIN + GAP) / (p[0] + GAP);
            int rows = (A4_H - 2 * MARGIN + GAP) / (p[1] + GAP);
            return new int[]{A4_W, A4_H, cols, rows, cols * rows};
        }
        int[] best = null;
        int[][] sheets = {{SHEET_W, SHEET_H}, {SHEET_H, SHEET_W}};
        for (int[] sh : sheets) {
            int cols = (sh[0] - 2 * MARGIN + GAP) / (p[0] + GAP);
            int rows = (sh[1] - 2 * MARGIN + GAP) / (p[1] + GAP);
            if (cols >= 1 && rows >= 1 && (best == null || cols * rows > best[4])) {
                best = new int[]{sh[0], sh[1], cols, rows, cols * rows};
            }
        }
        return best;
    }

    /** How many photos fit on one sheet. 4x6 paper: 35x45=8, 2x2=2, 25x35=12, 30x35=12, 4x6=1. */
    public static int perSheet(String sizeKey, boolean a4) { return layout(sizeKey, a4)[4]; }
    public static int perSheet(String sizeKey) { return perSheet(sizeKey, false); }

    /**
     * Customer-facing count choices (website packs), all &lt;= {@link #perSheet}:
     * 4x6 paper — 35x45: 2/4/6/8, 25x35 &amp; 30x35: 3/6/9/12, 2x2: 1/2, 4x6: 1.
     * A4 — 35x45: 5/10/15/20/25, 2x2: 3/6/9/12, 25x35: 10/20/30/40,
     * 30x35: multiples of the 6-wide row up to capacity, 4x6: 1.
     */
    public static int[] allowedCounts(String sizeKey, boolean a4) {
        String k = normalizeSize(sizeKey);
        if (!a4) {
            if (k.equals("35x45")) return new int[]{2, 4, 6, 8};
            if (k.equals("2x2")) return new int[]{1, 2};
            if (k.equals("4x6")) return new int[]{1};
            return new int[]{3, 6, 9, 12};            // 25x35, 30x35
        }
        if (k.equals("35x45")) return new int[]{5, 10, 15, 20, 25};
        if (k.equals("2x2")) return new int[]{3, 6, 9, 12};
        if (k.equals("25x35")) return new int[]{10, 20, 30, 40};
        if (k.equals("4x6")) return new int[]{1};
        int cols = layout(k, true)[2], per = perSheet(k, true);   // 30x35: full rows
        List<Integer> out = new ArrayList<Integer>();
        for (int n = cols; n <= per; n += cols) out.add(n);
        int[] r = new int[out.size()];
        for (int i = 0; i < r.length; i++) r[i] = out.get(i);
        return r;
    }

    /**
     * Split a total photo count over sheets as evenly as possible
     * (Windows split_counts): per=8, 12 -&gt; [6,6]; 20 -&gt; [7,7,6].
     */
    public static int[] splitCounts(int total, int per) {
        int n = Math.max(1, total);
        per = Math.max(1, per);
        int sheets = (n + per - 1) / per;
        int base = n / sheets, extra = n % sheets;
        int[] r = new int[sheets];
        for (int i = 0; i < sheets; i++) r[i] = base + (i < extra ? 1 : 0);
        return r;
    }

    /**
     * Loose centre-crop rectangle in source pixels: {left, top, width, height}.
     * May extend outside the image (the outside part is padded with bgColor).
     * Horizontally centred; vertically only 35% of the spare height is kept
     * above the crop so the head/top of frame survives and shoulders are cut
     * first; then zoomed out {@link #ZOOM_OUT} for head room. Pure math.
     */
    public static float[] cropRect(int imgW, int imgH, int pw, int ph) {
        float aspect = (float) pw / ph;
        float cw, ch;
        if ((float) imgW / imgH > aspect) { ch = imgH; cw = ch * aspect; }
        else { cw = imgW; ch = cw / aspect; }
        cw *= ZOOM_OUT; ch *= ZOOM_OUT;
        float left = (imgW - cw) / 2f;
        float top = (imgH - ch) * 0.35f;
        return new float[]{left, top, cw, ch};
    }

    /**
     * Crop rectangle that puts a known face centre (fractions of image w/h,
     * e.g. from ML Kit) at the guide-oval centre (0.50, 0.42) of the photo.
     * Same loose sizing as {@link #cropRect(int, int, int, int)}. Pure math.
     */
    public static float[] cropRect(int imgW, int imgH, int pw, int ph, float focalX, float focalY) {
        float[] r = cropRect(imgW, imgH, pw, ph);
        r[0] = focalX * imgW - OVAL_CX * r[2];
        r[1] = focalY * imgH - OVAL_CY * r[3];
        return r;
    }

    // ------------------------------------------------------------------ EXIF helpers (caller applies)
    /**
     * Rotation (0/90/180/270, clockwise degrees to apply) from EXIF of the
     * ORIGINAL image stream. Read this before decoding the bitmap from the
     * same file; returns 0 on any error / no EXIF. Note: mirrored EXIF
     * orientations (selfie flip) are not handled, same as Windows.
     */
    public static int exifRotationDegrees(InputStream originalImage) {
        try {
            int o = new ExifInterface(originalImage)
                    .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            if (o == ExifInterface.ORIENTATION_ROTATE_90) return 90;
            if (o == ExifInterface.ORIENTATION_ROTATE_180) return 180;
            if (o == ExifInterface.ORIENTATION_ROTATE_270) return 270;
        } catch (Exception ignored) { }
        return 0;
    }

    /** Rotate a decoded bitmap upright by {@link #exifRotationDegrees}. Returns src itself for 0. */
    public static Bitmap rotate(Bitmap src, int degreesClockwise) {
        int d = ((degreesClockwise % 360) + 360) % 360;
        if (d == 0) return src;
        Matrix m = new Matrix();
        m.postRotate(d);
        return Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
    }

    // ------------------------------------------------------------------ photo + sheet building
    /**
     * One passport photo at exact size, cropped loose-centre and composited
     * over {@code bgColor} (0 = white). No border (the sheet adds it).
     * {@code photo} must already be upright (see EXIF helpers). If a
     * {@link BgRemover} is installed it is applied first.
     */
    public static Bitmap cropPhoto(Bitmap photo, String sizeKey, int bgColor) {
        return cropPhoto(photo, sizeKey, bgColor, bgRemover, -1f, -1f);
    }

    private static Bitmap cropPhoto(Bitmap photo, String sizeKey, int bgColor,
                                    BgRemover remover, float focalX, float focalY) {
        if (photo == null) throw new IllegalArgumentException("photo is null");
        int[] p = photoSize(sizeKey);
        Bitmap src = photo;
        if (remover != null) {
            try {
                Bitmap cut = remover.remove(photo);
                if (cut != null && cut.getWidth() > 0 && cut.getHeight() > 0) src = cut;
            } catch (Exception ignored) {
                src = photo;   // never fail a print because background removal failed
            }
        }
        float[] r = RECT.get()!=null ? RECT.get() : (focalX >= 0f && focalY >= 0f)
                ? cropRect(src.getWidth(), src.getHeight(), p[0], p[1], focalX, focalY)
                : cropRect(src.getWidth(), src.getHeight(), p[0], p[1]);
        Bitmap out = Bitmap.createBitmap(p[0], p[1], Bitmap.Config.ARGB_8888);
        out.setDensity(DPI);
        Canvas c = new Canvas(out);
        c.drawColor(bgColor == 0 ? Color.WHITE : bgColor);
        // Intersect the (possibly out-of-bounds) crop rect with the source,
        // and place that piece at the matching spot on the photo.
        float scale = p[0] / r[2];
        float sx0 = Math.max(0f, r[0]), sy0 = Math.max(0f, r[1]);
        float sx1 = Math.min(src.getWidth(), r[0] + r[2]);
        float sy1 = Math.min(src.getHeight(), r[1] + r[3]);
        if (sx1 > sx0 && sy1 > sy0) {
            Rect srcRect = new Rect(Math.round(sx0), Math.round(sy0), Math.round(sx1), Math.round(sy1));
            RectF dstRect = new RectF((sx0 - r[0]) * scale, (sy0 - r[1]) * scale,
                                      (sx1 - r[0]) * scale, (sy1 - r[1]) * scale);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            c.drawBitmap(src, srcRect, dstRect, paint);
        }
        return out;
    }

    /**
     * Build one sheet: {@code count} copies (clamped 1..{@link #perSheet})
     * of the photo tiled on white with the Windows margin/gap and a 2px grey
     * cutting border around each photo (no border for 4x6 full photo).
     *
     * @param photo   upright customer photo (EXIF already applied by caller)
     * @param count   photos on this sheet, e.g. from {@link #allowedCounts}
     * @param sizeKey any alias accepted by {@link #normalizeSize}
     * @param a4      false = 4x6in sheet, true = A4 sheet
     * @param bgColor photo background colour, 0 = white (see {@link #BG_BLUE})
     */
    public static Bitmap buildSheet(Bitmap photo, int count, String sizeKey, boolean a4, int bgColor) {
        return buildSheet(photo, count, sizeKey, a4, bgColor, bgRemover, -1f, -1f);
    }

    /** As {@link #buildSheet(Bitmap, int, String, boolean, int)} with an explicit remover (null = none). */
    public static Bitmap buildSheet(Bitmap photo, int count, String sizeKey, boolean a4, int bgColor,
                                    BgRemover remover) {
        return buildSheet(photo, count, sizeKey, a4, bgColor, remover, -1f, -1f);
    }

    /**
     * As {@link #buildSheet(Bitmap, int, String, boolean, int)} but the crop is
     * centred on a known face centre (fractions of image width/height).
     */
    public static Bitmap buildSheet(Bitmap photo, int count, String sizeKey, boolean a4, int bgColor,
                                    float focalX, float focalY) {
        return buildSheet(photo, count, sizeKey, a4, bgColor, bgRemover, focalX, focalY);
    }

    private static Bitmap buildSheet(Bitmap photo, int count, String sizeKey, boolean a4, int bgColor,
                                     BgRemover remover, float focalX, float focalY) {
        String k = normalizeSize(sizeKey);
        int[] lay = layout(k, a4);
        int n = Math.max(1, Math.min(count, lay[4]));
        Bitmap one = cropPhoto(photo, k, bgColor, remover, focalX, focalY);
        if (k.equals("4x6") && !a4) return one;               // full-bleed single photo
        int[] p = photoSize(k);
        Bitmap sheet = Bitmap.createBitmap(lay[0], lay[1], Bitmap.Config.ARGB_8888);
        sheet.setDensity(DPI);
        Canvas c = new Canvas(sheet);
        c.drawColor(Color.WHITE);
        // Grid centred on the sheet, partial sheets fill from the top row (Windows make_sheets).
        int gw = lay[2] * p[0] + (lay[2] - 1) * GAP;
        int gh = lay[3] * p[1] + (lay[3] - 1) * GAP;
        int ox = (lay[0] - gw) / 2, oy = (lay[1] - gh) / 2;
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        Paint border = new Paint();
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(BORDER);
        border.setColor(BORDER_COLOR);
        for (int i = 0; i < n; i++) {
            int x = ox + (i % lay[2]) * (p[0] + GAP);
            int y = oy + (i / lay[2]) * (p[1] + GAP);
            c.drawBitmap(one, x, y, paint);
            if (!k.equals("4x6")) {
                // 2px border inside the photo edge = cutting guide (Windows _frame)
                c.drawRect(x + BORDER / 2f, y + BORDER / 2f,
                           x + p[0] - BORDER / 2f, y + p[1] - BORDER / 2f, border);
            }
        }
        one.recycle();
        return sheet;
    }

    /**
     * All sheets for a total photo count, split evenly like Windows
     * (12 photos at 8/sheet -&gt; two sheets of 6). Caller recycles bitmaps.
     */
    public static List<Bitmap> buildSheets(Bitmap photo, int totalCount, String sizeKey,
                                           boolean a4, int bgColor) {
        int[] counts = splitCounts(totalCount, perSheet(sizeKey, a4));
        List<Bitmap> out = new ArrayList<Bitmap>(counts.length);
        for (int n : counts) out.add(buildSheet(photo, n, sizeKey, a4, bgColor));
        return out;
    }

    // ------------------------------------------------------------------ saving
    /** Save as JPEG quality 92 (print-ready; no DPI metadata — see class doc). */
    public static void saveJpeg(Bitmap bmp, File file) throws IOException {
        OutputStream out = new FileOutputStream(file);
        try { saveJpeg(bmp, out, 92); } finally { out.close(); }
    }

    public static void saveJpeg(Bitmap bmp, OutputStream out, int quality) throws IOException {
        if (!bmp.compress(Bitmap.CompressFormat.JPEG, Math.max(1, Math.min(100, quality)), out)) {
            throw new IOException("JPEG encode failed");
        }
        out.flush();
    }

    public static void savePng(Bitmap bmp, File file) throws IOException {
        OutputStream out = new FileOutputStream(file);
        try {
            if (!bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                throw new IOException("PNG encode failed");
            }
            out.flush();
        } finally { out.close(); }
    }
}
