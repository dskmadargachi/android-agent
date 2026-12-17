package com.therajesh.agent;
// Customer Receive (v2.28): a tiny local HTTP server on the shop Wi-Fi so a
// customer can scan the QR shown in Tools -> Wi-Fi Share (or sent through the
// counter via the presence heartbeat's wifi_send URL) and upload files
// straight from their phone browser — no internet, no app, no WhatsApp.
//   GET  /?t=<token>                 Bengali + English upload page
//   POST /upload?t=<token>&name=<f>  raw file body (page sends files one by
//                                    one with per-file progress)
// Files save to Documents/Android Agent/RajeshShare/Customer.
// Safety: per-start random token (constant-time compared), filename
// sanitised (Bengali names kept), 200 MB per file / 50 files per session,
// max 4 uploads at once, LAN only by construction (no port forwarding).
// The HTTP core is Android-free (sink/events interfaces) so it can be
// exercised on the JVM with curl; the Android wrapper below adds storage,
// notifications and the UI listener.
import android.app.*; import android.content.*; import android.os.Build;
import java.io.*; import java.net.*; import java.security.SecureRandom;
import java.util.*; import java.util.concurrent.Semaphore;

public class CustomerReceive {
  public static final int PORT = 47833;
  public static final long MAX_FILE_BYTES = 200L * 1024 * 1024;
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
      if (length > MAX_FILE_BYTES) {
        respond(out, 413, "application/json",
            "{\"ok\":false,\"error\":\"File too large — max 200 MB per file\"}");
        events.onError("Customer file " + name + " rejected — over the 200 MB limit");
        return;
      }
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
      return "<!doctype html><html lang=\"bn\"><head><meta charset=\"utf-8\">"
          + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
          + "<title>Digital Seva Kendra</title></head>"
          + "<body style=\"font-family:sans-serif;text-align:center;padding:40px 20px\">"
          + "<h2>লিংকটি আর কাজ করছে না</h2>"
          + "<p>কাউন্টারে নতুন QR কোড স্ক্যান করুন।<br>"
          + "This link has expired — please scan the new QR at the counter.</p>"
          + "</body></html>";
    }
    static String uploadPage() {
      return "<!doctype html><html lang=\"bn\"><head><meta charset=\"utf-8\">"
          + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
          + "<title>ফাইল পাঠান · Digital Seva Kendra</title><style>"
          + "body{font-family:system-ui,sans-serif;background:#F8F7F5;color:#141414;"
          + "margin:0;padding:20px}"
          + ".card{max-width:520px;margin:0 auto;background:#fff;border:1px solid #EAE8E3;"
          + "border-radius:24px;padding:24px}"
          + "h1{font-size:22px;margin:0 0 4px}.sub{color:#6B7280;margin:0 0 18px}"
          + ".pick{display:block;text-align:center;background:#FFF1EA;color:#D9430D;"
          + "border:2px dashed #FF5A1F;border-radius:18px;padding:26px 12px;"
          + "font-size:18px;font-weight:700;cursor:pointer}"
          + "input[type=file]{display:none}"
          + "button{width:100%;margin-top:16px;background:#FF5A1F;color:#fff;border:0;"
          + "border-radius:999px;padding:16px;font-size:18px;font-weight:700}"
          + "button:disabled{background:#D8D5CF}"
          + ".file{margin-top:14px;font-size:15px;word-break:break-all}"
          + ".bar{height:10px;background:#F1F0EC;border-radius:99px;overflow:hidden;margin-top:6px}"
          + ".fill{height:100%;width:0;background:#FF5A1F;transition:width .2s}"
          + ".ok{color:#0B8A5F;font-weight:700}.err{color:#D92D20;font-weight:700}"
          + "#done{display:none;text-align:center;background:#DFF7EE;color:#0B8A5F;"
          + "border-radius:18px;padding:18px;margin-top:18px;font-size:18px;font-weight:700}"
          + ".note{color:#6B7280;font-size:13px;margin-top:16px;text-align:center}"
          + "</style></head><body><div class=\"card\">"
          + "<h1>ফাইল পাঠান</h1>"
          + "<p class=\"sub\">Send files to Digital Seva Kendra · rajeshshop.in<br>"
          + "একই Wi-Fi-তে থাকলেই হবে — ইন্টারনেট লাগবে না।<br>"
          + "Same Wi-Fi only — no internet needed.</p>"
          + "<label class=\"pick\" for=\"files\">ফাইল বেছে নিন<br>"
          + "<span style=\"font-size:14px;font-weight:400\">Choose files (photo / PDF / document)</span></label>"
          + "<input id=\"files\" type=\"file\" multiple>"
          + "<div id=\"list\"></div>"
          + "<button id=\"send\" disabled>পাঠান · Send</button>"
          + "<div id=\"done\">হয়ে গেছে ✓<br>Complete — please tell the counter.</div>"
          + "<p class=\"note\">একটি ফাইল সর্বোচ্চ 200 MB · Max 200 MB per file</p>"
          + "</div><script>"
          + "var token=new URLSearchParams(location.search).get('t')||'';"
          + "var input=document.getElementById('files'),list=document.getElementById('list'),"
          + "send=document.getElementById('send'),doneBox=document.getElementById('done');"
          + "var items=[];"
          + "function fmt(n){if(n<1024)return n+' B';if(n<1048576)return (n/1024).toFixed(1)+' KB';"
          + "return (n/1048576).toFixed(1)+' MB'}"
          + "input.addEventListener('change',function(){items=[];list.innerHTML='';"
          + "doneBox.style.display='none';"
          + "for(var i=0;i<input.files.length;i++){(function(f){"
          + "var row=document.createElement('div');row.className='file';"
          + "var label=document.createElement('div');"
          + "label.textContent=f.name+' ('+fmt(f.size)+')';"
          + "var bar=document.createElement('div');bar.className='bar';"
          + "var fill=document.createElement('div');fill.className='fill';"
          + "bar.appendChild(fill);row.appendChild(label);row.appendChild(bar);"
          + "list.appendChild(row);"
          + "items.push({file:f,label:label,fill:fill,state:'wait'});})(input.files[i]);}"
          + "send.disabled=items.length===0;});"
          + "function uploadOne(it){return new Promise(function(resolve){"
          + "it.state='sending';"
          + "var xhr=new XMLHttpRequest();"
          + "xhr.open('POST','/upload?t='+encodeURIComponent(token)"
          + "+'&name='+encodeURIComponent(it.file.name));"
          + "xhr.upload.onprogress=function(e){if(e.lengthComputable){"
          + "var p=Math.round(e.loaded*100/e.total);it.fill.style.width=p+'%';"
          + "it.label.textContent=it.file.name+' — '+p+'%';}};"
          + "xhr.onload=function(){var ok=false;try{ok=JSON.parse(xhr.responseText).ok}catch(e){}"
          + "if(xhr.status===200&&ok){it.state='done';it.fill.style.width='100%';"
          + "it.fill.style.background='#10B981';"
          + "it.label.innerHTML='';var s=document.createElement('span');s.className='ok';"
          + "s.textContent='✓ '+it.file.name+' — হয়ে গেছে · Complete';it.label.appendChild(s);}"
          + "else{it.state='error';var s2=document.createElement('span');s2.className='err';"
          + "s2.textContent='✗ '+it.file.name+' — হয়নি, আবার চেষ্টা করুন · Failed, try again';"
          + "it.label.innerHTML='';it.label.appendChild(s2);}"
          + "resolve();};"
          + "xhr.onerror=function(){it.state='error';"
          + "it.label.textContent='✗ '+it.file.name+' — সংযোগ ছিন্ন · Connection lost';resolve();};"
          + "xhr.send(it.file);});}"
          + "send.addEventListener('click',function(){send.disabled=true;"
          + "doneBox.style.display='none';"
          + "var chain=Promise.resolve();"
          + "items.forEach(function(it){if(it.state!=='done')"
          + "chain=chain.then(function(){return uploadOne(it)});});"
          + "chain.then(function(){"
          + "var allDone=items.every(function(it){return it.state==='done'});"
          + "if(allDone&&items.length)doneBox.style.display='block';"
          + "send.disabled=allDone;"
          + "send.textContent=allDone?'হয়ে গেছে ✓ Complete':'আবার পাঠান · Send again';});});"
          + "</script></body></html>";
    }
  }
}
