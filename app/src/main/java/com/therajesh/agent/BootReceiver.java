package com.therajesh.agent;
// Restart order watching (and the phone WhatsApp bot, only if the owner had
// it ON) after the phone reboots, so the connection comes back by itself.
import android.content.*;
import android.os.Build;

public class BootReceiver extends BroadcastReceiver {
  public void onReceive(Context c, Intent i) {
    if (i == null) return;
    String a = i.getAction();
    if (!Intent.ACTION_BOOT_COMPLETED.equals(a)
        && !"android.intent.action.QUICKBOOT_POWERON".equals(a)
        && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) return;
    Api.migrateSiteSettings(c);   // v2.21 domain move (login/keys kept)
    SharedPreferences sp = c.getSharedPreferences("agent", Context.MODE_PRIVATE);
    if (sp.getString("agentkey", null) == null) return;   // not set up yet
    try {
      Intent s = new Intent(c, PollService.class);
      if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(s); else c.startService(s);
    } catch (Throwable ignored) {}
    if (sp.getBoolean("wa_on", false)) {
      try { NodeBridge.writeConfig(c, Api.secret(c, "agentkey"), Api.secret(c, "geminikey"), null); }
      catch (Throwable ignored) {}
      try {
        Intent ns = new Intent(c, NodeService.class);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(ns); else c.startService(ns);
      } catch (Throwable ignored) {}
    }
  }
}
