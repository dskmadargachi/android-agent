package com.therajesh.agent;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

/**
 * v2.32 blank-photo fix: a customer photo (WhatsApp image or document -
 * JPEG, PNG, WebP, HEIC...) must NEVER go to the printer as raw bytes with
 * an "image/jpeg" label. Printers that cannot decode the real format emit a
 * BLANK page and still accept the job, so the order looked printed.
 * Decode here, turn upright (EXIF), flatten transparency on white, cap the
 * size, and re-encode as a plain baseline JPEG every printer understands.
 * Unreadable photos throw a clear error instead of blank paper.
 */
public final class ImagePrint {
    private ImagePrint() {}

    public static boolean isPdf(byte[] data) {
        return data != null && data.length > 4
                && data[0] == '%' && data[1] == 'P' && data[2] == 'D' && data[3] == 'F';
    }

    public static byte[] normalizeJpeg(byte[] data) throws Exception {
        if (data == null || data.length == 0) throw new Exception("Photo file is empty - ask the customer to resend it");
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0)
            throw new Exception("Photo could not be read - ask the customer to resend it as JPG/PNG");
        int sample = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 2480) sample *= 2;
        BitmapFactory.Options bo = new BitmapFactory.Options();
        bo.inSampleSize = sample;
        Bitmap bmp = BitmapFactory.decodeByteArray(data, 0, data.length, bo);
        if (bmp == null) throw new Exception("Photo could not be read - ask the customer to resend it as JPG/PNG");
        int rot = 0;
        try { rot = PassportSheet.exifRotationDegrees(new ByteArrayInputStream(data)); } catch (Exception e) {}
        if (rot != 0) bmp = PassportSheet.rotate(bmp, rot);
        if (Math.max(bmp.getWidth(), bmp.getHeight()) > 2480) {
            float sc = 2480f / Math.max(bmp.getWidth(), bmp.getHeight());
            bmp = Bitmap.createScaledBitmap(bmp, Math.max(1, Math.round(bmp.getWidth() * sc)),
                    Math.max(1, Math.round(bmp.getHeight() * sc)), true);
        }
        Bitmap flat = Bitmap.createBitmap(bmp.getWidth(), bmp.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(flat);
        cv.drawColor(Color.WHITE);              // transparency prints white, never blank/black
        cv.drawBitmap(bmp, 0, 0, null);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!flat.compress(Bitmap.CompressFormat.JPEG, 92, out) || out.size() == 0)
            throw new Exception("Photo could not be prepared for printing");
        return out.toByteArray();
    }
}
