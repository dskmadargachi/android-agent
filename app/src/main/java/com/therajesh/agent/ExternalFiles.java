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
  /** Streamed save into Documents/Android Agent/<subfolder> (Wi-Fi Share
   *  receives can be large — never load them into memory). */
  public static String saveStream(Context ctx, String subfolder, String name,
                                  InputStream in, String mime) throws Exception {
    // Keep Unicode (e.g. Bengali customer filenames); strip only path and
    // filesystem-hostile characters.
    String safe = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
    if (safe.isEmpty() || safe.equals(".") || safe.equals("..")) safe = "file";
    if (Build.VERSION.SDK_INT >= 29) {
      ContentValues v = new ContentValues();
      v.put(MediaStore.MediaColumns.DISPLAY_NAME, safe);
      v.put(MediaStore.MediaColumns.MIME_TYPE, mime == null ? "application/octet-stream" : mime);
      v.put(MediaStore.MediaColumns.RELATIVE_PATH,
          Environment.DIRECTORY_DOCUMENTS + "/Android Agent/" + subfolder);
      Uri uri = ctx.getContentResolver().insert(MediaStore.Files.getContentUri("external"), v);
      if (uri == null) throw new IOException("MediaStore insert failed");
      OutputStream out = ctx.getContentResolver().openOutputStream(uri);
      if (out == null) throw new IOException("MediaStore open failed");
      byte[] buf = new byte[65536]; int n;
      while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
      out.close();
      return "Documents/Android Agent/" + subfolder + "/" + safe;
    }
    File dir = new File(new File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS),
        "Android Agent"), subfolder);
    dir.mkdirs();
    File f = new File(dir, safe);
    for (int i = 1; f.exists(); i++) {
      int dot = safe.lastIndexOf('.');
      f = new File(dir, dot > 0 ? safe.substring(0, dot) + " (" + i + ")" + safe.substring(dot)
          : safe + " (" + i + ")");
    }
    FileOutputStream out = new FileOutputStream(f);
    byte[] buf = new byte[65536]; int n;
    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    out.close();
    return f.getAbsolutePath();
  }
  public static String mimeOf(String name) {
    String n = name.toLowerCase();
    if (n.endsWith(".pdf")) return "application/pdf";
    if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
    if (n.endsWith(".png")) return "image/png";
    if (n.endsWith(".webp")) return "image/webp";
    if (n.endsWith(".gif")) return "image/gif";
    if (n.endsWith(".mp4")) return "video/mp4";
    if (n.endsWith(".mp3")) return "audio/mpeg";
    if (n.endsWith(".zip")) return "application/zip";
    if (n.endsWith(".txt")) return "text/plain";
    if (n.endsWith(".doc") || n.endsWith(".docx")) return "application/msword";
    if (n.endsWith(".xls") || n.endsWith(".xlsx")) return "application/vnd.ms-excel";
    if (n.endsWith(".apk")) return "application/vnd.android.package-archive";
    return "application/octet-stream";
  }
  /** V2.41: WhatsApp files stay app-private (node-bridge/incoming-private);
   *  cert/SVMCM papers must not land in shared Documents. Only files Node
   *  moved to incoming-export (Worker-flagged print orders) are swept into
   *  Documents/Android Agent. Private + legacy incoming copies are pruned
   *  after 7 days so they cannot grow forever. Printing never read the
   *  Documents copy - PollService prints the server order file. */
  public static int sweepIncoming(Context ctx) {
    File bridge = new File(ctx.getFilesDir(), "node-bridge");
    pruneOld(new File(bridge, "incoming-private"));
    pruneOld(new File(bridge, "incoming"));   // legacy v2.40 drop folder
    File dir = new File(bridge, "incoming-export");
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
  private static void pruneOld(File dir) {
    File[] files = dir.listFiles(); if (files == null) return;
    long cutoff = System.currentTimeMillis() - 7L * 24 * 3600 * 1000;
    for (File f : files) if (f.isFile() && f.lastModified() < cutoff) f.delete();
  }
}
