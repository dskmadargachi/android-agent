package com.therajesh.agent;
// Customer Receive (v2.28; customer page redesigned v2.29 to match
// rajeshshop.in/wifi — cream/ink/orange #EA580C, Bengali + English): a tiny local HTTP server on the shop Wi-Fi so a
// customer can scan the QR shown in Tools -> Wi-Fi Share (or sent through the
// counter via the presence heartbeat's wifi_send URL) and upload files
// straight from their phone browser — no internet, no app, no WhatsApp.
//   GET  /?t=<token>                 Bengali + English upload page
//   POST /upload?t=<token>&name=<f>  raw file body (page sends files one by
//                                    one with per-file progress)
// Files save to Documents/Android Agent/RajeshShare/Customer.
// Safety: per-start random token (constant-time compared), filename
// sanitised (Bengali names kept), no file-size limit (streamed in 64 KB chunks,
// never held in RAM; phone storage is the only limit), 50 files per session,
// max 4 uploads at once, LAN only by construction (no port forwarding).
// The HTTP core is Android-free (sink/events interfaces) so it can be
// exercised on the JVM with curl; the Android wrapper below adds storage,
// notifications and the UI listener.
import android.app.*; import android.content.*; import android.os.Build;
import java.io.*; import java.net.*; import java.security.SecureRandom;
import java.util.*; import java.util.concurrent.Semaphore;

public class CustomerReceive {
  public static final int PORT = 47833;
  public static final int MAX_FILES = 50;
  static final int NOTIF_PROGRESS = 47840;
  static final int NOTIF_DONE = 47841;

  public interface Listener { void onStatus(String text, int pct, boolean active); }
  static volatile Listener listener;
  public static void setListener(Listener l) { listener = l; }

  static Context appCtx;
  static volatile Core core;
  static volatile String lastStatus = "";
  static volatile int receivedCount = 0;
  static long lastNotifAt = 0;

