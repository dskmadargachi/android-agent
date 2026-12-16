package com.therajesh.agent;
import android.content.*; import android.net.Uri; import android.os.*; import android.provider.MediaStore;
import java.io.*;
/** Saves order files to visible storage: Documents/Android Agent (scoped
 *  storage via MediaStore, no permission needed on Android 10+). */
public class ExternalFiles {
  public static String save(Context ctx, String name, byte[] data, String mime) throws Exception {
    String safe = name.replaceAll("[^A-Za-z0-9._-]", "_");
    if (Build.VERSION.SDK_INT >= 29) {
      ContentValues v = new ContentValues();
      v.put(MediaStore.MediaColumns.DISPLAY_NAME, safe);
      v.put(MediaStore.MediaColumns.MIME_TYPE, mime == null ? "application/octet-stream" : mime);
      v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOCUMENTS + "/Android Agent");
      Uri uri = ctx.getContentResolver().insert(MediaStore.Files.getContentUri("external"), v);
      if (uri == null) throw new IOException("MediaStore insert failed");
      OutputStream out = ctx.getContentResolver().openOutputStream(uri);
      out.write(data); out.close();
      return "Documents/Android Agent/" + safe;
    }
    File dir = new File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "Android Agent");
    dir.mkdirs(); File f = new File(dir, safe);
    FileOutputStream out = new FileOutputStream(f); out.write(data); out.close();
    return f.getAbsolutePath();
  }
  public static String mimeOf(String name) {
    String n = name.toLowerCase();
    if (n.endsWith(".pdf")) return "application/pdf";
    if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
    if (n.endsWith(".png")) return "image/png";
    if (n.endsWith(".webp")) return "image/webp";
    return "application/octet-stream";
  }
  /** Move files Node dropped in node-bridge/incoming into Documents/Android Agent. */
  public static int sweepIncoming(Context ctx) {
    File dir = new File(new File(ctx.getFilesDir(), "node-bridge"), "incoming");
    File[] files = dir.listFiles(); if (files == null) return 0; int saved = 0;
    for (File f : files) {
      if (!f.isFile() || f.getName().endsWith(".part")) continue;
      try {
        byte[] data = new byte[(int) f.length()];
        FileInputStream in = new FileInputStream(f); int off = 0, n;
        while ((n = in.read(data, off, data.length - off)) > 0) off += n; in.close();
        save(ctx, f.getName(), data, mimeOf(f.getName())); f.delete(); saved++;
      } catch (Exception e) { /* keep file, retry next sweep */ }
    }
    return saved;
  }
}
