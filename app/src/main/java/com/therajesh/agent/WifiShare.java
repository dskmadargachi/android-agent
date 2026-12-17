package com.therajesh.agent;
// Wi-Fi Share (v2.26): send/receive files with the shop PC (Windows Agent)
// and other Android Agents on the same Wi-Fi. No internet, no manual IP.
//
// Protocol (must match Windows Agent):
//   UDP 47831 broadcast discovery:
//     {"app":"rajesh-wifi-share","type":"discover","name":<device>,
//      "platform":"android","id":<uuid>}
//     -> unicast reply
//     {"app":"rajesh-wifi-share","type":"here","name":<device>,
//      "platform":"android","port":47832,"id":<uuid>}
//   Both sides re-announce (discover + here) every 5 s while running, so
//   devices appear automatically with no button press.
//   TCP 47832 transfer:
//     sender -> one JSON header line
//       {"app":"rajesh-wifi-share","name":sender,"file":filename,
//        "size":bytes,"code":"4-digit","sha256":hex}
//     receiver shows Accept/Reject (sender/file/size/code), then replies
//       "OK <offset>\n"  (offset = bytes already held in the .part file,
//                          0 for a fresh file)   or   "NO\n"
//     sender streams the file starting at <offset> (resume), receiver
//     appends to its .part file, verifies SHA-256 of the whole file, only
//     then moves it to Documents/Android Agent/RajeshShare and replies
//       "DONE\n"   (or "ERR sha256\n" after discarding a corrupt .part,
//                   so the sender retries cleanly from 0)
//   Sender auto-retries up to 5 times with backoff on any drop/error
//   (never after an explicit NO). A transfer the owner already accepted
//   auto-resumes without a second popup for 30 minutes.
import android.app.*; import android.content.*; import android.net.Uri;
import android.net.wifi.WifiManager; import android.os.Build;
import android.provider.OpenableColumns;
import org.json.*;
import java.io.*; import java.net.*; import java.security.MessageDigest;
import java.util.*; import java.util.concurrent.*;

public class WifiShare {
  public static final int UDP_PORT = 47831;
  public static final int TCP_PORT = 47832;
  static final String APP = "rajesh-wifi-share";
  static final int ANNOUNCE_MS = 5000;          // auto-connect cadence
  static final long DEVICE_TTL_MS = 16000;      // drop unseen devices
  static final int MAX_RETRIES = 5;             // sender retries after 1st try
  static final long ACCEPT_MEMORY_MS = 30 * 60 * 1000L;
  static final int NOTIF_INCOMING = 47831;
  static final int NOTIF_PROGRESS = 47832;
  static final int NOTIF_DONE = 47833;

  public static class Device {
    public String id = "", name = "", platform = "", ip = "";
    public int port = TCP_PORT; public long lastSeen = 0;
    public String key() { return id.isEmpty() ? ip + ":" + port : id; }
  }
  public static class Incoming {
    public String id, sender, file, code, sha256, ip;
    public long size, offset;
    final CountDownLatch latch = new CountDownLatch(1);
    volatile Boolean decision = null;
  }
  public interface Listener {
    void onDevicesChanged();
    void onProgress(String text, int pct, boolean active);
    /** Return true if a confirm dialog was shown in the foreground UI. */
    boolean onIncoming(Incoming inc);
  }
  public interface SendCallback {
    void onCode(String code);
    void onProgress(String text, int pct);
    void onDone(String summary);
    void onError(String message);
  }

  static Context appCtx;
  static volatile boolean started = false;
  static volatile Listener listener;
  static DatagramSocket udp;
  static ServerSocket tcp;
  static WifiManager.MulticastLock multicastLock;
  static final ConcurrentHashMap<String, Device> devices = new ConcurrentHashMap<>();
  static final ConcurrentHashMap<String, Incoming> pending = new ConcurrentHashMap<>();
  static final Object receiveLock = new Object();   // one receive at a time
  static volatile String lastStatus = "";
  static volatile int lastPct = -1;
  static volatile boolean transferring = false;
  static long lastNotifAt = 0;