  // ================= Android wrapper =================
  static boolean autoStarted = false;
  /** Auto-start once per process (PollService). If the owner taps Stop in
   *  the card it stays stopped until Start / app restart — PollService
   *  onStartCommand fires on every tab switch and must not undo the Stop. */
  public static synchronized void startAuto(Context ctx) {
    if (autoStarted) return;
    autoStarted = true;
    start(ctx);
  }
  public static synchronized void start(Context ctx) {
    if (ctx == null) return;
    appCtx = ctx.getApplicationContext();
    if (core != null && core.isRunning()) return;
    final Context c = appCtx;
    Core created = new Core(PORT, newToken(),
        new File(c.getCacheDir(), "customer-receive"),
        new Core.Sink() {
          public String save(String name, File temp) throws Exception {
            FileInputStream in = new FileInputStream(temp);
            try {
              return ExternalFiles.saveStream(c, "RajeshShare/Customer", name, in,
                  ExternalFiles.mimeOf(name));
            } finally { in.close(); }
          }
        },
        new Core.Events() {
          public void onProgress(String name, long done, long total) {
            int pct = total <= 0 ? 100 : (int) (done * 100 / total);
            status("Receiving customer file " + name + " — " + pct + "% ("
                + WifiShare.fmtSize(done) + " / " + WifiShare.fmtSize(total) + ")",
                pct, true);
          }
          public void onComplete(String name, long size, String where) {
            receivedCount++;
            String text = "\u2713 Complete \u2014 100% \u00b7 Customer file " + name
                + " (" + WifiShare.fmtSize(size) + ") saved to " + where;
            status(text, 100, false);
            notifyDone(text);
          }
          public void onError(String message) { status(message, -1, false); }
        });
    try {
      created.start();
      core = created;
      if (lastStatus.isEmpty())
        lastStatus = "Ready — customer scans the QR on the same Wi-Fi.";
    } catch (Exception e) {
      core = null;
      lastStatus = "Customer Receive could not start (port " + PORT + " busy?)";
    }
  }
  /** Stop and forget the token; the next start issues a fresh QR/link. */
  public static synchronized void stop() {
    Core c = core; core = null;
    if (c != null) c.stop();
    lastStatus = "Stopped — tap Start to show a new QR.";
    Listener l = listener;
    if (l != null) try { l.onStatus(lastStatus, -1, false); } catch (Exception ignored) {}
  }
  public static boolean isRunning() { Core c = core; return c != null && c.isRunning(); }
  /** LAN upload URL for the QR and the presence heartbeat (wifi_send).
   *  Empty when stopped or when the phone has no Wi-Fi IP. */
  public static String url() {
    Core c = core;
    if (c == null || !c.isRunning()) return "";
    String ip = WifiShare.localIp();
    if (ip.isEmpty()) return "";
    return "http://" + ip + ":" + PORT + "/?t=" + c.token;
  }
  static String newToken() {
    byte[] b = new byte[12];               // 96-bit token, 24 hex chars
    new SecureRandom().nextBytes(b);
    StringBuilder s = new StringBuilder();
    for (byte v : b) s.append(String.format(Locale.US, "%02x", v & 0xff));
    return s.toString();
  }
  static void status(String text, int pct, boolean active) {
    lastStatus = text;
    Listener l = listener;
    if (l != null) try { l.onStatus(text, pct, active); } catch (Exception ignored) {}
    long now = System.currentTimeMillis();
    if (active && pct >= 0 && now - lastNotifAt > 700) {
      lastNotifAt = now;
      notifyProgress(text, pct);
    }
    if (!active) {
      try {
        NotificationManager nm = notifMgr();
        if (nm != null) nm.cancel(NOTIF_PROGRESS);
      } catch (Exception ignored) {}
    }
  }
  static NotificationManager notifMgr() {
    if (appCtx == null) return null;
    NotificationManager nm = (NotificationManager)
        appCtx.getSystemService(Context.NOTIFICATION_SERVICE);
    if (nm != null && Build.VERSION.SDK_INT >= 26) {
      NotificationChannel ch = new NotificationChannel("customer_receive",
          "Customer Receive", NotificationManager.IMPORTANCE_HIGH);
      ch.setDescription("Files received from customers on the shop Wi-Fi");
      nm.createNotificationChannel(ch);
      nm.createNotificationChannel(new NotificationChannel("customer_receive_progress",
          "Customer Receive progress", NotificationManager.IMPORTANCE_LOW));
    }
    return nm;
  }
  static Notification.Builder builder(String channel) {
    return Build.VERSION.SDK_INT >= 26
        ? new Notification.Builder(appCtx, channel)
        : new Notification.Builder(appCtx);
  }
  static PendingIntent openIntent(int code, boolean folder) {
    Intent i = new Intent(appCtx, MainActivity.class);
    i.putExtra("wifi_open", true);
    if (folder) {
      i.putExtra("wifi_open_folder", true);
      i.putExtra("wifi_folder", "RajeshShare/Customer");
    }
    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    return PendingIntent.getActivity(appCtx, code, i,
        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
  }
  static void notifyProgress(String text, int pct) {
    try {
      NotificationManager nm = notifMgr(); if (nm == null) return;
      nm.notify(NOTIF_PROGRESS, builder("customer_receive_progress")
          .setContentTitle("Customer Receive").setContentText(text)
          .setSmallIcon(android.R.drawable.stat_sys_download)
          .setContentIntent(openIntent(47842, false))
          .setOngoing(true).setOnlyAlertOnce(true)
          .setProgress(100, Math.max(0, Math.min(100, pct)), pct < 0).build());
    } catch (Exception ignored) {}
  }
  static void notifyDone(String text) {
    try {
      NotificationManager nm = notifMgr(); if (nm == null) return;
      nm.cancel(NOTIF_PROGRESS);
      nm.notify(NOTIF_DONE, builder("customer_receive")
          .setContentTitle("Customer Receive — Complete 100%").setContentText(text)
          .setStyle(new Notification.BigTextStyle().bigText(text))
          .setSmallIcon(android.R.drawable.stat_sys_download_done)
          .setContentIntent(openIntent(47843, false)).setAutoCancel(true)
          .addAction(android.R.drawable.ic_menu_view, "Open Folder",
              openIntent(47844, true))
          .build());
    } catch (Exception ignored) {}
  }

  // ================= HTTP core (Android-free, JVM-testable) =================
  public static class Core {
    public interface Sink { String save(String name, File temp) throws Exception; }
    public interface Events {
      void onProgress(String name, long done, long total);
      void onComplete(String name, long size, String where);
      void onError(String message);
    }
    final int port; final String token; final File tempDir;
    final Sink sink; final Events events;
    volatile ServerSocket server;
    volatile boolean running = false;
    final Semaphore uploadSlots = new Semaphore(4);
    final java.util.concurrent.atomic.AtomicInteger accepted =
        new java.util.concurrent.atomic.AtomicInteger(0);

    public Core(int port, String token, File tempDir, Sink sink, Events events) {
      this.port = port; this.token = token; this.tempDir = tempDir;
      this.sink = sink; this.events = events;
    }
    public boolean isRunning() { return running && server != null && !server.isClosed(); }
    public synchronized void start() throws IOException {
      if (isRunning()) return;
      tempDir.mkdirs();
      ServerSocket s = new ServerSocket();
      s.setReuseAddress(true);
      s.bind(new InetSocketAddress(port), 16);
      server = s; running = true;
      Thread t = new Thread(new Runnable() {
        public void run() { acceptLoop(); }
      }, "customer-receive");
      t.setDaemon(true); t.start();
    }
    public synchronized void stop() {
      running = false;
      try { if (server != null) server.close(); } catch (Exception ignored) {}
      server = null;
    }
    void acceptLoop() {
      while (running) {
        try {
          final Socket sock = server.accept();
          Thread t = new Thread(new Runnable() {
            public void run() { handle(sock); }
          }, "customer-receive-conn");
          t.setDaemon(true); t.start();
        } catch (Exception e) {
          if (!running) return;
          try { Thread.sleep(500); } catch (InterruptedException ie) { return; }
        }
      }
    }
    void handle(Socket sock) {
      try {
        sock.setSoTimeout(120000);
        sock.setTcpNoDelay(true);
        BufferedInputStream in = new BufferedInputStream(sock.getInputStream(), 65536);
        OutputStream out = new BufferedOutputStream(sock.getOutputStream(), 16384);
        String requestLine = readLine(in, 8192);
        if (requestLine == null) return;
        String[] parts = requestLine.split(" ");
        if (parts.length < 2) { respond(out, 400, "text/plain", "Bad request"); return; }
        String method = parts[0], target = parts[1];
        Map<String, String> headers = new HashMap<>();
        String line;
        int headerBytes = 0;
        while ((line = readLine(in, 8192)) != null && !line.isEmpty()) {
          headerBytes += line.length();
          if (headerBytes > 32768) { respond(out, 431, "text/plain", "Headers too large"); return; }
          int colon = line.indexOf(':');
          if (colon > 0) headers.put(line.substring(0, colon).trim().toLowerCase(Locale.US),
              line.substring(colon + 1).trim());
        }
        String path = target, query = "";
        int q = target.indexOf('?');
        if (q >= 0) { path = target.substring(0, q); query = target.substring(q + 1); }
        Map<String, String> params = parseQuery(query);

        if ("/favicon.ico".equals(path)) { respond(out, 204, "text/plain", ""); return; }
        if (!tokenOk(params.get("t"))) {
          respond(out, 403, "text/html; charset=utf-8", deniedPage());
          return;
        }
        if ("GET".equals(method) && ("/".equals(path) || "/index.html".equals(path))) {
          respond(out, 200, "text/html; charset=utf-8", uploadPage());
        } else if ("POST".equals(method) && "/upload".equals(path)) {
          handleUpload(in, out, headers, params);
        } else {
          respond(out, 404, "text/plain; charset=utf-8", "Not found");
        }
      } catch (Exception ignored) {
        // Client went away mid-request; nothing to salvage.
      } finally {
        try { sock.close(); } catch (Exception ignored) {}
      }
    }
    void handleUpload(BufferedInputStream in, OutputStream out,
                      Map<String, String> headers, Map<String, String> params)
        throws Exception {
      String name = sanitize(params.get("name"));
      long length;
      try { length = Long.parseLong(headers.get("content-length")); }
      catch (Exception e) { respond(out, 411, "text/plain", "Content-Length required"); return; }
      if (length < 0) { respond(out, 400, "text/plain", "Bad length"); return; }
      if (accepted.get() >= MAX_FILES) {
        respond(out, 429, "application/json",
            "{\"ok\":false,\"error\":\"Too many files — please ask at the counter\"}");
        return;
      }
      if (!uploadSlots.tryAcquire()) {
        respond(out, 503, "application/json",
            "{\"ok\":false,\"error\":\"Busy — try again in a moment\"}");
        return;
      }
      File temp = null;
      try {
        String expect = headers.get("expect");
        if (expect != null && expect.toLowerCase(Locale.US).contains("100-continue")) {
          out.write("HTTP/1.1 100 Continue\r\n\r\n".getBytes("UTF-8"));
          out.flush();
        }
        tempDir.mkdirs();
        temp = File.createTempFile("cust-", ".part", tempDir);
        long done = 0; int lastPct = -1;
        FileOutputStream fos = new FileOutputStream(temp);
        try {
          byte[] buf = new byte[65536];
          while (done < length) {
            int want = (int) Math.min(buf.length, length - done);
            int n = in.read(buf, 0, want);
            if (n < 0) throw new EOFException("Upload interrupted");
            fos.write(buf, 0, n);
            done += n;
            int pct = length == 0 ? 100 : (int) (done * 100 / length);
            if (pct != lastPct) { lastPct = pct; events.onProgress(name, done, length); }
          }
          fos.flush(); fos.getFD().sync();
        } finally { fos.close(); }
        String where = sink.save(name, temp);
        accepted.incrementAndGet();
        events.onComplete(name, length, where);
        respond(out, 200, "application/json; charset=utf-8",
            "{\"ok\":true,\"name\":" + jsonString(name)
                + ",\"saved\":" + jsonString(where) + "}");
      } catch (Exception e) {
        events.onError("Customer upload interrupted (" + name + ") — ask them to send again");
        try {
          respond(out, 500, "application/json",
              "{\"ok\":false,\"error\":\"Upload failed — please try again\"}");
        } catch (Exception ignored) {}
      } finally {
        uploadSlots.release();
        if (temp != null) try { temp.delete(); } catch (Exception ignored) {}
      }
    }
    boolean tokenOk(String given) {
      if (given == null || given.length() != token.length()) return false;
      int diff = 0;
      for (int i = 0; i < token.length(); i++) diff |= given.charAt(i) ^ token.charAt(i);
      return diff == 0;
    }
    static Map<String, String> parseQuery(String query) {
      Map<String, String> map = new HashMap<>();
      if (query == null || query.isEmpty()) return map;
      for (String pair : query.split("&")) {
        int eq = pair.indexOf('=');
        try {
          if (eq < 0) map.put(URLDecoder.decode(pair, "UTF-8"), "");
          else map.put(URLDecoder.decode(pair.substring(0, eq), "UTF-8"),
              URLDecoder.decode(pair.substring(eq + 1), "UTF-8"));
        } catch (Exception ignored) {}
      }
      return map;
    }
    /** Keep Bengali/Unicode names; strip paths and filesystem-hostile chars. */
    static String sanitize(String name) {
      String n = name == null ? "" : name.replace('\\', '/');
      int slash = n.lastIndexOf('/');
      if (slash >= 0) n = n.substring(slash + 1);
      StringBuilder sb = new StringBuilder();
      for (int i = 0; i < n.length(); i++) {
        char c = n.charAt(i);
        if (c < 0x20 || c == 0x7F || "<>:\"|?*".indexOf(c) >= 0) sb.append('_');
        else sb.append(c);
      }
      n = sb.toString().trim();
      while (n.startsWith(".")) n = n.substring(1).trim();
      if (n.isEmpty()) n = "file";
      if (n.length() > 120) {
        int dot = n.lastIndexOf('.');
        String ext = dot > 0 && n.length() - dot <= 10 ? n.substring(dot) : "";
        n = n.substring(0, 120 - ext.length()) + ext;
      }
      return n;
    }
    static String jsonString(String s) {
      StringBuilder sb = new StringBuilder("\"");
      for (int i = 0; i < s.length(); i++) {
        char c = s.charAt(i);
        if (c == '"' || c == '\\') sb.append('\\').append(c);
        else if (c < 0x20) sb.append(String.format(Locale.US, "\\u%04x", (int) c));
        else sb.append(c);
      }
      return sb.append('"').toString();
    }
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
    static void respond(OutputStream out, int code, String type, String body)
        throws IOException {
      byte[] data = body.getBytes("UTF-8");
      String head = "HTTP/1.1 " + code + " " + reason(code) + "\r\n"
          + "Content-Type: " + type + "\r\n"
          + "Content-Length: " + data.length + "\r\n"
          + "Cache-Control: no-store\r\nConnection: close\r\n\r\n";
      out.write(head.getBytes("UTF-8"));
      out.write(data);
      out.flush();
    }
    static String reason(int code) {
      switch (code) {
        case 200: return "OK"; case 204: return "No Content";
        case 400: return "Bad Request"; case 403: return "Forbidden";
        case 404: return "Not Found"; case 411: return "Length Required";
        case 413: return "Payload Too Large"; case 429: return "Too Many Requests";
        case 431: return "Request Header Fields Too Large";
        case 500: return "Internal Server Error";
        case 503: return "Service Unavailable";
        default: return "OK";
      }
    }
    static String deniedPage() {
      return
          "<!doctype html><html lang=\"bn\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,i"
          + "nitial-scale=1\"><meta name=\"theme-color\" content=\"#C2410C\"><title>Wi-Fi Send | Digital Seva Kendra</title><sty"
          + "le>*{box-sizing:border-box;margin:0;-webkit-tap-highlight-color:transparent}:root{--ink:#1c1917;--mut:#57534e;"
          + "--line:#e7e0d8;--card:#fff;--bg:#faf6f1;--or:#ea580c;--ord:#c2410c;--soft:#fff1e6;--ok:#15803d;--okbg:#f0fdf4;"
          + "--bad:#b91c1c;--badbg:#fef2f2}@media(prefers-color-scheme:dark){:root{--ink:#f5f0ea;--mut:#b8aea2;--line:#3a33"
          + "2c;--card:#221d18;--bg:#171310;--soft:#33241a;--okbg:#12271a;--badbg:#2b1414}}body{font-family:Figtree,'Hind S"
          + "iliguri','Noto Sans Bengali',system-ui,sans-serif;background:var(--bg);color:var(--ink);line-height:1.55}.top{"
          + "position:sticky;top:0;z-index:5;display:flex;align-items:center;gap:10px;padding:12px 16px;background:var(--bg"
          + ");border-bottom:1px solid var(--line)}.logo{width:34px;height:34px;border-radius:9px;background:linear-gradien"
          + "t(135deg,#f97316,#c2410c);display:grid;place-items:center;color:#fff;flex:none}.top b{font-size:17px}.top smal"
          + "l{display:block;color:var(--mut);font-weight:600;font-size:12px;line-height:1.2}.top .sp{flex:1}.lang{border:1"
          + ".5px solid var(--line);background:var(--card);color:var(--ink);border-radius:999px;padding:8px 14px;font:inher"
          + "it;font-weight:700;cursor:pointer;min-height:40px}.wrap{max-width:720px;margin:0 auto;padding:20px 16px 40px}."
          + "hero{text-align:center;padding:14px 6px 6px}.hero .ic{width:76px;height:76px;margin:0 auto 12px;border-radius:"
          + "24px;background:linear-gradient(135deg,#f97316,#c2410c);display:grid;place-items:center;color:#fff;box-shadow:"
          + "0 12px 28px rgba(234,88,12,.32)}.hero h1{font-size:30px;line-height:1.2}.hero p{color:var(--mut);margin-top:8p"
          + "x;font-size:16px}.card{background:var(--card);border:1px solid var(--line);border-radius:20px;padding:18px;mar"
          + "gin-top:16px;box-shadow:0 2px 10px rgba(28,25,23,.05)}.status{display:flex;gap:13px;align-items:flex-start}.do"
          + "t{width:15px;height:15px;border-radius:50%;background:var(--ok);box-shadow:0 0 0 5px rgba(21,128,61,.16);flex:"
          + "none;margin-top:5px}.status b{font-size:17px}.status p{color:var(--mut);margin-top:3px}h2{font-size:19px;margi"
          + "n-bottom:12px}.pick{display:block;text-align:center;background:var(--soft);border:2px dashed var(--or);border-"
          + "radius:18px;padding:28px 14px;cursor:pointer}.pick:active{transform:scale(.995)}.pick .pic{width:56px;height:5"
          + "6px;margin:0 auto 10px;border-radius:18px;background:var(--card);color:var(--ord);display:grid;place-items:cen"
          + "ter;box-shadow:0 4px 14px rgba(234,88,12,.16)}.pick b{display:block;font-size:19px;color:var(--ord)}.pick span"
          + "{display:block;color:var(--mut);font-size:15px;margin-top:4px}input[type=file]{display:none}.file{padding:14px"
          + " 2px 4px;border-top:1px dashed var(--line);margin-top:14px}.file:first-child{border-top:0}.fname{font-weight:7"
          + "00;word-break:break-all}.fsize{color:var(--mut);font-weight:600;font-size:14px}.bar{height:10px;background:var"
          + "(--line);border-radius:99px;overflow:hidden;margin:8px 0 6px}.fill{height:100%;width:0;background:linear-gradi"
          + "ent(90deg,#f97316,#ea580c);border-radius:99px;transition:width .2s}.fill.done{background:var(--ok)}.fstat{colo"
          + "r:var(--mut);font-size:14px;font-weight:600}.fstat.ok{color:var(--ok)}.fstat.err{color:var(--bad)}.bigbtn{disp"
          + "lay:flex;align-items:center;justify-content:center;gap:10px;width:100%;min-height:58px;margin-top:16px;border:"
          + "0;border-radius:16px;background:linear-gradient(135deg,#f97316,#c2410c);color:#fff;font:inherit;font-size:18px"
          + ";font-weight:800;cursor:pointer;box-shadow:0 10px 24px rgba(234,88,12,.3)}.bigbtn:active{transform:scale(.99)}"
          + ".bigbtn:disabled{background:#d6d0c8;box-shadow:none;cursor:default}#done{display:none;text-align:center;backgr"
          + "ound:var(--okbg);color:var(--ok);border:1px solid rgba(21,128,61,.25);border-radius:18px;padding:18px;margin-t"
          + "op:16px;font-size:17px;font-weight:800}#done small{display:block;font-weight:600;margin-top:3px}.step{display:"
          + "flex;gap:13px;padding:11px 0;border-top:1px dashed var(--line)}.step:first-of-type{border-top:0;padding-top:2p"
          + "x}.num{width:34px;height:34px;flex:none;border-radius:12px;background:var(--soft);color:var(--ord);display:gri"
          + "d;place-items:center;font-weight:800}.step b{display:block}.step p{color:var(--mut);font-size:15px}.foot{text-"
          + "align:center;color:var(--mut);font-size:14px;margin-top:24px;line-height:1.7}@media(max-width:420px){.hero h1{"
          + "font-size:26px}}</style></head><body><header class=\"top\"><span class=\"logo\"><svg width=\"20\" height=\"20\" viewBo"
          + "x=\"0 0 24 24\" fill=\"none\" stroke=\"currentColor\" stroke-width=\"2.2\" stroke-linecap=\"round\"><path d=\"M2.5 9a15 1"
          + "5 0 0 1 19 0M5.5 12.5a10.5 10.5 0 0 1 13 0M8.6 16a6 6 0 0 1 6.8 0\"/><circle cx=\"12\" cy=\"19.4\" r=\"1.3\" fill=\"cu"
          + "rrentColor\" stroke=\"none\"/></svg></span><span><b>rajeshshop.in</b><small>Digital Seva Kendra</small></span><sp"
          + "an class=\"sp\"></span><button class=\"lang\" id=\"langBtn\" type=\"button\">English</button></header><main class=\"wra"
          + "p\"><section class=\"hero\"><div class=\"ic\" aria-hidden=\"true\"><svg width=\"42\" height=\"42\" viewBox=\"0 0 24 24\" fi"
          + "ll=\"none\" stroke=\"currentColor\" stroke-width=\"2\" stroke-linecap=\"round\"><path d=\"M2.5 9a15 15 0 0 1 19 0M5.5 1"
          + "2.5a10.5 10.5 0 0 1 13 0M8.6 16a6 6 0 0 1 6.8 0\"/><circle cx=\"12\" cy=\"19.4\" r=\"1.3\" fill=\"currentColor\" stroke"
          + "=\"none\"/></svg></div><h1 data-bn=\"লিংকটি আর কাজ করছে না\" data-en=\"This link has expired\">লিংকটি আর কাজ করছে না"
          + "</h1><p data-bn=\"কাউন্টারে নতুন QR কোড স্ক্যান করুন, তারপর ফাইল পাঠান।\" data-en=\"Please scan the new QR at the"
          + " counter, then send your file.\">কাউন্টারে নতুন QR কোড স্ক্যান করুন, তারপর ফাইল পাঠান।</p></section><p class=\"f"
          + "oot\"><span data-bn=\"কার্তিক মন্দিরের বিপরীতে, মাদারগাছি, করণদিঘি, উত্তর দিনাজপুর, পশ্চিমবঙ্গ ৭৩৩২১৫\" data-en=\""
          + "Opposite Kartik Mandir, Madargachi, Karandighi, Uttar Dinajpur, West Bengal 733215\">কার্তিক মন্দিরের বিপরীতে, "
          + "মাদারগাছি, করণদিঘি, উত্তর দিনাজপুর, পশ্চিমবঙ্গ ৭৩৩২১৫</span><br><span data-bn=\"প্রতিদিন সকাল ৭:৩০ – রাত ৮টা\" d"
          + "ata-en=\"Open daily 7:30 AM – 8 PM\">প্রতিদিন সকাল ৭:৩০ – রাত ৮টা</span></p></main><script>(function(){var lang="
          + "'bn';try{lang=localStorage.getItem('site-lang')==='en'?'en':'bn'}catch(e){}function apply(){document.documentE"
          + "lement.lang=lang;document.querySelectorAll('[data-bn]').forEach(function(el){var v=el.getAttribute('data-'+lan"
          + "g);if(v)el.textContent=v});document.getElementById('langBtn').textContent=lang==='bn'?'English':'বাংলা'}docume"
          + "nt.getElementById('langBtn').addEventListener('click',function(){lang=lang==='bn'?'en':'bn';try{localStorage.s"
          + "etItem('site-lang',lang)}catch(e){}apply()});apply();})();</script></body></html>";
    }
    static String uploadPage() {
      return
          "<!doctype html><html lang=\"bn\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,i"
          + "nitial-scale=1\"><meta name=\"theme-color\" content=\"#C2410C\"><title>Wi-Fi Send – ফাইল পাঠান | Digital Seva Kendr"
          + "a</title><style>*{box-sizing:border-box;margin:0;-webkit-tap-highlight-color:transparent}:root{--ink:#1c1917;-"
          + "-mut:#57534e;--line:#e7e0d8;--card:#fff;--bg:#faf6f1;--or:#ea580c;--ord:#c2410c;--soft:#fff1e6;--ok:#15803d;--"
          + "okbg:#f0fdf4;--bad:#b91c1c;--badbg:#fef2f2}@media(prefers-color-scheme:dark){:root{--ink:#f5f0ea;--mut:#b8aea2"
          + ";--line:#3a332c;--card:#221d18;--bg:#171310;--soft:#33241a;--okbg:#12271a;--badbg:#2b1414}}body{font-family:Fi"
          + "gtree,'Hind Siliguri','Noto Sans Bengali',system-ui,sans-serif;background:var(--bg);color:var(--ink);line-heig"
          + "ht:1.55}.top{position:sticky;top:0;z-index:5;display:flex;align-items:center;gap:10px;padding:12px 16px;backgr"
          + "ound:var(--bg);border-bottom:1px solid var(--line)}.logo{width:34px;height:34px;border-radius:9px;background:l"
          + "inear-gradient(135deg,#f97316,#c2410c);display:grid;place-items:center;color:#fff;flex:none}.top b{font-size:1"
          + "7px}.top small{display:block;color:var(--mut);font-weight:600;font-size:12px;line-height:1.2}.top .sp{flex:1}."
          + "lang{border:1.5px solid var(--line);background:var(--card);color:var(--ink);border-radius:999px;padding:8px 14"
          + "px;font:inherit;font-weight:700;cursor:pointer;min-height:40px}.wrap{max-width:720px;margin:0 auto;padding:20p"
          + "x 16px 40px}.hero{text-align:center;padding:14px 6px 6px}.hero .ic{width:76px;height:76px;margin:0 auto 12px;b"
          + "order-radius:24px;background:linear-gradient(135deg,#f97316,#c2410c);display:grid;place-items:center;color:#ff"
          + "f;box-shadow:0 12px 28px rgba(234,88,12,.32)}.hero h1{font-size:30px;line-height:1.2}.hero p{color:var(--mut);"
          + "margin-top:8px;font-size:16px}.card{background:var(--card);border:1px solid var(--line);border-radius:20px;pad"
          + "ding:18px;margin-top:16px;box-shadow:0 2px 10px rgba(28,25,23,.05)}.status{display:flex;gap:13px;align-items:f"
          + "lex-start}.dot{width:15px;height:15px;border-radius:50%;background:var(--ok);box-shadow:0 0 0 5px rgba(21,128,"
          + "61,.16);flex:none;margin-top:5px}.status b{font-size:17px}.status p{color:var(--mut);margin-top:3px}h2{font-si"
          + "ze:19px;margin-bottom:12px}.pick{display:block;text-align:center;background:var(--soft);border:2px dashed var("
          + "--or);border-radius:18px;padding:28px 14px;cursor:pointer}.pick:active{transform:scale(.995)}.pick .pic{width:"
          + "56px;height:56px;margin:0 auto 10px;border-radius:18px;background:var(--card);color:var(--ord);display:grid;pl"
          + "ace-items:center;box-shadow:0 4px 14px rgba(234,88,12,.16)}.pick b{display:block;font-size:19px;color:var(--or"
          + "d)}.pick span{display:block;color:var(--mut);font-size:15px;margin-top:4px}input[type=file]{display:none}.file"
          + "{padding:14px 2px 4px;border-top:1px dashed var(--line);margin-top:14px}.file:first-child{border-top:0}.fname{"
          + "font-weight:700;word-break:break-all}.fsize{color:var(--mut);font-weight:600;font-size:14px}.bar{height:10px;b"
          + "ackground:var(--line);border-radius:99px;overflow:hidden;margin:8px 0 6px}.fill{height:100%;width:0;background"
          + ":linear-gradient(90deg,#f97316,#ea580c);border-radius:99px;transition:width .2s}.fill.done{background:var(--ok"
          + ")}.fstat{color:var(--mut);font-size:14px;font-weight:600}.fstat.ok{color:var(--ok)}.fstat.err{color:var(--bad)"
          + "}.bigbtn{display:flex;align-items:center;justify-content:center;gap:10px;width:100%;min-height:58px;margin-top"
          + ":16px;border:0;border-radius:16px;background:linear-gradient(135deg,#f97316,#c2410c);color:#fff;font:inherit;f"
          + "ont-size:18px;font-weight:800;cursor:pointer;box-shadow:0 10px 24px rgba(234,88,12,.3)}.bigbtn:active{transfor"
          + "m:scale(.99)}.bigbtn:disabled{background:#d6d0c8;box-shadow:none;cursor:default}#done{display:none;text-align:"
          + "center;background:var(--okbg);color:var(--ok);border:1px solid rgba(21,128,61,.25);border-radius:18px;padding:"
          + "18px;margin-top:16px;font-size:17px;font-weight:800}#done small{display:block;font-weight:600;margin-top:3px}."
          + "step{display:flex;gap:13px;padding:11px 0;border-top:1px dashed var(--line)}.step:first-of-type{border-top:0;p"
          + "adding-top:2px}.num{width:34px;height:34px;flex:none;border-radius:12px;background:var(--soft);color:var(--ord"
          + ");display:grid;place-items:center;font-weight:800}.step b{display:block}.step p{color:var(--mut);font-size:15p"
          + "x}.foot{text-align:center;color:var(--mut);font-size:14px;margin-top:24px;line-height:1.7}@media(max-width:420"
          + "px){.hero h1{font-size:26px}}</style></head><body><header class=\"top\"><span class=\"logo\"><svg width=\"20\" heigh"
          + "t=\"20\" viewBox=\"0 0 24 24\" fill=\"none\" stroke=\"currentColor\" stroke-width=\"2.2\" stroke-linecap=\"round\"><path d"
          + "=\"M2.5 9a15 15 0 0 1 19 0M5.5 12.5a10.5 10.5 0 0 1 13 0M8.6 16a6 6 0 0 1 6.8 0\"/><circle cx=\"12\" cy=\"19.4\" r=\""
          + "1.3\" fill=\"currentColor\" stroke=\"none\"/></svg></span><span><b>rajeshshop.in</b><small>Digital Seva Kendra</sma"
          + "ll></span><span class=\"sp\"></span><button class=\"lang\" id=\"langBtn\" type=\"button\">English</button></header><ma"
          + "in class=\"wrap\"><section class=\"hero\"><div class=\"ic\" aria-hidden=\"true\"><svg width=\"42\" height=\"42\" viewBox=\""
          + "0 0 24 24\" fill=\"none\" stroke=\"currentColor\" stroke-width=\"2\" stroke-linecap=\"round\"><path d=\"M2.5 9a15 15 0 0"
          + " 1 19 0M5.5 12.5a10.5 10.5 0 0 1 13 0M8.6 16a6 6 0 0 1 6.8 0\"/><circle cx=\"12\" cy=\"19.4\" r=\"1.3\" fill=\"current"
          + "Color\" stroke=\"none\"/></svg></div><h1>Wi-Fi Send</h1><p data-bn=\"দোকানের Wi-Fi দিয়ে সরাসরি ফাইল পাঠান — ইন্টা"
          + "রনেট ছাড়াই, খুব তাড়াতাড়ি প্রিন্ট হবে।\" data-en=\"Send your file directly over the shop Wi-Fi — no internet n"
          + "eeded, printing is much faster.\">দোকানের Wi-Fi দিয়ে সরাসরি ফাইল পাঠান — ইন্টারনেট ছাড়াই, খুব তাড়াতাড়ি প্রি"
          + "ন্ট হবে।</p></section><section class=\"card\" aria-live=\"polite\"><div class=\"status\"><span class=\"dot\"></span><d"
          + "iv><b data-bn=\"শপের Wi-Fi-তে যুক্ত আছেন\" data-en=\"You are on the shop Wi-Fi\">শপের Wi-Fi-তে যুক্ত আছেন</b><p da"
          + "ta-bn=\"ফাইল সরাসরি কাউন্টারে যাবে। ফাইলের সাইজের কোনো সীমা নেই। পাঠানো শেষ না হওয়া পর্যন্ত একই Wi-Fi-তে থাকুন"
          + "।\" data-en=\"Files go straight to the counter. No size limit. Stay on the same Wi-Fi until sending finishes.\">ফ"
          + "াইল সরাসরি কাউন্টারে যাবে। ফাইলের সাইজের কোনো সীমা নেই। পাঠানো শেষ না হওয়া পর্যন্ত একই Wi-Fi-তে থাকুন।</p></d"
          + "iv></div></section><section class=\"card\"><h2 data-bn=\"ফাইল বেছে পাঠান\" data-en=\"Choose files and send\">ফাইল বে"
          + "ছে পাঠান</h2><label class=\"pick\" for=\"files\"><span class=\"pic\"><svg width=\"28\" height=\"28\" viewBox=\"0 0 24 24\""
          + " fill=\"none\" stroke=\"currentColor\" stroke-width=\"2.2\" stroke-linecap=\"round\" stroke-linejoin=\"round\"><path d=\""
          + "M12 16V4m0 0-5 5m5-5 5 5\"/><path d=\"M4 16v3a1 1 0 0 0 1 1h14a1 1 0 0 0 1-1v-3\"/></svg></span><b data-bn=\"ফাইল "
          + "বেছে নিন\" data-en=\"Choose file(s)\">ফাইল বেছে নিন</b><span data-bn=\"ছবি, PDF, ডকুমেন্ট — একসাথে অনেকগুলোও হবে\" "
          + "data-en=\"Photos, PDF, documents — many at once is fine\">ছবি, PDF, ডকুমেন্ট — একসাথে অনেকগুলোও হবে</span></labe"
          + "l><input id=\"files\" type=\"file\" multiple><div id=\"list\"></div><button class=\"bigbtn\" id=\"send\" type=\"button\" d"
          + "isabled><span id=\"sendTxt\">পাঠান</span><svg width=\"21\" height=\"21\" viewBox=\"0 0 24 24\" fill=\"none\" stroke=\"cur"
          + "rentColor\" stroke-width=\"2.4\" stroke-linecap=\"round\" stroke-linejoin=\"round\" aria-hidden=\"true\"><path d=\"M4 12"
          + "h15m0 0-6-6m6 6-6 6\"/></svg></button><div id=\"done\"><span data-bn=\"হয়ে গেছে ✓\" data-en=\"Complete ✓\">হয়ে গেছে"
          + " ✓</span><small data-bn=\"কাউন্টারে বলুন — আপনার ফাইল পৌঁছে গেছে।\" data-en=\"Please tell the counter — your file"
          + " has arrived.\">কাউন্টারে বলুন — আপনার ফাইল পৌঁছে গেছে।</small></div></section><section class=\"card\"><h2 data-b"
          + "n=\"কীভাবে পাঠাবেন\" data-en=\"How to send\">কীভাবে পাঠাবেন</h2><div class=\"step\"><span class=\"num\" data-bn=\"১\" da"
          + "ta-en=\"1\">১</span><div><b data-bn=\"ফাইল বেছে নিন\" data-en=\"Choose your file\">ফাইল বেছে নিন</b><p data-bn=\"PDF "
          + "বা ছবি বেছে নিন — একসাথে অনেকগুলোও পাঠানো যাবে।\" data-en=\"Pick a PDF or photo — you can send many at once.\">PD"
          + "F বা ছবি বেছে নিন — একসাথে অনেকগুলোও পাঠানো যাবে।</p></div></div><div class=\"step\"><span class=\"num\" data-bn=\""
          + "২\" data-en=\"2\">২</span><div><b data-bn=\"পাঠান বোতামে চাপ দিন\" data-en=\"Tap Send\">পাঠান বোতামে চাপ দিন</b><p da"
          + "ta-bn=\"প্রতিটি ফাইলের অগ্রগতি এখানেই দেখতে পাবেন।\" data-en=\"You will see the progress of every file here.\">প্র"
          + "তিটি ফাইলের অগ্রগতি এখানেই দেখতে পাবেন।</p></div></div><div class=\"step\"><span class=\"num\" data-bn=\"৩\" data-en"
          + "=\"3\">৩</span><div><b data-bn=\"কাউন্টারে বলুন\" data-en=\"Tell the counter\">কাউন্টারে বলুন</b><p data-bn=\"হয়ে গে"
          + "ছে দেখালে কাউন্টারে বললেই প্রিন্ট পেয়ে যাবেন।\" data-en=\"When it shows Complete, tell the counter to collect y"
          + "our print.\">হয়ে গেছে দেখালে কাউন্টারে বললেই প্রিন্ট পেয়ে যাবেন।</p></div></div></section><p class=\"foot\"><sp"
          + "an data-bn=\"কার্তিক মন্দিরের বিপরীতে, মাদারগাছি, করণদিঘি, উত্তর দিনাজপুর, পশ্চিমবঙ্গ ৭৩৩২১৫\" data-en=\"Opposite"
          + " Kartik Mandir, Madargachi, Karandighi, Uttar Dinajpur, West Bengal 733215\">কার্তিক মন্দিরের বিপরীতে, মাদারগাছ"
          + "ি, করণদিঘি, উত্তর দিনাজপুর, পশ্চিমবঙ্গ ৭৩৩২১৫</span><br><span data-bn=\"প্রতিদিন সকাল ৭:৩০ – রাত ৮টা\" data-en=\""
          + "Open daily 7:30 AM – 8 PM\">প্রতিদিন সকাল ৭:৩০ – রাত ৮টা</span></p></main><script>(function(){var lang='bn';try"
          + "{lang=localStorage.getItem('site-lang')==='en'?'en':'bn'}catch(e){}var $=function(id){return document.getEleme"
          + "ntById(id)};var token=new URLSearchParams(location.search).get('t')||'';var input=$('files'),list=$('list'),se"
          + "nd=$('send'),doneBox=$('done'),sendTxt=$('sendTxt');var items=[],sending=false,finished=false;var T={ wait:{bn"
          + ":'পাঠানোর জন্য তৈরি',en:'Ready to send'}, sending:{bn:'পাঠানো হচ্ছে… ',en:'Sending… '}, done:{bn:'\\u2713 হয়ে "
          + "গেছে — 100%',en:'\\u2713 Complete — 100%'}, error:{bn:'হয়নি — আবার চেষ্টা করুন',en:'Failed — please try again'"
          + "}, lost:{bn:'সংযোগ ছিন্ন — একই Wi-Fi-তে থেকে আবার পাঠান',en:'Connection lost — stay on the same Wi-Fi and send"
          + " again'}, send:{bn:'পাঠান',en:'Send'}, busy:{bn:'পাঠানো হচ্ছে…',en:'Sending…'}, again:{bn:'আবার পাঠান',en:'Sen"
          + "d again'}, complete:{bn:'হয়ে গেছে \\u2713',en:'Complete \\u2713'}};function fmt(n){if(n<1024)return n+' B';if(n"
          + "<1048576)return (n/1024).toFixed(1)+' KB';return (n/1048576).toFixed(1)+' MB'}function renderItem(it){ it.name"
          + "El.textContent=it.file.name; it.sizeEl.textContent=' '+fmt(it.file.size); it.fill.style.width=(it.state==='don"
          + "e'?100:it.pct)+'%'; it.fill.className='fill'+(it.state==='done'?' done':''); var s=T[it.state][lang]+(it.state"
          + "==='sending'?it.pct+'%':''); it.statEl.textContent=s; it.statEl.className='fstat'+(it.state==='done'?' ok':(it"
          + ".state==='error'||it.state==='lost')?' err':'');}function renderSend(){ sendTxt.textContent=sending?T.busy[lan"
          + "g]:(finished&&items.length&&items.every(function(i){return i.state==='done'})?T.complete[lang]:(finished?T.aga"
          + "in[lang]:T.send[lang])); send.disabled=sending||items.length===0||(finished&&items.every(function(i){return i."
          + "state==='done'}));}function applyLang(){ document.documentElement.lang=lang; document.querySelectorAll('[data-"
          + "bn]').forEach(function(el){var v=el.getAttribute('data-'+lang);if(v)el.textContent=v}); $('langBtn').textConte"
          + "nt=lang==='bn'?'English':'বাংলা'; items.forEach(renderItem);renderSend();}$('langBtn').addEventListener('click"
          + "',function(){lang=lang==='bn'?'en':'bn';try{localStorage.setItem('site-lang',lang)}catch(e){}applyLang()});inp"
          + "ut.addEventListener('change',function(){ items=[];list.innerHTML='';finished=false;doneBox.style.display='none"
          + "'; for(var i=0;i<input.files.length;i++){(function(f){  var row=document.createElement('div');row.className='f"
          + "ile';  var head=document.createElement('div');  var nameEl=document.createElement('span');nameEl.className='fn"
          + "ame';  var sizeEl=document.createElement('span');sizeEl.className='fsize';  head.appendChild(nameEl);head.appe"
          + "ndChild(sizeEl);  var bar=document.createElement('div');bar.className='bar';  var fill=document.createElement("
          + "'div');fill.className='fill';bar.appendChild(fill);  var statEl=document.createElement('div');statEl.className"
          + "='fstat';  row.appendChild(head);row.appendChild(bar);row.appendChild(statEl);  list.appendChild(row);  var it"
          + "={file:f,nameEl:nameEl,sizeEl:sizeEl,fill:fill,statEl:statEl,state:'wait',pct:0};  items.push(it);renderItem(i"
          + "t); })(input.files[i]);} renderSend();});function uploadOne(it){return new Promise(function(resolve){ it.state"
          + "='sending';it.pct=0;renderItem(it); var xhr=new XMLHttpRequest(); xhr.open('POST','/upload?t='+encodeURICompon"
          + "ent(token)+'&name='+encodeURIComponent(it.file.name)); xhr.upload.onprogress=function(e){if(e.lengthComputable"
          + "){it.pct=Math.round(e.loaded*100/e.total);renderItem(it)}}; xhr.onload=function(){  var ok=false;try{ok=JSON.p"
          + "arse(xhr.responseText).ok}catch(e){}  it.state=(xhr.status===200&&ok)?'done':'error';  if(it.state==='done')it"
          + ".pct=100;  renderItem(it);resolve(); }; xhr.onerror=function(){it.state='lost';renderItem(it);resolve()}; xhr."
          + "send(it.file);});}send.addEventListener('click',function(){ if(sending||!items.length)return; sending=true;fin"
          + "ished=false;doneBox.style.display='none';renderSend(); var chain=Promise.resolve(); items.forEach(function(it)"
          + "{if(it.state!=='done')chain=chain.then(function(){return uploadOne(it)})}); chain.then(function(){  sending=fa"
          + "lse;finished=true;  var allDone=items.length&&items.every(function(it){return it.state==='done'});  if(allDone"
          + ")doneBox.style.display='block';  renderSend(); });});applyLang();})();</script></body></html>";
    }
  }
}
