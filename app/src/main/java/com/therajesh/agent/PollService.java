package com.therajesh.agent;
import android.app.*; import android.content.*; import android.os.*;
import org.json.*; import android.graphics.*; import java.io.*; import java.util.*;
public class PollService extends Service{
  Handler h=new Handler(Looper.getMainLooper()); boolean run=true; boolean looping=false;
  // Auto coordination (v2.18, v2.20): presence check ~every 45 s (every 9th 5 s loop).
  int loopCount=0; int offlineStreak=0; long lastCoordErrLog=0;
  final java.util.concurrent.atomic.AtomicBoolean presenceBusy=new java.util.concurrent.atomic.AtomicBoolean(false);
  static final java.util.Set<String> PP_INFLIGHT=java.util.Collections.synchronizedSet(new HashSet<String>());
  PowerManager.WakeLock wake; android.net.wifi.WifiManager.WifiLock wifi;
  public IBinder onBind(Intent i){return null;}
  public int onStartCommand(Intent i,int f,int id){
    Api.migrateSiteSettings(this);   // v2.21 domain move (login/keys kept)
    WifiShare.start(this);           // v2.27: UDP discover + auto-accept TCP receive, always on
    CustomerReceive.startAuto(this); // v2.28: customer QR upload page on shop Wi-Fi (owner Stop sticks)
    if(i!=null&&"toggle_pause".equals(i.getAction())){
      boolean p=getSharedPreferences("agent",0).getBoolean("paused",false);
      getSharedPreferences("agent",0).edit().putBoolean("paused",!p).apply();
      NotificationManager nm2=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
      nm2.notify(1,note(!p?"Printing paused":"Watching for new orders"));return START_STICKY;}
    NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
    if(Build.VERSION.SDK_INT>=26)nm.createNotificationChannel(new NotificationChannel("orders","Orders",NotificationManager.IMPORTANCE_DEFAULT));
    try{
      if(Build.VERSION.SDK_INT>=29)startForeground(1,note("Watching for new orders"),android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
      else startForeground(1,note("Watching for new orders"));
    }catch(Throwable e){stopSelf();return START_NOT_STICKY;}
    try{PowerManager pm=(PowerManager)getSystemService(POWER_SERVICE);
      if(wake==null){wake=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"rajesh:orders");wake.setReferenceCounted(false);}
      if(!wake.isHeld())wake.acquire();}catch(Exception e){}
    try{android.net.wifi.WifiManager wm=(android.net.wifi.WifiManager)getApplicationContext().getSystemService(WIFI_SERVICE);
      if(wm!=null&&wifi==null){int mode=Build.VERSION.SDK_INT>=29?android.net.wifi.WifiManager.WIFI_MODE_FULL_LOW_LATENCY:android.net.wifi.WifiManager.WIFI_MODE_FULL;
        wifi=wm.createWifiLock(mode,"rajesh:orders");wifi.setReferenceCounted(false);}
      if(wifi!=null&&!wifi.isHeld())wifi.acquire();}catch(Exception e){}
    if(!looping){looping=true;loop();}
    return START_STICKY;
  }
  Notification note(String t){
    Intent i=new Intent(this,MainActivity.class);
    PendingIntent p=PendingIntent.getActivity(this,0,i,PendingIntent.FLAG_IMMUTABLE);
    Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,"orders"):new Notification.Builder(this);
    boolean paused=getSharedPreferences("agent",0).getBoolean("paused",false);
    Intent pi=new Intent(this,PollService.class);pi.setAction("toggle_pause");
    PendingIntent pp=PendingIntent.getService(this,3,pi,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
    b.addAction(android.R.drawable.ic_media_pause,paused?"Resume":"Pause",pp);
    return b.setContentTitle("Android Agent"+(paused?" · PAUSED":"")).setContentText(t).setSmallIcon(android.R.drawable.ic_dialog_info).setContentIntent(p).setOngoing(true).build();
  }
  void loop(){ if(!run)return;
    final boolean doPresence=(++loopCount%9==1);
    new Thread(()->{ try{
      if(doPresence)presenceCheck();
      try{ExternalFiles.sweepIncoming(this);}catch(Exception e){}
      JSONArray o=new JSONObject(Api.get(this,"admin/orders")).getJSONArray("orders");
      int active=0; String first="";
      for(int i=0;i<o.length();i++){String s=o.getJSONObject(i).optString("status");
        if(s.equals("pending")||s.equals("cash_wait")||s.equals("approved")||s.equals("error")){active++;if(first.isEmpty())first="#"+MainActivity.tokenOf(o.getJSONObject(i));}}
      int prev=getSharedPreferences("agent",0).getInt("active",0);
      getSharedPreferences("agent",0).edit().putInt("active",active).apply();
      if(active>prev){NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        nm.notify(2,note("New order "+first+" · "+active+" waiting"));}
      // Auto IPP print: only approved (paid/cash-approved), never cash_wait, not when paused.
      android.content.SharedPreferences sp=getSharedPreferences("agent",0);
      String ip=sp.getString("printer_ip","").trim();
      if(sp.getBoolean("auto_ipp",false)&&!sp.getBoolean("paused",false)&&!ip.isEmpty()){
        java.util.Set<String> done=new java.util.HashSet<String>(sp.getStringSet("ipp_done",new java.util.HashSet<String>()));
        for(int i=0;i<o.length();i++){JSONObject ord=o.getJSONObject(i);
          if(!"approved".equals(ord.optString("status")))continue;
          String oid=ord.optString("id");if(done.contains(oid))continue;done.add(oid);
          sp.edit().putStringSet("ipp_done",done).apply();
          try{JSONArray f=ord.optJSONArray("files");JSONObject po=ord.optJSONObject("printOptions");
            if(f!=null)for(int k=0;k<f.length();k++){JSONObject file=f.getJSONObject(k);
              byte[] data=Api.req(this,"GET","admin/file/"+file.optInt("id"));
              IppPrint.Options op=new IppPrint.Options();
              op.copies=po!=null?Math.max(1,po.optInt("copies",1)):1;
              op.color=po!=null&&po.optBoolean("color");
              op.media=po!=null&&"4x6".equals(po.optString("paper"))?IppPrint.MEDIA_4X6:IppPrint.MEDIA_A4;
              op.jobName="#"+MainActivity.tokenOf(ord);
              IppPrint.Result r=ImagePrint.isPdf(data)?IppPrint.printPdf(ip,data,op):IppPrint.printJpeg(ip,ImagePrint.normalizeJpeg(data),op); // v2.32: never raw non-JPEG bytes labelled jpeg (blank page)
              if(!r.ok)throw new Exception(r.error);}
            Api.post(this,"admin/done/"+oid);
            NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
            nm.notify(4,note("Auto-printed #"+MainActivity.tokenOf(ord)));
          }catch(Exception e){done.remove(oid);sp.edit().putStringSet("ipp_done",done).apply();try{NodeBridge.appendBridgeLog(this,"auto-print failed #"+MainActivity.tokenOf(ord)+": "+e.getMessage());}catch(Exception x){}NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);nm.notify(4,note("Auto-print FAILED #"+MainActivity.tokenOf(ord)+" - open the app"));}
        }}

      // Passport preview (WhatsApp): ORIGINAL background by default (owner
      // 2026-12-25); remove to white only when the order opts say the customer
      // asked (bg_remove). Face frame, sheet, send, mark sent.
      try{
        SharedPreferences sp2=getSharedPreferences("agent",0);
        Set<String> ppDone=new HashSet<String>(sp2.getStringSet("pp_done",new HashSet<String>()));
        JSONObject ppTries=new JSONObject(sp2.getString("pp_tries","{}"));
        for(int i=0;i<o.length();i++){JSONObject ord=o.getJSONObject(i);
          if(!"pp_preview".equals(ord.optString("status"))||!"whatsapp".equals(ord.optString("source")))continue;
          String oid=ord.optString("id"); if(oid.isEmpty()||ppDone.contains(oid)||PP_INFLIGHT.contains(oid))continue; PP_INFLIGHT.add(oid);
          JSONObject opt; try{opt=new JSONObject(ord.optString("opts","{}"));}catch(Exception e){opt=new JSONObject();}
          if(opt.optBoolean("preview_sent")){ppDone.add(oid);continue;}
          int tries=ppTries.optInt(oid,0); if(tries>=3)continue;
          ppTries.put(oid,tries+1); sp2.edit().putString("pp_tries",ppTries.toString()).apply();
          try{
            JSONObject wst=NodeBridge.readStatus(this); if(wst==null||!"ready".equals(wst.optString("state")))continue;
            JSONArray f=ord.optJSONArray("files"); if(f==null||f.length()==0)continue;
            byte[] data=Api.req(this,"GET","admin/file/"+f.getJSONObject(0).optInt("id"));
            int rot=PassportSheet.exifRotationDegrees(new ByteArrayInputStream(data));
            BitmapFactory.Options bo=new BitmapFactory.Options(); bo.inSampleSize=1;
            Bitmap photo=BitmapFactory.decodeByteArray(data,0,data.length,bo);
            if(photo==null)continue;
            if(Math.max(photo.getWidth(),photo.getHeight())>1600){float sc=1600f/Math.max(photo.getWidth(),photo.getHeight());photo=Bitmap.createScaledBitmap(photo,Math.round(photo.getWidth()*sc),Math.round(photo.getHeight()*sc),true);}
            photo=PassportSheet.rotate(photo,rot);
            String sk=PassportSheet.normalizeSize(opt.optString("size","35x45"));
            Bitmap orig=photo;
            boolean bgRemove=opt.optBoolean("bg_remove",false)||opt.optBoolean("bgRemove",false)||opt.optBoolean("remove_background",false);
            BgRemoval.lastBBox=null;   // never frame from a previous customer's mask
            if(bgRemove){
              try{photo=BgRemoval.remove(this,photo);NodeBridge.appendBridgeLog(this,"passport bg removed (customer asked) coverage="+BgRemoval.lastCoverage);}catch(Exception e){NodeBridge.appendBridgeLog(this,"passport bg removal FAILED, original kept: "+e);}
            }else NodeBridge.appendBridgeLog(this,"passport original background kept (default)");
            float[] rect=FaceFrame.cropRect(orig,sk);
            NodeBridge.appendBridgeLog(this,"passport frame="+FaceFrame.lastInfo);
            int count=Math.max(1,ord.optInt("copies",opt.optInt("photos",8)));
            Bitmap sheet=rect!=null?PassportSheet.buildSheetRect(photo,Math.min(count,PassportSheet.perSheet(sk,false)),sk,false,PassportSheet.BG_WHITE,rect)
              :PassportSheet.buildSheet(photo,Math.min(count,PassportSheet.perSheet(sk,false)),sk,false,PassportSheet.BG_WHITE);
            File out=new File(getCacheDir(),"pp_preview_"+oid+".jpg");
            PassportSheet.saveJpeg(sheet,out);
            try{java.io.FileInputStream fin=new java.io.FileInputStream(out);byte[] sb=new byte[(int)out.length()];int so=0,sn;while((sn=fin.read(sb,so,sb.length-so))>0)so+=sn;fin.close();ExternalFiles.save(this,"passport_preview_"+oid+".jpg",sb,"image/jpeg");}catch(Exception e){}
            String chat=ord.optString("wa_chat"); if(chat.isEmpty())chat=ord.optString("wa_number")+"@c.us";
            String tok=MainActivity.tokenOf(ord);
            String cap="🪪 *আপনার পাসপোর্ট শিটের প্রিভিউ*\nটোকেন: *#"+tok+"* · মোট ₹"+ord.optInt("amount")+"\nছবি ঠিক থাকলে *1* লিখুন — তারপর পেমেন্টের অপশন আসবে।\nবদলাতে চাইলে *2* লিখুন · বাতিল *0*\n_This is your passport sheet preview. Reply 1 to confirm, 2 to change, 0 to cancel._";
            JSONObject extra=new JSONObject(); extra.put("to",chat); extra.put("path",out.getAbsolutePath()); extra.put("caption",cap); extra.put("dedupe","pp_preview_"+oid);
            ppDone.add(oid); sp2.edit().putStringSet("pp_done",ppDone).apply();
            NodeBridge.sendControl(this,"send-image",extra);
            Thread.sleep(3000);
            Api.post(this,"agent/pp-preview-sent/"+oid);
          }catch(Exception e){} finally { PP_INFLIGHT.remove(oid); }
        }
        sp2.edit().putStringSet("pp_done",ppDone).apply();
      }catch(Exception e){}
    }catch(Exception e){} }).start();
    h.postDelayed(this::loop,5000);
  }

  // Auto coordination: POST agent/presence ~every 45 s. PC online (Windows
  // heartbeat <60 s + bot on, decided server-side) -> phone bot standby.
  // PC offline on 2 consecutive readings -> phone bot starts (takeover
  // ~105-150 s after PC off: 60 s server window + streak; anti-flap).
  // Old server (404) / any error: change nothing, streak unchanged.
  void presenceCheck(){
    if(!presenceBusy.compareAndSet(false,true))return;
    try{
      String key=Api.normalizeKey(Api.secret(this,"agentkey"));
      if(key.isEmpty())return;
      SharedPreferences sp=getSharedPreferences("agent",0);
      boolean waOn=sp.getBoolean("wa_on",false);
      JSONObject wst=NodeBridge.readStatus(this);
      String waState=!waOn?"off":(wst!=null?wst.optString("state",""):"");
      if(waState.isEmpty())waState="on";
      String ver="2.18";
      try{ver=getPackageManager().getPackageInfo(getPackageName(),0).versionName;}catch(Exception e){}
      JSONObject body=new JSONObject();
      body.put("agent","android"); body.put("bot_on",waOn);
      body.put("wa_state",waState); body.put("version",ver);
      // v2.28: LAN customer-upload URL (QR target) so the counter/website can
      // show it (Windows preferred server-side). Website contract: null when
      // stopped or off Wi-Fi, so any stale URL is cleared.
      String wifiSend=CustomerReceive.url();
      body.put("wifi_send",wifiSend.isEmpty()?JSONObject.NULL:wifiSend);
      JSONObject r=new JSONObject(Api.postJson(this,"agent/presence",body.toString()));
      if(!r.optBoolean("ok"))throw new Exception("presence not ok");
      boolean pcOnline=r.optBoolean("pc_online",false);
      boolean auto=sp.getBoolean("auto_coord",true);
      String coordState=!auto?"Auto OFF \u2014 manual control"
        :pcOnline?"PC online \u2014 phone bot standby (auto)"
        :waOn?"PC offline \u2014 phone bot active (auto)"
        :"PC offline \u2014 phone bot starting (auto)";
      sp.edit().putBoolean("pc_online",pcOnline)
        .putLong("coord_last",System.currentTimeMillis())
        .putString("coord_state",coordState).apply();
      if(pcOnline)offlineStreak=0;
      if(!auto){offlineStreak=0;return;}
      if(pcOnline&&waOn){
        sp.edit().putBoolean("wa_on",false).commit();
        try{NodeBridge.writeConfig(this,Api.secret(this,"agentkey"),Api.secret(this,"geminikey"),null);}catch(Exception e){}
        NodeBridge.sendControl(this,"wa-off",null);
        NodeBridge.appendBridgeLog(this,"auto-coord: PC online -> phone bot standby");
        NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        nm.notify(5,note("PC online \u2014 phone bot standby"));
      }else if(!pcOnline&&!waOn){
        if(++offlineStreak>=2){
          offlineStreak=0;
          NodeBridge.clearStaleStopControl(this);
          sp.edit().putBoolean("wa_on",true).commit();
          try{NodeBridge.writeConfig(this,Api.secret(this,"agentkey"),Api.secret(this,"geminikey"),null);}catch(Exception e){}
          try{
            Intent ns=new Intent(this,NodeService.class);
            if(Build.VERSION.SDK_INT>=26)startForegroundService(ns); else startService(ns);
          }catch(Throwable e){
            // FGS start may be restricted from background on some Android
            // versions; Node config watcher still starts WhatsApp if Node
            // is already running, and opening the app starts NodeService.
            NodeBridge.appendBridgeLog(this,"auto-coord: NodeService start failed: "+e);
          }
          NodeBridge.appendBridgeLog(this,"auto-coord: PC offline -> phone bot starting");
          NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
          nm.notify(5,note("PC offline \u2014 phone bot starting"));
        }
      }
    }catch(Exception e){
      long now=System.currentTimeMillis();
      if(now-lastCoordErrLog>300000){lastCoordErrLog=now;
        NodeBridge.appendBridgeLog(this,"auto-coord: presence check failed ("+e.getMessage()+") - no change");}
    }finally{presenceBusy.set(false);}
  }
  public void onTaskRemoved(Intent root){
    try{Intent i=new Intent(this,PollService.class);
      PendingIntent pi=PendingIntent.getService(this,8,i,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
      AlarmManager am=(AlarmManager)getSystemService(ALARM_SERVICE);
      if(am!=null)am.set(AlarmManager.RTC_WAKEUP,System.currentTimeMillis()+3000,pi);}catch(Exception e){}
    super.onTaskRemoved(root);}
  public void onDestroy(){run=false;looping=false;h.removeCallbacksAndMessages(null);
    // Wi-Fi Share keeps listening while the process lives (its loops
    // re-bind by themselves); process death closes its sockets anyway.
    try{if(wake!=null&&wake.isHeld())wake.release();}catch(Exception e){}
    try{if(wifi!=null&&wifi.isHeld())wifi.release();}catch(Exception e){}
    super.onDestroy();}
}