  // ================= lifecycle =================
  public static synchronized void start(Context ctx) {
    if (ctx == null) return;
    appCtx = ctx.getApplicationContext();
    if (started) return;
    started = true;
    try { // needed or Android filters broadcast/multicast Wi-Fi packets
      WifiManager wm = (WifiManager) appCtx.getSystemService(Context.WIFI_SERVICE);
      if (wm != null) {
        multicastLock = wm.createMulticastLock("rajesh-wifi-share");
        multicastLock.setReferenceCounted(false);
        multicastLock.acquire();
      }
    } catch (Exception ignored) {}
    Thread u = new Thread(WifiShare::udpLoop, "wifi-share-udp"); u.setDaemon(true); u.start();
    Thread t = new Thread(WifiShare::tcpLoop, "wifi-share-tcp"); t.setDaemon(true); t.start();
    Thread a = new Thread(WifiShare::announceLoop, "wifi-share-announce"); a.setDaemon(true); a.start();
  }
  public static synchronized void stop() {
    started = false;
    try { if (udp != null) udp.close(); } catch (Exception ignored) {}
    try { if (tcp != null) tcp.close(); } catch (Exception ignored) {}
    udp = null; tcp = null;
    try { if (multicastLock != null && multicastLock.isHeld()) multicastLock.release(); }
    catch (Exception ignored) {}
  }
  public static void setListener(Listener l) { listener = l; }
  public static List<Device> devices() {
    List<Device> out = new ArrayList<>(devices.values());
    Collections.sort(out, (a, b) -> a.name.compareToIgnoreCase(b.name));
    return out;
  }
  public static Incoming pendingIncoming(String id) {
    return id == null ? null : pending.get(id);
  }
  public static String deviceName(Context ctx) {
    try {
      String n = android.provider.Settings.Global.getString(
          ctx.getContentResolver(), "device_name");
      if (n != null && !n.trim().isEmpty()) return n.trim();
    } catch (Exception ignored) {}
    String m = Build.MODEL == null ? "Android Phone" : Build.MODEL.trim();
    return m.isEmpty() ? "Android Phone" : m;
  }
  static String deviceId(Context ctx) {
    SharedPreferences sp = ctx.getSharedPreferences("agent", 0);
    String id = sp.getString("wifi_share_id", "");
    if (id.isEmpty()) {
      id = UUID.randomUUID().toString();
      sp.edit().putString("wifi_share_id", id).apply();
    }
    return id;
  }
  public static String localIp() {
    try {
      Enumeration<NetworkInterface> ifs = NetworkInterface.getNetworkInterfaces();
      while (ifs.hasMoreElements()) {
        NetworkInterface ni = ifs.nextElement();
        if (!ni.isUp() || ni.isLoopback()) continue;
        for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
          InetAddress a = ia.getAddress();
          if (a instanceof Inet4Address && a.isSiteLocalAddress())
            return a.getHostAddress();
        }
      }
    } catch (Exception ignored) {}
    return "";
  }

  // ================= UDP discovery / announce =================
  static JSONObject hello(String type) throws Exception {
    JSONObject o = new JSONObject();
    o.put("app", APP); o.put("type", type);
    o.put("name", deviceName(appCtx)); o.put("platform", "android");
    o.put("id", deviceId(appCtx));
    if ("here".equals(type)) o.put("port", TCP_PORT);
    return o;
  }
  static void udpSend(byte[] data, InetAddress addr, int port) {
    try {
      DatagramSocket s = udp;
      if (s != null && !s.isClosed())
        s.send(new DatagramPacket(data, data.length, addr, port));
    } catch (Exception ignored) {}
  }
  /** Broadcast discover + here to 255.255.255.255 and every subnet broadcast. */
  public static void discoverNow() {
    if (appCtx == null) return;
    new Thread(() -> {
      try {
        byte[] discover = hello("discover").toString().getBytes("UTF-8");
        byte[] here = hello("here").toString().getBytes("UTF-8");
        Set<String> targets = new HashSet<>();
        targets.add("255.255.255.255");
        try {
          Enumeration<NetworkInterface> ifs = NetworkInterface.getNetworkInterfaces();
          while (ifs.hasMoreElements()) {
            NetworkInterface ni = ifs.nextElement();
            if (!ni.isUp() || ni.isLoopback()) continue;
            for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
              InetAddress b = ia.getBroadcast();
              if (b != null) targets.add(b.getHostAddress());
            }
          }
        } catch (Exception ignored) {}
        for (String t : targets) {
          InetAddress a = InetAddress.getByName(t);
          udpSend(discover, a, UDP_PORT);
          udpSend(here, a, UDP_PORT);
        }
      } catch (Exception ignored) {}
    }, "wifi-share-discover").start();
  }
  static void announceLoop() {
    while (started) {
      discoverNow();
      long now = System.currentTimeMillis();
      boolean changed = false;
      for (Device d : devices.values())
        if (now - d.lastSeen > DEVICE_TTL_MS) { devices.remove(d.key()); changed = true; }
      if (changed) notifyDevices();
      try { Thread.sleep(ANNOUNCE_MS); } catch (InterruptedException e) { return; }
    }
  }
  static void udpLoop() {
    while (started) {
      try {
        if (udp == null || udp.isClosed()) {
          DatagramSocket s = new DatagramSocket(null);
          s.setReuseAddress(true); s.setBroadcast(true);
          s.bind(new InetSocketAddress(UDP_PORT));
          udp = s;
        }
        byte[] buf = new byte[8192];
        DatagramPacket p = new DatagramPacket(buf, buf.length);
        udp.receive(p);
        String text = new String(p.getData(), p.getOffset(), p.getLength(), "UTF-8");
        JSONObject o = new JSONObject(text);
        if (!APP.equals(o.optString("app"))) continue;
        String id = o.optString("id");
        if (!id.isEmpty() && id.equals(deviceId(appCtx))) continue;  // own echo
        String type = o.optString("type");
        String ip = p.getAddress().getHostAddress();
        if ("discover".equals(type)) {
          // Reply unicast to the sender (its source port, plus the standard
          // discovery port in case it listens there separately).
          byte[] here = hello("here").toString().getBytes("UTF-8");
          udpSend(here, p.getAddress(), p.getPort());
          if (p.getPort() != UDP_PORT) udpSend(here, p.getAddress(), UDP_PORT);
          remember(o, ip, TCP_PORT);
        } else if ("here".equals(type)) {
          remember(o, ip, o.optInt("port", TCP_PORT));
        }
      } catch (Exception e) {
        if (!started) return;
        try { if (udp != null) udp.close(); } catch (Exception ignored) {}
        udp = null;
        try { Thread.sleep(2000); } catch (InterruptedException ie) { return; }
      }
    }
  }
  static void remember(JSONObject o, String ip, int port) {
    Device d = new Device();
    d.id = o.optString("id");
    d.name = o.optString("name", "Device");
    if (d.name.isEmpty()) d.name = "Device";
    d.platform = o.optString("platform", "");
    d.ip = ip; d.port = port <= 0 ? TCP_PORT : port;
    d.lastSeen = System.currentTimeMillis();
    Device old = devices.put(d.key(), d);
    if (old == null || !old.ip.equals(d.ip) || !old.name.equals(d.name))
      notifyDevices();
  }
  static void notifyDevices() {
    Listener l = listener;
    if (l != null) try { l.onDevicesChanged(); } catch (Exception ignored) {}
  }
  static void progress(String text, int pct, boolean active) {
    lastStatus = text; lastPct = pct; transferring = active;
    Listener l = listener;
    if (l != null) try { l.onProgress(text, pct, active); } catch (Exception ignored) {}
    if (!active) {
      try { NotificationManager nm = notifMgr(); if (nm != null) nm.cancel(NOTIF_PROGRESS); }
      catch (Exception ignored) {}
    }
    long now = System.currentTimeMillis();
    if (active && pct >= 0 && now - lastNotifAt > 700) {
      lastNotifAt = now;
      notifyProgress(text, pct);
    }
  }

  // ================= notifications =================
  static NotificationManager notifMgr() {
    NotificationManager nm = (NotificationManager)
        appCtx.getSystemService(Context.NOTIFICATION_SERVICE);
    if (nm != null && Build.VERSION.SDK_INT >= 26) {
      NotificationChannel ch = new NotificationChannel("wifi_share",
          "Wi-Fi Share", NotificationManager.IMPORTANCE_HIGH);
      ch.setDescription("Incoming Wi-Fi Share files and transfer progress");
      nm.createNotificationChannel(ch);
      NotificationChannel low = new NotificationChannel("wifi_share_progress",
          "Wi-Fi Share progress", NotificationManager.IMPORTANCE_LOW);
      nm.createNotificationChannel(low);
    }
    return nm;
  }
  static Notification.Builder notifBuilder() { return notifBuilder("wifi_share"); }
  static Notification.Builder notifBuilder(String channel) {
    return Build.VERSION.SDK_INT >= 26
        ? new Notification.Builder(appCtx, channel)
        : new Notification.Builder(appCtx);
  }
  static void notifyIncoming(Incoming inc) {
    try {
      Intent open = new Intent(appCtx, MainActivity.class);
      open.putExtra("wifi_pending", inc.id);
      open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
      PendingIntent content = PendingIntent.getActivity(appCtx, inc.id.hashCode(), open,
          PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
      Intent acc = new Intent(appCtx, PollService.class);
      acc.setAction("wifi_accept"); acc.putExtra("wifi_id", inc.id);
      Intent rej = new Intent(appCtx, PollService.class);
      rej.setAction("wifi_reject"); rej.putExtra("wifi_id", inc.id);
      PendingIntent pa = PendingIntent.getService(appCtx, inc.id.hashCode() + 1, acc,
          PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
      PendingIntent pr = PendingIntent.getService(appCtx, inc.id.hashCode() + 2, rej,
          PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
      Notification n = notifBuilder()
          .setContentTitle("Wi-Fi Share — incoming file")
          .setContentText(inc.sender + " wants to send " + inc.file
              + " (" + fmtSize(inc.size) + ") · Code " + inc.code)
          .setStyle(new Notification.BigTextStyle().bigText(
              inc.sender + " wants to send:\n" + inc.file + "\n"
              + fmtSize(inc.size) + " · Code " + inc.code
              + (inc.offset > 0 ? "\nResuming — " + fmtSize(inc.offset) + " already received" : "")))
          .setSmallIcon(android.R.drawable.stat_sys_download)
          .setContentIntent(content).setAutoCancel(false).setOngoing(true)
          .addAction(android.R.drawable.ic_menu_send, "Accept", pa)
          .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Reject", pr)
          .build();
      NotificationManager nm = notifMgr();
      if (nm != null) nm.notify(NOTIF_INCOMING, n);
    } catch (Exception ignored) {}
  }
  static void notifyProgress(String text, int pct) {
    try {
      Intent open = new Intent(appCtx, MainActivity.class);
      open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
      PendingIntent content = PendingIntent.getActivity(appCtx, 47830, open,
          PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
      Notification n = notifBuilder("wifi_share_progress")
          .setContentTitle("Wi-Fi Share")
          .setContentText(text)
          .setSmallIcon(android.R.drawable.stat_sys_download)
          .setContentIntent(content).setOngoing(true).setOnlyAlertOnce(true)
          .setProgress(100, Math.max(0, Math.min(100, pct)), pct < 0)
          .build();
      NotificationManager nm = notifMgr();
      if (nm != null) nm.notify(NOTIF_PROGRESS, n);
    } catch (Exception ignored) {}
  }
  static void notifyDone(String text) {
    try {
      NotificationManager nm = notifMgr();
      if (nm == null) return;
      nm.cancel(NOTIF_PROGRESS);
      Intent open = new Intent(appCtx, MainActivity.class);
      open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
      PendingIntent content = PendingIntent.getActivity(appCtx, 47834, open,
          PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
      nm.notify(NOTIF_DONE, notifBuilder()
          .setContentTitle("Wi-Fi Share").setContentText(text)
          .setSmallIcon(android.R.drawable.stat_sys_download_done)
          .setContentIntent(content).setAutoCancel(true).build());
    } catch (Exception ignored) {}
  }
  static void cancelIncomingNotif() {
    try {
      NotificationManager nm = notifMgr();
      if (nm != null) nm.cancel(NOTIF_INCOMING);
    } catch (Exception ignored) {}
  }

  // ================= receiving =================
  public static void decide(String id, boolean accept) {
    Incoming inc = id == null ? null : pending.get(id);
    if (inc == null) return;
    inc.decision = accept;
    inc.latch.countDown();
    cancelIncomingNotif();
  }
  static void tcpLoop() {
    while (started) {
      try {
        if (tcp == null || tcp.isClosed()) {
          ServerSocket s = new ServerSocket();
          s.setReuseAddress(true);
          s.bind(new InetSocketAddress(TCP_PORT), 8);
          tcp = s;
        }
        final Socket sock = tcp.accept();
        Thread t = new Thread(() -> {
          synchronized (receiveLock) { handleReceive(sock); }
        }, "wifi-share-recv");
        t.setDaemon(true); t.start();
      } catch (Exception e) {
        if (!started) return;
        try { if (tcp != null) tcp.close(); } catch (Exception ignored) {}
        tcp = null;
        try { Thread.sleep(2000); } catch (InterruptedException ie) { return; }
      }
    }
  }
  static File partDir() {
    File base = appCtx.getExternalFilesDir(null);
    if (base == null) base = appCtx.getFilesDir();
    File dir = new File(base, "RajeshShareParts");
    dir.mkdirs();
    return dir;
  }
  static String sanitize(String name) {
    String n = name == null ? "file" : name.replace('\\', '/');
    int slash = n.lastIndexOf('/');
    if (slash >= 0) n = n.substring(slash + 1);
    n = n.replaceAll("[^A-Za-z0-9._ ()\\-]", "_").trim();
    if (n.isEmpty() || n.equals(".") || n.equals("..")) n = "file";
    if (n.length() > 120) n = n.substring(n.length() - 120);
    return n;
  }
  static boolean recentlyAccepted(String sha256) {
    if (sha256 == null || sha256.isEmpty()) return false;
    try {
      SharedPreferences sp = appCtx.getSharedPreferences("agent", 0);
      JSONObject o = new JSONObject(sp.getString("wifi_accepted", "{}"));
      return o.optLong(sha256, 0) > System.currentTimeMillis();
    } catch (Exception e) { return false; }
  }
  static void rememberAccepted(String sha256) {
    if (sha256 == null || sha256.isEmpty()) return;
    try {
      SharedPreferences sp = appCtx.getSharedPreferences("agent", 0);
      JSONObject o = new JSONObject(sp.getString("wifi_accepted", "{}"));
      long now = System.currentTimeMillis();
      List<String> dead = new ArrayList<>();
      Iterator<String> it = o.keys();
      while (it.hasNext()) { String k = it.next(); if (o.optLong(k, 0) < now) dead.add(k); }
      for (String k : dead) o.remove(k);
      o.put(sha256, now + ACCEPT_MEMORY_MS);
      sp.edit().putString("wifi_accepted", o.toString()).apply();
    } catch (Exception ignored) {}
  }
  static void handleReceive(Socket sock) {
    Incoming inc = null;
    try {
      sock.setSoTimeout(180000);           // owner may take a while to accept
      sock.setTcpNoDelay(true);
      BufferedInputStream in = new BufferedInputStream(sock.getInputStream(), 65536);
      OutputStream out = sock.getOutputStream();
      String line = readLine(in, 65536);
      if (line == null) return;
      JSONObject h = new JSONObject(line);
      if (!APP.equals(h.optString("app"))) { writeLine(out, "NO"); return; }
      inc = new Incoming();
      inc.id = UUID.randomUUID().toString();
      inc.sender = h.optString("name", "Device");
      inc.file = sanitize(h.optString("file", "file"));
      inc.size = Math.max(0, h.optLong("size", 0));
      inc.code = h.optString("code", "----");
      inc.sha256 = h.optString("sha256", "").toLowerCase(Locale.US).trim();
      inc.ip = sock.getInetAddress() == null ? "" : sock.getInetAddress().getHostAddress();

      // .part identity is the content hash (same file -> same .part, so a
      // reconnect resumes); fall back to name+size for old senders.
      String key = inc.sha256.length() >= 16 ? inc.sha256.substring(0, 32)
          : Integer.toHexString((inc.file + ":" + inc.size).hashCode());
      File part = new File(partDir(), key + "_" + inc.file + ".part");
      long offset = part.exists() ? part.length() : 0;
      if (offset > inc.size) { part.delete(); offset = 0; }
      if (offset == inc.size && inc.size > 0 && !inc.sha256.isEmpty()
          && !inc.sha256.equals(sha256File(part))) {
        part.delete(); offset = 0;          // corrupt complete part: restart
      }
      inc.offset = offset;

      boolean accept;
      if (recentlyAccepted(inc.sha256)) {
        accept = true;                      // auto-resume, no second popup
      } else {
        pending.put(inc.id, inc);
        boolean shown = false;
        Listener l = listener;
        if (l != null) try { shown = l.onIncoming(inc); } catch (Exception ignored) {}
        if (!shown) notifyIncoming(inc);
        boolean answered = inc.latch.await(120, TimeUnit.SECONDS);
        pending.remove(inc.id);
        cancelIncomingNotif();
        accept = answered && Boolean.TRUE.equals(inc.decision);
      }
      if (!accept) { writeLine(out, "NO"); return; }
      rememberAccepted(inc.sha256);
      writeLine(out, "OK " + offset);

      sock.setSoTimeout(60000);             // drop detection while streaming
      long received = offset;
      if (received < inc.size) {
        FileOutputStream fos = new FileOutputStream(part, true);
        try {
          byte[] buf = new byte[65536];
          long sinceSync = 0;
          while (received < inc.size) {
            int want = (int) Math.min(buf.length, inc.size - received);
            int n = in.read(buf, 0, want);
            if (n < 0) break;               // connection dropped mid-file
            fos.write(buf, 0, n);
            received += n; sinceSync += n;
            if (sinceSync >= 4 * 1024 * 1024) { fos.flush(); fos.getFD().sync(); sinceSync = 0; }
            int pct = inc.size == 0 ? 100 : (int) (received * 100 / inc.size);
            progress("Receiving " + inc.file + " from " + inc.sender + " — "
                + pct + "% (" + fmtSize(received) + " / " + fmtSize(inc.size) + ")", pct, true);
          }
          fos.flush(); fos.getFD().sync();
        } finally { fos.close(); }
      }
      if (!part.exists()) part.createNewFile();   // zero-byte file
      if (received < inc.size) {
        // Keep the .part: the sender auto-retries and resumes from here.
        progress("Connection lost receiving " + inc.file + " — "
            + fmtSize(received) + " saved, will resume automatically", -1, false);
        return;
      }
      if (!inc.sha256.isEmpty() && !inc.sha256.equals(sha256File(part))) {
        part.delete();                      // corrupt: force clean re-send
        progress("Checksum mismatch for " + inc.file + " — asking sender to retry", -1, false);
        writeLine(out, "ERR sha256");
        return;
      }
      String where;
      FileInputStream fin = new FileInputStream(part);
      try {
        where = ExternalFiles.saveStream(appCtx, "RajeshShare", inc.file, fin,
            ExternalFiles.mimeOf(inc.file));
      } finally { fin.close(); }
      part.delete();
      writeLine(out, "DONE");
      progress("Received " + inc.file + " — saved to " + where, 100, false);
      notifyDone("Received " + inc.file + " (" + fmtSize(inc.size) + ") — " + where);
    } catch (Exception e) {
      // .part (if any) stays on disk for resume; sender retries by itself.
      if (inc != null)
        progress("Receive interrupted (" + inc.file + ") — will resume automatically", -1, false);
    } finally {
      if (inc != null) pending.remove(inc.id);
      try { sock.close(); } catch (Exception ignored) {}
    }
  }

  // ================= sending =================
  static class Rejected extends Exception { Rejected(String m) { super(m); } }
  public static void sendFiles(final Context ctx, final Device device,
                               final List<Uri> uris, final SendCallback cb) {
    final Context c = ctx.getApplicationContext();
    start(c);
    Thread t = new Thread(() -> {
      String code = String.format(Locale.US, "%04d", new Random().nextInt(10000));
      cb.onCode(code);
      int okCount = 0; String lastError = "";
      for (int i = 0; i < uris.size(); i++) {
        Uri uri = uris.get(i);
        String name = "file"; long size = -1;
        try {
          CursorInfo ci = queryUri(c, uri);
          name = sanitize(ci.name); size = ci.size;
        } catch (Exception ignored) {}
        try {
          sendOne(c, device, uri, name, size, code, i + 1, uris.size(), cb);
          okCount++;
        } catch (Rejected r) {
          lastError = name + " was rejected on " + device.name;
          cb.onProgress(lastError, -1);
          progress(lastError, -1, false);
        } catch (Exception e) {
          lastError = name + " failed: " + e.getMessage();
          cb.onProgress(lastError, -1);
          progress(lastError, -1, false);
        }
      }
      if (okCount == uris.size())
        cb.onDone(uris.size() == 1 ? "Sent 1 file to " + device.name
            : "Sent " + okCount + " files to " + device.name);
      else if (okCount > 0)
        cb.onDone("Sent " + okCount + " of " + uris.size() + " files. " + lastError);
      else cb.onError(lastError.isEmpty() ? "Send failed" : lastError);
    }, "wifi-share-send");
    t.setDaemon(true); t.start();
  }
  static class CursorInfo { String name = "file"; long size = -1; }
  static CursorInfo queryUri(Context c, Uri uri) {
    CursorInfo ci = new CursorInfo();
    android.database.Cursor cur = null;
    try {
      cur = c.getContentResolver().query(uri, null, null, null, null);
      if (cur != null && cur.moveToFirst()) {
        int ni = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME);
        int si = cur.getColumnIndex(OpenableColumns.SIZE);
        if (ni >= 0 && !cur.isNull(ni)) ci.name = cur.getString(ni);
        if (si >= 0 && !cur.isNull(si)) ci.size = cur.getLong(si);
      }
    } catch (Exception ignored) {}
    finally { if (cur != null) cur.close(); }
    if (ci.name == null || ci.name.isEmpty()) ci.name = "file";
    return ci;
  }
  static void sendOne(Context c, Device device, Uri uri, String name, long knownSize,
                      String code, int index, int total, SendCallback cb) throws Exception {
    // First pass: SHA-256 + true size, streamed (works for any picked file).
    cb.onProgress("Preparing " + name + "…", -1);
    MessageDigest md = MessageDigest.getInstance("SHA-256");
    long size = 0;
    InputStream hin = c.getContentResolver().openInputStream(uri);
    if (hin == null) throw new IOException("Cannot open file");
    try {
      byte[] buf = new byte[65536]; int n;
      while ((n = hin.read(buf)) > 0) { md.update(buf, 0, n); size += n; }
    } finally { hin.close(); }
    String sha = hex(md.digest());

    Exception last = null;
    for (int attempt = 0; attempt <= MAX_RETRIES; attempt++) {
      if (attempt > 0) {
        long wait = Math.min(30000, 2000L << (attempt - 1));  // 2,4,8,16,30 s
        cb.onProgress("Connection lost. Retrying " + name + " in " + (wait / 1000)
            + "s (" + attempt + "/" + MAX_RETRIES + ") — will resume, not restart", -1);
        Thread.sleep(wait);
        refreshDevice(device);              // IP may have changed meanwhile
      }
      try {
        attemptSend(c, device, uri, name, size, sha, code, index, total, cb);
        return;
      } catch (Rejected r) {
        throw r;                            // owner said NO: never auto-retry
      } catch (Exception e) {
        last = e;
      }
    }
    throw last == null ? new IOException("Send failed") : last;
  }
  static void refreshDevice(Device device) {
    discoverNow();
    for (Device d : devices.values())
      if (!device.id.isEmpty() && device.id.equals(d.id)) {
        device.ip = d.ip; device.port = d.port;
        return;
      }
    for (Device d : devices.values())
      if (device.name.equals(d.name)) {
        device.ip = d.ip; device.port = d.port; device.id = d.id;
        return;
      }
  }
  static void attemptSend(Context c, Device device, Uri uri, String name, long size,
                          String sha, String code, int index, int total,
                          SendCallback cb) throws Exception {
    Socket sock = new Socket();
    try {
      sock.connect(new InetSocketAddress(device.ip, device.port), 10000);
      sock.setTcpNoDelay(true);
      sock.setSoTimeout(150000);            // waiting for Accept/Reject
      OutputStream out = new BufferedOutputStream(sock.getOutputStream(), 65536);
      BufferedInputStream in = new BufferedInputStream(sock.getInputStream(), 8192);
      JSONObject h = new JSONObject();
      h.put("app", APP); h.put("name", deviceName(c)); h.put("file", name);
      h.put("size", size); h.put("code", code); h.put("sha256", sha);
      out.write((h.toString() + "\n").getBytes("UTF-8")); out.flush();
      cb.onProgress("Waiting for " + device.name + " to accept " + name
          + " (code " + code + ")…", -1);
      String reply = readLine(in, 4096);
      if (reply == null) throw new IOException("No reply from " + device.name);
      reply = reply.trim();
      if (reply.equals("NO")) throw new Rejected("rejected");
      if (!reply.startsWith("OK")) throw new IOException("Receiver said: " + reply);
      long offset = 0;
      String[] parts = reply.split("\\s+");
      if (parts.length > 1) {
        try { offset = Long.parseLong(parts[1]); } catch (Exception ignored) {}
      }
      if (offset < 0 || offset > size) throw new IOException("Bad resume offset " + offset);
      if (offset > 0)
        cb.onProgress("Resuming " + name + " from " + fmtSize(offset)
            + " / " + fmtSize(size), size == 0 ? 100 : (int) (offset * 100 / size));

      InputStream fin = c.getContentResolver().openInputStream(uri);
      if (fin == null) throw new IOException("Cannot open file");
      try {
        skipFully(fin, offset);
        byte[] buf = new byte[65536];
        long sent = offset; int lastPct = -1;
        int n;
        while ((n = fin.read(buf)) > 0) {
          out.write(buf, 0, n);
          sent += n;
          int pct = size == 0 ? 100 : (int) (sent * 100 / size);
          if (pct != lastPct) {
            lastPct = pct;
            String label = (total > 1 ? "(" + index + "/" + total + ") " : "")
                + "Sending " + name + " to " + device.name + " — " + pct
                + "% (" + fmtSize(sent) + " / " + fmtSize(size) + ")";
            cb.onProgress(label, pct);
            progress(label, pct, true);
          }
        }
        out.flush();
      } finally { fin.close(); }
      sock.setSoTimeout(180000);            // receiver verifies SHA-256 + saves
      String done = readLine(in, 4096);
      if (done == null) throw new IOException("Connection lost before DONE");
      done = done.trim();
      if (!done.equals("DONE")) throw new IOException("Receiver said: " + done);
      progress("Sent " + name + " to " + device.name, 100, false);
    } finally {
      try { sock.close(); } catch (Exception ignored) {}
    }
  }
  static void skipFully(InputStream in, long bytes) throws IOException {
    long left = bytes;
    byte[] buf = new byte[65536];
    while (left > 0) {
      long skipped = in.skip(left);
      if (skipped > 0) { left -= skipped; continue; }
      int n = in.read(buf, 0, (int) Math.min(buf.length, left));
      if (n < 0) throw new EOFException("File shorter than resume offset");
      left -= n;
    }
  }

  // ================= small helpers =================
  static String readLine(InputStream in, int max) throws IOException {
    ByteArrayOutputStream b = new ByteArrayOutputStream();
    int ch;
    while ((ch = in.read()) >= 0) {
      if (ch == '\n') break;
      if (ch != '\r') b.write(ch);
      if (b.size() > max) throw new IOException("Line too long");
    }
    if (ch < 0 && b.size() == 0) return null;
    return new String(b.toByteArray(), "UTF-8");
  }
  static void writeLine(OutputStream out, String s) throws IOException {
    out.write((s + "\n").getBytes("UTF-8")); out.flush();
  }
  static String hex(byte[] data) {
    StringBuilder sb = new StringBuilder(data.length * 2);
    for (byte v : data) sb.append(String.format(Locale.US, "%02x", v & 0xff));
    return sb.toString();
  }
  static String sha256File(File f) throws Exception {
    MessageDigest md = MessageDigest.getInstance("SHA-256");
    FileInputStream in = new FileInputStream(f);
    try {
      byte[] buf = new byte[65536]; int n;
      while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
    } finally { in.close(); }
    return hex(md.digest());
  }
  public static String fmtSize(long bytes) {
    if (bytes < 1024) return bytes + " B";
    if (bytes < 1024 * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
    if (bytes < 1024L * 1024 * 1024)
      return String.format(Locale.US, "%.1f MB", bytes / 1048576.0);
    return String.format(Locale.US, "%.2f GB", bytes / 1073741824.0);
  }
}
