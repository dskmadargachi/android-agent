package com.therajesh.agent;
// Foreground service that hosts embedded Node in its own ":node" process.
// Manifest (parent adds):
//   <service android:name=".NodeService" android:exported="false"
//       android:process=":node" android:foregroundServiceType="dataSync" />
// Separate process is essential: Node can start only once per process, so
// stop/restart = kill this process; the UI/queue process stays alive.
// Also ask the owner to exempt the app from battery optimization, otherwise
// Android/OEM killers will stop the bot when the screen is off.
import android.app.*;
import android.content.*;
import android.os.*;
import org.json.JSONObject;

public class NodeService extends Service {
  private PowerManager.WakeLock wake;
  private android.net.wifi.WifiManager.WifiLock wifi;
  private final Handler h = new Handler(Looper.getMainLooper());
  private boolean startedOnce = false;

  public IBinder onBind(Intent i) { return null; }

  public int onStartCommand(Intent i, int flags, int id) {
    NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
    if (Build.VERSION.SDK_INT >= 26)
      nm.createNotificationChannel(new NotificationChannel("whatsapp", "WhatsApp bot", NotificationManager.IMPORTANCE_LOW));
    try {
      String first = startedOnce ? "WhatsApp bot running" : "WhatsApp bot starting…";
      if (Build.VERSION.SDK_INT >= 29)
        startForeground(3, note(first), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
      else
        startForeground(3, note(first));
    } catch (Throwable e) {
      // FGS start can be refused (background-start restrictions, Android
      // 14/15 dataSync rules). Record why instead of crashing silently -
      // status.json is the only diagnostics surface the owner can see.
      NodeBridge.writeDiagnosticStatus(this, "error", "foreground-service",
          "Foreground service start failed: " + NodeBridge.errDetail(e));
      stopSelf();
      return START_NOT_STICKY;
    }
    if (startedOnce) return START_STICKY;   // duplicate start: Node already running in this process
    startedOnce = true;
    try {  // keep CPU awake so the WhatsApp socket survives screen-off (battery cost)
      PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
      wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "rajesh:whatsapp");
      wake.setReferenceCounted(false);
      if (!wake.isHeld()) wake.acquire();
    } catch (Exception ignored) {}
    try {  // keep WiFi radio awake so the socket is not dropped screen-off
      android.net.wifi.WifiManager wm =
          (android.net.wifi.WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
      if (wm != null) {
        int mode = Build.VERSION.SDK_INT >= 29
            ? android.net.wifi.WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            : android.net.wifi.WifiManager.WIFI_MODE_FULL;
        wifi = wm.createWifiLock(mode, "rajesh:whatsapp");
        wifi.setReferenceCounted(false);
        if (!wifi.isHeld()) wifi.acquire();
      }
    } catch (Exception ignored) {}
    // Secrets come from the app's encrypted store (Api.saveSecret). Parent must
    // save the Gemini key as "geminikey" in setup UI; empty = no AI help.
    // NOTE: this runs in the ":node" process. SharedPreferences is not
    // multi-process safe, so this read can come back empty/stale even when
    // the main process saved the key (apply() is also async). NodeBridge
    // therefore never overwrites a non-empty config.json key with an empty
    // one, and JS waits in "no-key" (with the reason in status.json) instead
    // of failing. Best fix on the UI side: main process calls
    // NodeBridge.writeConfig(...) before startForegroundService().
    String agentKey = null, geminiKey = null;
    try { agentKey = Api.secret(this, "agentkey"); } catch (Throwable ignored) {}
    try { geminiKey = Api.secret(this, "geminikey"); } catch (Throwable ignored) {}
    if (agentKey == null || agentKey.trim().isEmpty())
      NodeBridge.writeDiagnosticStatus(this, "starting", "read-secret",
          "AGENT_KEY secret read empty in :node process (SharedPreferences multi-process); "
          + "keeping any key already in config.json");
    NodeBridge.start(this, agentKey, geminiKey, null);
    h.postDelayed(new Runnable() { public void run() { refreshNote(); h.postDelayed(this, 15000); } }, 15000);
    return START_STICKY;
  }

  private void refreshNote() {
    try { if (wake != null && !wake.isHeld()) wake.acquire(); } catch (Exception ignored) {}
    try { if (wifi != null && !wifi.isHeld()) wifi.acquire(); } catch (Exception ignored) {}
    JSONObject s = NodeBridge.readStatus(this);
    String state = s == null ? "starting" : s.optString("state", "starting");
    String err = s == null ? "" : s.optString("error", "");
    long updatedAt = s == null ? 0 : s.optLong("updatedAt", 0);
    boolean stale = updatedAt > 0 && System.currentTimeMillis() - updatedAt > 45000
        && !"ready".equals(state) && !"qr".equals(state);
    String text = "ready".equals(state) ? "WhatsApp bot online +" + s.optString("number")
        : "qr".equals(state) ? "Scan the QR in Android Agent to link WhatsApp"
        : stale ? "WhatsApp bot: " + state + " (status stale - Node may have died)"
        : ("error".equals(state) || "disconnected".equals(state)) && !err.isEmpty()
            ? "WhatsApp bot " + state + ": " + (err.length() > 90 ? err.substring(0, 90) + "…" : err)
        : "WhatsApp bot: " + state;
    NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
    nm.notify(3, note(text));
  }

  private Notification note(String text) {
    Intent i = new Intent(this, MainActivity.class);
    PendingIntent p = PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE);
    Notification.Builder b = Build.VERSION.SDK_INT >= 26
        ? new Notification.Builder(this, "whatsapp") : new Notification.Builder(this);
    return b.setContentTitle("Android Agent").setContentText(text)
        .setSmallIcon(android.R.drawable.ic_dialog_info).setContentIntent(p)
        .setOngoing(true).build();
  }

  public void onTaskRemoved(Intent root) {
    // Swiped away from Recents: ask Android to bring the bot back.
    try {
      Intent i = new Intent(this, NodeService.class);
      PendingIntent pi = PendingIntent.getService(this, 7, i,
          PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
      AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
      if (am != null) am.set(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 3000, pi);
    } catch (Exception ignored) {}
    super.onTaskRemoved(root);
  }
  public void onDestroy() {
    h.removeCallbacksAndMessages(null);
    NodeBridge.sendControl(this, "stop", null);   // JS exits the process itself
    try { if (wake != null && wake.isHeld()) wake.release(); } catch (Exception ignored) {}
    try { if (wifi != null && wifi.isHeld()) wifi.release(); } catch (Exception ignored) {}
    super.onDestroy();
    // Node cannot restart in this process; make sure the process really dies
    // so the next startService() gets a fresh one.
    new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
      public void run() { android.os.Process.killProcess(android.os.Process.myPid()); }
    }, 3000);
  }
}
