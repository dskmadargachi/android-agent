package com.therajesh.agent;
import android.graphics.*; import android.graphics.pdf.PdfDocument;
import java.io.*; import java.util.*;
// Scanner + ID/PVC sheet helpers (native, on-device).
public class Tools {
  // Document enhance: grayscale + contrast stretch (clean scan look).
  public static Bitmap enhance(Bitmap src, boolean bw) {
    Bitmap out = Bitmap.createBitmap(src.getWidth(), src.getHeight(), Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(out); Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    ColorMatrix m = new ColorMatrix();
    if (bw) m.setSaturation(0);
    float contrast = 1.25f, bright = -18f;
    ColorMatrix cm = new ColorMatrix(new float[]{
      contrast,0,0,0,bright, 0,contrast,0,0,bright, 0,0,contrast,0,bright, 0,0,0,1,0});
    m.postConcat(cm);
    p.setColorFilter(new ColorMatrixColorFilter(m));
    c.drawBitmap(src, 0, 0, p);
    return out;
  }
  public static File makePdf(List<Bitmap> pages, File out) throws Exception {
    PdfDocument doc = new PdfDocument();
    int i = 1;
    for (Bitmap b : pages) {
      PdfDocument.Page page = doc.startPage(new PdfDocument.PageInfo.Builder(595, 842, i++).create());
      Canvas cv = page.getCanvas(); cv.drawColor(Color.WHITE);
      float sc = Math.min(595f / b.getWidth(), 842f / b.getHeight());
      float w = b.getWidth() * sc, h = b.getHeight() * sc;
      cv.drawBitmap(b, null, new RectF((595 - w) / 2, (842 - h) / 2, (595 + w) / 2, (842 + h) / 2), null);
      doc.finishPage(page);
    }
    FileOutputStream fo = new FileOutputStream(out); doc.writeTo(fo); fo.close(); doc.close();
    return out;
  }
  // ID/PVC sheet: card 85.6x54mm on A4 (2480x3508 @300dpi), front+back pairs.
  public static Bitmap idSheet(Bitmap front, Bitmap back, int pairs) {
    int W = 2480, H = 3508, cw = 1011, ch = 638; // 85.6x54mm @300dpi
    Bitmap sheet = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(sheet); c.drawColor(Color.WHITE);
    Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    border.setStyle(Paint.Style.STROKE); border.setColor(0xFFCCCCCC); border.setStrokeWidth(3);
    int x0 = (W - cw * 2 - 60) / 2, y = 140;
    for (int i = 0; i < pairs && y + ch < H - 100; i++) {
      drawCard(c, front, x0, y, cw, ch); c.drawRect(x0, y, x0 + cw, y + ch, border);
      if (back != null) { drawCard(c, back, x0 + cw + 60, y, cw, ch);
        c.drawRect(x0 + cw + 60, y, x0 + cw * 2 + 60, y + ch, border); }
      y += ch + 70;
    }
    return sheet;
  }
  static void drawCard(Canvas c, Bitmap b, int x, int y, int w, int h) {
    if (b == null) return;
    // cover-crop to card aspect
    float target = (float) w / h, src = (float) b.getWidth() / b.getHeight();
    Rect s;
    if (src > target) { int sw = (int) (b.getHeight() * target);
      s = new Rect((b.getWidth() - sw) / 2, 0, (b.getWidth() + sw) / 2, b.getHeight()); }
    else { int sh = (int) (b.getWidth() / target);
      s = new Rect(0, (b.getHeight() - sh) / 2, b.getWidth(), (b.getHeight() + sh) / 2); }
    c.drawBitmap(b, s, new Rect(x, y, x + w, y + h), null);
  }
}
