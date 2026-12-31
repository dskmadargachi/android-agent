package com.therajesh.agent;
// Android Agent UI — v2.46 App UI Master Prompt (Rajesh order 2026-12-31):
// hierarchy one focal/CTA, 8pt grid, 4 font sizes (32/20/16/12), layered
// glass, ambient light, one purple accent, 44pt+ targets. Logic unchanged.
// v2.42 redesign (Rajesh order 2026-12-28): flat shop
// orange #EA580C, white light / black dark following system theme, compact
// cards, bottom nav reordered by daily use (Queue, WhatsApp, Passport,
// Counter, Tools, Settings). Vector icons only, no emoji, English owner UI.
// UI layer only: every function, handler, endpoint and logic is unchanged.
import android.animation.*; import android.app.*; import android.content.*; import android.content.res.ColorStateList;
import android.graphics.*; import android.graphics.drawable.*; import android.graphics.pdf.PdfRenderer;
import android.hardware.usb.*; import android.net.Uri; import android.os.*; import android.print.*;
import android.text.InputType; import android.webkit.*; import android.text.TextUtils; import android.view.*; import android.widget.*;
import org.json.*; import java.io.*; import java.util.*;

public class MainActivity extends Activity {
  // ---- palette: flat orange brand, light + dark (system theme) ----
  static final int ORANGE = 0xFF7C3AED, ORANGE_DARK = 0xFF5B21B6,
      AMBER = 0xFFF59E0B, GREEN = 0xFF10B981, RED = 0xFFEF4444; // SYNCAGENT violet (names kept)
  static int CREAM, INK, MUTED, PEACH, CARD, BORDER, GREEN_BG, RED_BG,
      WHITE85, WHITE25, INK_SOFT, NAV_MUTED;
  static boolean darkTheme = false;
  void applyTheme() {
    int mode = getResources().getConfiguration().uiMode
        & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
    darkTheme = mode == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    int pref = getSharedPreferences("agent", 0).getInt("theme_pref", -1); // -1 system 0 light 1 dark
    if (pref == 0) darkTheme = false; else if (pref == 1) darkTheme = true;
    if (darkTheme) {
      CREAM = 0xFF0F0F14; CARD = 0xD91E1E2A; INK = 0xFFF5F4FA;
      MUTED = 0xFFA1A1AA; WHITE85 = 0xFFA1A1AA; BORDER = 0x33FFFFFF;
      PEACH = 0xFF2A2145; INK_SOFT = 0xFF1A1A24; NAV_MUTED = 0xFF9CA3AF;
      GREEN_BG = 0xFF123528; RED_BG = 0xFF3A1A1E; WHITE25 = 0xFF1E1E28;
    } else {
      CREAM = 0xFFF4F2FA; CARD = 0xD9FFFFFF; INK = 0xFF17141F;
      MUTED = 0xFF6E6A7E; WHITE85 = 0xFF6E6A7E; BORDER = 0x1F7C3AED;
      PEACH = 0xFFECE7FA; INK_SOFT = 0xFFFFFFFF; NAV_MUTED = 0xFF8A8698;
      GREEN_BG = 0xFFDFF5E9; RED_BG = 0xFFFDECEA; WHITE25 = 0xFFFFFFFF;
    }
  }

  LinearLayout content, navBar, navWrap, list;
  TextView stripCoord, stripWa, stripPrinter; int setupStep=1; String setupKey="", setupGem="", setupIp=""; TextView waUptime;
  ScrollView scroll;
  TextView status, agentPill, waPill, todayBig, todayAmount, todaySub;
  TextView heroBig, heroOrders, heroWaiting, heroCollection;
  LinearLayout chipRow; String queueFilter = "all";
  // WhatsApp screen live views (updated in place by the 2s poll)
  TextView waTitle, waSub, waConn, waErrorText, waLogText; ImageView waTileIcon;
  TextView waPairCode, waPairMsg;
  LinearLayout waTile, waErrorCard, waRestartRow, waPairSection;
  Switch waSwitch; Button waStartBtn; ImageView waQr; EditText waPhone;
  Switch coordSwitch; TextView coordStatus; boolean coordGuard = false;
  boolean waGuard = false; String lastQrKey = ""; Button batteryBtn; TextView batteryText; int loadSeq = 0;
  Handler h = new Handler(Looper.getMainLooper());
  JSONArray orders = new JSONArray();
  String tab = "queue"; String searchQuery = ""; boolean inDetail = false; boolean queuePolling=false; LinearLayout queueErr;
  Bitmap passportPhoto = null;
  String toolMode="menu"; java.util.List<Bitmap> scanPages=new ArrayList<>(); Bitmap idFront=null,idBack=null; WebView p2pView=null; TextView p2pStatus=null,tgStatus=null;
  // Wi-Fi Share (v2.27) screen state
  boolean resumed=false, unlocked=false; int wifiSendJobs=0;
  LinearLayout wifiDeviceList=null; TextView wifiStatus=null, wifiPicked=null, wifiCode=null, wifiSelected=null;
  ProgressBar wifiBar=null; Button wifiSendBtn=null; TextView wifiQueue=null;
  // Customer Receive (v2.28) card views
  ImageView custQr=null; TextView custUrl=null, custStatus=null;
  ProgressBar custBar=null; Button custToggle=null;
  LinearLayout custApproveBox=null; TextView custApproveText=null;
  WifiShare.Device wifiDevice=null;
  java.util.List<Uri> wifiUris=new ArrayList<>();

  android.animation.ObjectAnimator pulseAnim;
  java.util.Set<String> seenOrderIds = new java.util.HashSet<>();
  boolean motionOn() {
    try { return android.provider.Settings.Global.getFloat(
        getContentResolver(), android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f; }
    catch (Exception e) { return true; }
  }
  void animateIn(View v, int delayMs) { // staggered fade + rise, 280ms
    if (!motionOn() || v == null) return;
    v.setAlpha(0f); v.setTranslationY(dp(14));
    v.animate().alpha(1f).translationY(0f).setStartDelay(delayMs)
        .setDuration(280).setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
  }
  void pressAnim(final View v) { // tactile press scale, click still fires
    v.setOnTouchListener((view, ev) -> {
      if (!motionOn()) return false;
      if (ev.getAction() == MotionEvent.ACTION_DOWN)
        view.animate().scaleX(0.97f).scaleY(0.97f).setDuration(90).start();
      else if (ev.getAction() == MotionEvent.ACTION_UP
          || ev.getAction() == MotionEvent.ACTION_CANCEL)
        view.animate().scaleX(1f).scaleY(1f).setDuration(160)
            .setInterpolator(new android.view.animation.OvershootInterpolator(1.4f)).start();
      return false;
    });
  }
  android.animation.ObjectAnimator floatAnim, driftAnim;
  void animateSlide(View v, int delayMs) { // Queue cards: slide from right
    if (!motionOn() || v == null) return;
    v.setAlpha(0f); v.setTranslationX(dp(36));
    v.animate().alpha(1f).translationX(0f).setStartDelay(delayMs).setDuration(320)
        .setInterpolator(new android.view.animation.DecelerateInterpolator(1.7f)).start();
  }
  void animatePop(View v, int delayMs) { // Tools tiles: scale-in + icon pop feel
    if (!motionOn() || v == null) return;
    v.setAlpha(0f); v.setScaleX(0.92f); v.setScaleY(0.92f);
    v.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(delayMs).setDuration(300)
        .setInterpolator(new android.view.animation.OvershootInterpolator(1.5f)).start();
  }
  void animateZoom(View v) { // Passport preview: zoom + fade
    if (!motionOn() || v == null) return;
    v.setAlpha(0f); v.setScaleX(0.94f); v.setScaleY(0.94f);
    v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(340)
        .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
  }
  void springSwitch(View v) { // Settings/WhatsApp toggles: spring bounce
    if (!motionOn() || v == null) return;
    v.animate().scaleX(1.18f).scaleY(1.18f).setDuration(110).withEndAction(() ->
        v.animate().scaleX(1f).scaleY(1f).setDuration(220)
            .setInterpolator(new android.view.animation.OvershootInterpolator(2.2f)).start()).start();
  }
  LinearLayout waveDots(int color) { // Wi-Fi transfer: three pulsing dots
    LinearLayout r = row(); r.setGravity(Gravity.CENTER);
    for (int i = 0; i < 3; i++) {
      View d = new View(this);
      d.setBackground(rounded(color, 999, 0, 0));
      LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(dp(8), dp(8));
      if (i > 0) lp2.leftMargin = dp(8);
      r.addView(d, lp2);
      if (motionOn()) {
        android.animation.ObjectAnimator a =
            android.animation.ObjectAnimator.ofFloat(d, "alpha", 0.25f, 1f);
        a.setDuration(520); a.setStartDelay(i * 170L);
        a.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        a.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        a.start();
      }
    }
    return r;
  }
  void successCheck(String text, Runnable after) { // approve/complete: check draw-in
    if (!motionOn()) { toast(text); if (after != null) after.run(); return; }
    FrameLayout overlay = new FrameLayout(this);
    overlay.setBackgroundColor(0x66000000);
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL); box.setGravity(Gravity.CENTER);
    box.setBackground(rounded(CARD, 24, BORDER, 1));
    box.setPadding(dp(32), dp(24), dp(32), dp(24));
    FrameLayout circle = new FrameLayout(this);
    circle.setBackground(rounded(GREEN, 999, 0, 0));
    ImageView tick = icon(R.drawable.ic_check, Color.WHITE, 40);
    FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(dp(40), dp(40));
    tp.gravity = Gravity.CENTER; circle.addView(tick, tp);
    box.addView(circle, new LinearLayout.LayoutParams(dp(76), dp(76)));
    TextView t = tv(text, 17, INK, true); t.setGravity(Gravity.CENTER);
    box.addView(t, lp(-1, -2, 14));
    FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-2, -2);
    bp.gravity = Gravity.CENTER; overlay.addView(box, bp);
    ((ViewGroup) getWindow().getDecorView()).addView(overlay,
        new FrameLayout.LayoutParams(-1, -1));
    circle.setScaleX(0.4f); circle.setScaleY(0.4f); circle.setRotation(-24f);
    circle.animate().scaleX(1f).scaleY(1f).rotation(0f).setDuration(380)
        .setInterpolator(new android.view.animation.OvershootInterpolator(1.9f)).start();
    box.setAlpha(0f); box.animate().alpha(1f).setDuration(180).start();
    h.postDelayed(() -> {
      overlay.animate().alpha(0f).setDuration(200).withEndAction(() -> {
        ((ViewGroup) getWindow().getDecorView()).removeView(overlay);
        if (after != null) after.run();
      }).start();
    }, 950);
  }
  View liveDot(int color) { // pulsing live/online dot
    View d = new View(this);
    d.setBackground(rounded(color, 999, 0, 0));
    d.setLayoutParams(new LinearLayout.LayoutParams(dp(9), dp(9)));
    if (motionOn()) {
      pulseAnim = android.animation.ObjectAnimator.ofFloat(d, "alpha", 1f, 0.35f);
      pulseAnim.setDuration(900); pulseAnim.setRepeatMode(android.animation.ValueAnimator.REVERSE);
      pulseAnim.setRepeatCount(android.animation.ValueAnimator.INFINITE);
      pulseAnim.start();
    }
    return d;
  }
  SharedPreferences sp() { return getSharedPreferences("agent", 0); }
  int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }
  int grid(int v) { return v <= 0 ? 0 : Math.max(4, Math.round(v / 8f) * 8); } // 8pt grid
  GradientDrawable ambientBg() { // ambient light: accent glow top, fading to base
    GradientDrawable d = new GradientDrawable();
    d.setGradientType(GradientDrawable.RADIAL_GRADIENT);
    d.setGradientCenter(0.5f, 0.08f); d.setGradientRadius(dp(560));
    d.setColors(darkTheme ? new int[]{0xFF34215E, 0xFF17131F, CREAM}
        : new int[]{0xFFE3D9FB, 0xFFF4F2FA, CREAM});
    return d;
  }
  GradientDrawable glass(int radiusDp) { // layered glass card surface
    GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
        darkTheme ? new int[]{0xE62A2A3A, 0xD91A1A24} : new int[]{0xF2FFFFFF, 0xD9FFFFFF});
    d.setCornerRadius(dp(radiusDp));
    d.setStroke(Math.max(1, dp(1)), BORDER);
    return d;
  }
  void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

  // ================= small view helpers =================
  TextView tv(String s, int size, int color, boolean bold) {
    TextView t = new TextView(this);
    t.setText(s); t.setTextSize(size >= 28 ? 32 : size >= 18 ? 20 : size >= 14 ? 16 : 12); // 4 sizes only
    t.setTextColor(color); t.setLineSpacing(0, 1.25f);
    t.setFontFeatureSettings("tnum");
    if (bold) t.setTypeface(null, Typeface.BOLD);
    return t;
  }
  TextView label(String s) { // small caps section label, e.g. TODAY
    TextView t = tv(s, 12, MUTED, true);
    t.setLetterSpacing(0.08f);
    return t;
  }
  GradientDrawable rounded(int bg, int radiusDp, int stroke, int strokeDp) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(bg); d.setCornerRadius(dp(radiusDp));
    if (strokeDp > 0) d.setStroke(dp(strokeDp), stroke);
    return d;
  }
  ImageView icon(int res, int tint, int sizeDp) {
    ImageView iv = new ImageView(this);
    iv.setImageResource(res); iv.setColorFilter(tint);
    iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
    iv.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
    return iv;
  }
  LinearLayout iconTile(int res, int bg, int fg, int tileDp, int iconDp) {
    LinearLayout t = new LinearLayout(this);
    t.setGravity(Gravity.CENTER);
    t.setBackground(rounded(bg, 16, 0, 0));
    t.addView(icon(res, fg, iconDp));
    t.setLayoutParams(new LinearLayout.LayoutParams(dp(tileDp), dp(tileDp)));
    return t;
  }
  void cardTitle(LinearLayout parent, int res, String title, int bg, int fg) {
    LinearLayout r = row();
    r.addView(iconTile(res, bg, fg, 44, 24));
    TextView t = tv(title, 17, INK, true);
    LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1);
    tp.leftMargin = dp(16); r.addView(t, tp);
    parent.addView(r);
  }
  // v2.42 flat design: former gradient helpers now return flat colour
  GradientDrawable grad(int c1, int c2, int radiusDp) {
    GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
        new int[]{c1 == AMBER ? 0xFF7C5CFC : c1, c1 == AMBER ? ORANGE : c2});
    d.setCornerRadius(dp(radiusDp)); return d;
  }
  GradientDrawable gradDiag(int c1, int c2, int radiusDp) {
    int c = c1 == AMBER ? ORANGE : (c1 == 0xFFDBEAFE ? PEACH : c1);
    return rounded(c, radiusDp, 0, 0);
  }
  GradientDrawable grad3(int c1, int c2, int c3, int radiusDp) {
    return rounded(c1 == AMBER ? ORANGE : c1, radiusDp, 0, 0);
  }
  int darken(int c) {
    return Color.rgb((int) (Color.red(c) * 0.88f), (int) (Color.green(c) * 0.88f),
        (int) (Color.blue(c) * 0.88f));
  }
  StateListDrawable pressable(int bg, int radiusDp, int stroke, int strokeDp) {
    StateListDrawable s = new StateListDrawable();
    s.addState(new int[]{android.R.attr.state_pressed},
        rounded(bg == CARD ? PEACH : darken(bg), radiusDp, stroke, strokeDp));
    s.addState(new int[]{}, rounded(bg, radiusDp, stroke, strokeDp));
    return s;
  }
  LinearLayout.LayoutParams lp(int w, int ht, int top) {
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, ht);
    p.topMargin = dp(grid(top));
    return p;
  }
  void add(LinearLayout parent, View child, int top) {
    parent.addView(child, lp(-1, -2, top));
    if (parent == content) animateIn(child, Math.min(parent.getChildCount(), 7) * 45);
  }
  void sectionLabel(String text) {
    TextView t = tv(text, 18, INK, true); t.setLetterSpacing(-0.01f);
    add(content, t, 24);
  }
  LinearLayout row() {
    LinearLayout r = new LinearLayout(this);
    r.setOrientation(LinearLayout.HORIZONTAL);
    r.setGravity(Gravity.CENTER_VERTICAL);
    return r;
  }
  LinearLayout card() { // white 24dp card, hairline border, soft shadow
    LinearLayout c = new LinearLayout(this);
    c.setOrientation(LinearLayout.VERTICAL);
    c.setBackground(glass(20));
    c.setElevation(dp(4)); c.setPadding(dp(16), dp(16), dp(16), dp(16));
    return c;
  }
  TextView pill(String s, int bg, int fg) {
    TextView t = tv(s, 12, fg, true);
    t.setSingleLine(true); t.setEllipsize(TextUtils.TruncateAt.END);
    t.setGravity(Gravity.CENTER);
    t.setPadding(dp(16), dp(8), dp(16), dp(8)); t.setMinHeight(dp(32));
    t.setBackground(rounded(bg, 999, 0, 0));
    return t;
  }
  void setPill(TextView t, String s, int bg, int fg) {
    if (t == null) return;
    t.setText(s); t.setTextColor(fg); t.setBackground(rounded(bg, 999, 0, 0));
  }
  int btnIconRes(String s) {
    String t = s.toLowerCase();
    if (t.contains("print")) return R.drawable.ic_printer;
    if (t.contains("refresh") || t.contains("restart") || t.contains("checking") || t.contains("downloading")) return R.drawable.ic_refresh;
    if (t.contains("update")) return R.drawable.ic_update;
    if (t.contains("whatsapp") || t.contains("pairing")) return R.drawable.ic_chat;
    if (t.contains("photo") || t.contains("sheet") || t.contains("background")) return R.drawable.ic_photo;
    if (t.contains("key") || t.contains("save")) return R.drawable.ic_key;
    if (t.contains("log")) return R.drawable.ic_log;
    if (t.contains("scan")) return R.drawable.ic_scan;
    if (t.contains("card")) return R.drawable.ic_card;
    if (t.contains("telegram")) return R.drawable.ic_telegram;
    if (t.contains("p2p")) return R.drawable.ic_p2p;
    if (t.contains("wi-fi") || t.contains("wifi") || t.contains("discover")) return R.drawable.ic_wifi;
    if (t.contains("send")) return R.drawable.ic_upload;
    if (t.contains("file")) return R.drawable.ic_doc;
    if (t.contains("usb")) return R.drawable.ic_usb;
    if (t.contains("battery") || t.contains("background running")) return R.drawable.ic_battery;
    if (t.contains("cash") || t.contains("approve") || t.contains("open") || t.contains("allow")) return R.drawable.ic_check;
    if (t.contains("queue")) return R.drawable.ic_back;
    if (t.contains("counter") || t.contains("website")) return R.drawable.ic_counter;
    if (t.contains("test") || t.contains("find")) return R.drawable.ic_wifi;
    if (t.contains("reject") || t.contains("stop") || t.contains("logout") || t.contains("cancel")) return R.drawable.ic_close;
    if (t.contains("choose") || t.contains("camera")) return R.drawable.ic_camera;
    if (t.contains("download")) return R.drawable.ic_download;
    if (t.contains("copy")) return R.drawable.ic_copy;
    if (t.contains("generate") || t.contains("make")) return R.drawable.ic_photo;
    if (t.contains("start")) return R.drawable.ic_play;
    if (t.contains("pause")) return R.drawable.ic_pause;
    if (t.contains("add") || t.contains("new")) return R.drawable.ic_plus;
    return 0;
  }
  void styleBtn(Button b, int bg, int fg) {
    Drawable base = bg == CARD ? pressable(CARD, 16, BORDER, 1)
        : bg == PEACH ? pressable(PEACH, 16, 0, 0)
        : bg == ORANGE ? grad(ORANGE, ORANGE_DARK, 16)
        : grad(bg, darken(bg), 16);
    b.setBackground(new RippleDrawable(ColorStateList.valueOf(
        fg == Color.WHITE ? 0x33FFFFFF : 0x227C3AED), base, null));
    b.setTextColor(fg);
    int res = btnIconRes(b.getText().toString());
    if (res != 0) {
      Drawable d = getDrawable(res).mutate();
      d.setTint(fg); d.setBounds(0, 0, dp(20), dp(20));
      b.setCompoundDrawables(d, null, null, null);
      b.setCompoundDrawablePadding(dp(9));
    } else b.setCompoundDrawables(null, null, null, null);
  }
  Button btn(String s, int bg) { // big filled button, preview style
    Button b = new Button(this);
    b.setText(s); b.setAllCaps(false); b.setTextSize(16);
    b.setTypeface(null, Typeface.BOLD);
    b.setStateListAnimator(null);
    b.setMinHeight(dp(56)); b.setElevation(dp(4)); b.setPadding(dp(16), dp(16), dp(16), dp(16));
    styleBtn(b, bg, Color.WHITE); pressAnim(b);
    return b;
  }
  Button outlineBtn(String s, int fg, int border) {
    Button b = btn(s, CARD);
    b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x227C3AED),
        pressable(CARD, 16, border, 1), null));
    b.setTextColor(fg); b.setElevation(dp(1));
    int res = btnIconRes(s);
    if (res != 0) { Drawable d = getDrawable(res).mutate(); d.setTint(fg);
      d.setBounds(0, 0, dp(20), dp(20)); b.setCompoundDrawables(d, null, null, null);
      b.setCompoundDrawablePadding(dp(9)); }
    return b;
  }
  Button smallBtn(String s, int bg, int fg) {
    Button b = btn(s, bg);
    b.setTextColor(fg); b.setTextSize(16);
    b.setMinHeight(dp(48)); b.setMinWidth(0); b.setMinimumWidth(0);
    b.setSingleLine(true); b.setEllipsize(TextUtils.TruncateAt.END);
    b.setPadding(dp(16), dp(8), dp(16), dp(8));
    styleBtn(b, bg, fg);
    b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x227C3AED),
        pressable(bg, 16, bg == CARD ? BORDER : 0, bg == CARD ? 1 : 0), null));
    return b;
  }
  EditText input(String hint, int type) {
    EditText e = new EditText(this);
    e.setHint(hint); e.setHintTextColor(MUTED);
    e.setTextSize(16); e.setTextColor(INK); e.setSingleLine(true);
    e.setInputType(type);
    e.setBackground(glass(16)); e.setMinHeight(dp(56));
    e.setPadding(dp(16), dp(16), dp(16), dp(16));
    return e;
  }
  void divider(LinearLayout parent) {
    View v = new View(this);
    v.setBackgroundColor(BORDER);
    LinearLayout.LayoutParams p = lp(-1, Math.max(1, dp(1)), 10);
    p.bottomMargin = dp(8);
    parent.addView(v, p);
  }
  void infoRow(LinearLayout parent, String name, String value, int top) {
    LinearLayout r = row();
    r.addView(tv(name, 15, MUTED, false), new LinearLayout.LayoutParams(0, -2, 1));
    TextView v = tv(value, 15, INK, true);
    v.setGravity(Gravity.END);
    r.addView(v, new LinearLayout.LayoutParams(0, -2, 1.4f));
    parent.addView(r, lp(-1, -2, top));
  }
  // Header (Design B): white logo tile, white title/subtitle, translucent
  // bell circle on the orange gradient.
  void header(String title, String subtitle) {
    // SYNCAGENT top bar: violet logo tile, Hub Switcher pill, search/bell/theme
    LinearLayout r = row();
    FrameLayout tile = new FrameLayout(this);
    tile.setBackground(grad(0xFF7C5CFC, ORANGE_DARK, 13));
    TextView mark = tv("R", 20, Color.WHITE, true); mark.setGravity(Gravity.CENTER);
    FrameLayout.LayoutParams mp = new FrameLayout.LayoutParams(-1, -1);
    tile.addView(mark, mp);
    tile.setContentDescription("Shop Agent");
    r.addView(tile, new LinearLayout.LayoutParams(dp(40), dp(40)));
    LinearLayout hub = row();
    hub.setBackground(rounded(CARD, 999, BORDER, 1));
    hub.setPadding(dp(16), dp(8), dp(16), dp(8));
    hub.setClickable(true); hub.setFocusable(true);
    hub.setContentDescription("Hub Switcher - WhatsApp and PC coordination");
    hub.addView(tv("Hub Switcher", 13, INK, true));
    View dot = new View(this);
    boolean hubOn = sp().getBoolean("wa_on", false) || sp().getBoolean("pc_online", false);
    dot.setBackground(rounded(hubOn ? GREEN : RED, 999, 0, 0));
    LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(8), dp(8));
    dlp.leftMargin = dp(8); hub.addView(dot, dlp);
    hub.setOnClickListener(v -> { tab = "whatsapp"; home(); });
    LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-2, -2);
    hlp.leftMargin = dp(8); r.addView(hub, hlp);
    r.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
    if (navWrap != null && navWrap.getVisibility() == View.VISIBLE) {
      r.addView(iconBtn(R.drawable.ic_search, "Search orders", v -> searchOrders()));
      LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(44), dp(44));
      blp.leftMargin = dp(8);
      r.addView(iconBtn(R.drawable.ic_bell, "Notifications - open queue", v -> {
        tab = "queue"; home();
        toast(sp().getBoolean("paused", false) ? "Queue is paused" : "Live queue - new orders appear here");
      }), blp);
      LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(dp(44), dp(44));
      tlp.leftMargin = dp(8);
      r.addView(iconBtn(R.drawable.ic_theme, "Switch light or dark theme", v -> {
        sp().edit().putInt("theme_pref", darkTheme ? 0 : 1).apply(); recreate();
      }), tlp);
    }
    content.addView(r, lp(-1, -2, 2));
    // Greeting / screen title with waveform (design)
    LinearLayout gr = row();
    LinearLayout col = new LinearLayout(this);
    col.setOrientation(LinearLayout.VERTICAL);
    TextView t = tv(title, 32, INK, true); t.setLetterSpacing(-0.02f);
    t.setSingleLine(true); t.setEllipsize(TextUtils.TruncateAt.END);
    TextView sub = tv(subtitle, 13, MUTED, false);
    sub.setSingleLine(true); sub.setEllipsize(TextUtils.TruncateAt.END);
    col.addView(t); col.addView(sub, lp(-1, -2, 2));
    gr.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
    gr.addView(waveform());
    content.addView(gr, lp(-1, -2, 18));
    if (navWrap != null && navWrap.getVisibility() == View.VISIBLE) statusStrip();
  }
  LinearLayout waveform() { // violet bars, decorative, flat (low-RAM)
    LinearLayout w = row(); w.setGravity(Gravity.CENTER_VERTICAL);
    int[] hs = {6, 12, 20, 28, 16, 24, 10, 18, 8, 14, 6};
    for (int i = 0; i < hs.length; i++) {
      View b = new View(this);
      b.setBackground(rounded(i % 3 == 0 ? 0xFFB9A6F2 : ORANGE, 999, 0, 0));
      LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(dp(3), dp(hs[i]));
      if (i > 0) lp2.leftMargin = dp(4);
      w.addView(b, lp2);
    }
    return w;
  }
  void searchOrders() {
    EditText e = input("Token, name or phone", InputType.TYPE_CLASS_TEXT);
    e.setText(searchQuery);
    new AlertDialog.Builder(this).setTitle("Search orders").setView(e)
        .setPositiveButton("Search", (d, w) -> {
          searchQuery = e.getText().toString().trim().toLowerCase();
          tab = "queue"; home();
        })
        .setNeutralButton("Clear", (d, w) -> { searchQuery = ""; tab = "queue"; home(); })
        .setNegativeButton("Cancel", null).show();
  }
  FrameLayout iconBtn(int res, String desc, View.OnClickListener click) {
    FrameLayout f = new FrameLayout(this);
    f.setBackground(rounded(CARD, 999, BORDER, 1));
    f.setClickable(true); f.setFocusable(true); f.setContentDescription(desc);
    ImageView iv = icon(res, INK, 22);
    FrameLayout.LayoutParams ip = new FrameLayout.LayoutParams(dp(22), dp(22));
    ip.gravity = Gravity.CENTER; f.addView(iv, ip);
    f.setOnClickListener(click);
    f.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
    return f;
  }
  void statusStrip() { // persistent, truthful live state on every tab
    LinearLayout strip = row();
    stripCoord = pill("", PEACH, ORANGE_DARK);
    stripWa = pill("", PEACH, ORANGE_DARK);
    stripPrinter = pill("", PEACH, ORANGE_DARK);
    strip.addView(stripCoord, new LinearLayout.LayoutParams(0, -2, 1.25f));
    LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(0, -2, 1);
    wlp.leftMargin = dp(8); strip.addView(stripWa, wlp);
    LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, -2, 1.1f);
    plp.leftMargin = dp(8); strip.addView(stripPrinter, plp);
    content.addView(strip, lp(-1, -2, 10));
    refreshStatusStrip();
  }
  void refreshStatusStrip() {
    if (stripCoord == null) return;
    boolean pc = sp().getBoolean("pc_online", false);
    boolean on = sp().getBoolean("wa_on", false);
    if (on) setPill(stripCoord, "Phone Active", GREEN_BG, GREEN);
    else if (pc) setPill(stripCoord, "PC Online \u00b7 Standby", PEACH, ORANGE_DARK);
    else setPill(stripCoord, "PC Offline", 0xFFFEF3C7, 0xFFB45309);
    JSONObject st = readWaStatus();
    boolean ready = on && st != null && st.optString("state", "").equals("ready");
    if (ready) setPill(stripWa, "\u25cf WA Live", GREEN_BG, GREEN);
    else if (on) setPill(stripWa, "\u25cf WA Starting", 0xFFFEF3C7, 0xFFB45309);
    else setPill(stripWa, "\u25cf WA Off", RED_BG, RED);
    String ip = sp().getString("printer_ip", "").trim();
    if (ip.isEmpty()) { setPill(stripPrinter, "Printer Offline", RED_BG, RED); return; }
    setPill(stripPrinter, "Printer Checking", PEACH, ORANGE_DARK);
    final TextView target = stripPrinter;
    new Thread(() -> {
      IppPrint.PrinterInfo pi = IppPrint.getPrinterAttributes(ip);
      h.post(() -> { if (target == stripPrinter)
        setPill(target, pi.ok ? "Printer Ready" : "Printer Offline",
            pi.ok ? GREEN_BG : RED_BG, pi.ok ? GREEN : RED); });
    }).start();
  }
  void sectionTitle(String title, String right) {
    LinearLayout r = row();
    r.addView(tv(title, 21, INK, true), new LinearLayout.LayoutParams(0, -2, 1));
    if (right != null) r.addView(tv(right, 13, WHITE85, false));
    content.addView(r, lp(-1, -2, 22));
  }

  // ================= shell + bottom nav =================
  protected void onCreate(Bundle b) {
    super.onCreate(b);
    applyTheme();
    if (Build.VERSION.SDK_INT >= 33)
      requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
    getWindow().setStatusBarColor(CREAM);
    getWindow().setNavigationBarColor(CREAM);
    getWindow().getDecorView().setSystemUiVisibility(darkTheme ? 0
        : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    LinearLayout shell = new LinearLayout(this);
    shell.setOrientation(LinearLayout.VERTICAL);
    shell.setBackground(ambientBg());
    scroll = new ScrollView(this);
    scroll.setFillViewport(true);
    content = new LinearLayout(this);
    content.setOrientation(LinearLayout.VERTICAL);
    content.setPadding(dp(16), dp(16), dp(16), dp(24));
    scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
    shell.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    // Bottom nav (Design B): floating white pill bar, orange selected pill.
    navWrap = new LinearLayout(this);
    navWrap.setOrientation(LinearLayout.VERTICAL);
    navWrap.setPadding(dp(16), dp(8), dp(16), dp(16));
    navWrap.setBackgroundColor(0x00000000);
    navBar = new LinearLayout(this);
    navBar.setOrientation(LinearLayout.HORIZONTAL);
    navBar.setBackground(glass(24)); navBar.setElevation(dp(8));
    navBar.setPadding(dp(8), dp(8), dp(8), dp(8));
    navWrap.addView(navBar, new LinearLayout.LayoutParams(-1, -2));
    shell.addView(navWrap, new LinearLayout.LayoutParams(-1, -2));
    setContentView(shell);
    Api.migrateSiteSettings(this);   // v2.21: therajesh.shop -> rajeshshop.in in stored settings (login/keys kept)
    if (Api.secret(this, "agentkey") == null) setup(); else pinGate();
    handleWifiIntent(getIntent());
  }
  protected void onNewIntent(Intent i) {
    super.onNewIntent(i);
    setIntent(i);
    handleWifiIntent(i);
  }
  // Tapping a Wi-Fi Share notification: open the Wi-Fi Share screen (only
  // past the PIN gate); the Open Folder action opens the received folder.
  void handleWifiIntent(Intent i) {
    if (i == null) return;
    boolean open = i.getBooleanExtra("wifi_open", false);
    boolean folder = i.getBooleanExtra("wifi_open_folder", false);
    String sub = i.getStringExtra("wifi_folder");
    if (!open && !folder) return;
    i.removeExtra("wifi_open"); i.removeExtra("wifi_open_folder");
    i.removeExtra("wifi_folder");
    final String folderSub = sub == null || sub.isEmpty() ? "RajeshShare" : sub;
    new Handler(Looper.getMainLooper()).postDelayed(() -> {
      if (unlocked) { tab = "tools"; toolMode = "wifi"; home(); }
      if (folder && unlocked) openReceivedFolder(folderSub);
    }, 350);
  }
  void openWifiFolder() { openReceivedFolder("RajeshShare"); }
  void openReceivedFolder(String sub) {
    String path = "Documents/Android Agent/" + sub;
    String[] docs = {"primary:Documents/Android Agent/" + sub,
        "primary:Documents/Android Agent/RajeshShare",
        "primary:Documents/Android Agent", "primary:Documents"};
    for (String d : docs) {
      try {
        Uri uri = android.provider.DocumentsContract.buildDocumentUri(
            "com.android.externalstorage.documents", d);
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, "vnd.android.document/directory");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(i);
        return;
      } catch (Exception ignored) {}
    }
    toast("Received files are in " + path + " \u2014 open the Files app, then Documents");
  }
  protected void onDestroy() { h.removeCallbacksAndMessages(null); super.onDestroy(); }
  public void onBackPressed() {
    if (inDetail) { tab = "queue"; home(); } else super.onBackPressed();
  }
  void buildNav() {
    navBar.removeAllViews();
    // SYNCAGENT bottom: Dashboard / Services / centre Search FAB / Reports / Account
    // Dashboard=Queue hub, Services=Tools, Reports=Counter, Account=Settings.
    // WhatsApp + Passport stay one tap away in the Service Hub tiles.
    String[][] defs = {{"queue", "Dashboard", "ic_home"}, {"tools", "Services", "ic_tools"},
        {"counter", "Reports", "ic_counter"}, {"settings", "Account", "ic_person"}};
    int[] navIcons = {R.drawable.ic_home, R.drawable.ic_tools,
        R.drawable.ic_counter, R.drawable.ic_person};
    for (int i = 0; i < defs.length; i++) {
      if (i == 2) { // centre FAB: real order search (no fake voice)
        FrameLayout fabWrap = new FrameLayout(this);
        FrameLayout fab = new FrameLayout(this);
        fab.setBackground(grad(0xFF7C5CFC, ORANGE_DARK, 999));
        fab.setElevation(dp(6)); fab.setClickable(true); fab.setFocusable(true);
        fab.setContentDescription("Search orders");
        ImageView fi = icon(R.drawable.ic_search, Color.WHITE, 24);
        FrameLayout.LayoutParams fip = new FrameLayout.LayoutParams(dp(24), dp(24));
        fip.gravity = Gravity.CENTER; fab.addView(fi, fip);
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(dp(56), dp(56));
        flp.gravity = Gravity.CENTER_HORIZONTAL | Gravity.TOP;
        flp.topMargin = 0; fabWrap.addView(fab, flp);
        fab.setOnClickListener(v -> searchOrders());
        pressAnim(fab);
        navBar.addView(fabWrap, new LinearLayout.LayoutParams(0, dp(64), 1));
      }
      final String key = defs[i][0];
      boolean sel = tab.equals(key)
          || (key.equals("queue") && (tab.equals("whatsapp") || tab.equals("passport")));
      LinearLayout item = new LinearLayout(this);
      item.setOrientation(LinearLayout.VERTICAL);
      item.setGravity(Gravity.CENTER);
      item.setPadding(dp(4), dp(8), dp(4), dp(4)); item.setMinimumHeight(dp(60));
      item.setContentDescription(defs[i][1]);
      item.setClickable(true); item.setFocusable(true);
      ImageView icon = icon(navIcons[i], sel ? ORANGE : NAV_MUTED, 22);
      item.addView(icon);
      TextView lab = tv(defs[i][1], 11, sel ? ORANGE : NAV_MUTED, sel);
      lab.setGravity(Gravity.CENTER); lab.setSingleLine(true);
      item.addView(lab, lp(-1, -2, 3));
      item.setOnClickListener(v -> { tab = key; home(); });
      navBar.addView(item, new LinearLayout.LayoutParams(0, -2, 1));
    }
  }
  void showScreen(boolean withNav) {
    h.removeCallbacksAndMessages(null);
    if (pulseAnim != null) { pulseAnim.cancel(); pulseAnim = null; }
    if (floatAnim != null) { floatAnim.cancel(); floatAnim = null; }
    if (driftAnim != null) { driftAnim.cancel(); driftAnim = null; }
    if (motionOn() && content != null) {
      content.setAlpha(0f); content.setTranslationY(dp(10));
      content.animate().alpha(1f).translationY(0f).setDuration(240)
          .setInterpolator(new android.view.animation.DecelerateInterpolator(1.5f)).start();
    }
    content.removeAllViews();
    navWrap.setVisibility(withNav ? View.VISIBLE : View.GONE);
    if (withNav) buildNav();
    scroll.post(() -> scroll.scrollTo(0, 0));
  }
  void home() {
    inDetail = false;
    unlocked = true;
    WifiShare.start(this);   // v2.26: auto-connect discovery + receive, always on
    try { // Node always runs (signature verify); WhatsApp only if wa_on
      NodeBridge.writeConfig(this, Api.secret(this, "agentkey"), Api.secret(this, "geminikey"), null);
      Intent ns = new Intent(this, NodeService.class);
      if (Build.VERSION.SDK_INT >= 26) startForegroundService(ns); else startService(ns);
    } catch (Exception e) {}
    try {
      Intent s = new Intent(this, PollService.class);
      if (Build.VERSION.SDK_INT >= 26) startForegroundService(s); else startService(s);
    } catch (Exception e) {}
    showScreen(true);
    if (tab.equals("queue")) queue();
    else if (tab.equals("counter")) counter();
    else if (tab.equals("passport")) passport();
    else if (tab.equals("whatsapp")) whatsapp();
    else if (tab.equals("tools")) tools();
    else settings();
  }

  // ================= battery / background keep-alive =================
  boolean batteryExempt() {
    try { PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
      return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    } catch (Exception e) { return false; }
  }
  void requestBatteryExemption() {
    if (batteryExempt()) { toast("Background running is already allowed"); return; }
    try {
      Intent i = new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
          Uri.parse("package:" + getPackageName()));
      startActivity(i);
    } catch (Exception e) {
      try { startActivity(new Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); }
      catch (Exception e2) { toast("Open Settings → Apps → Android Agent → Battery → Unrestricted"); }
    }
  }
  LinearLayout batteryCard() {
    LinearLayout c = card();
    cardTitle(c, R.drawable.ic_battery, "Background Running", PEACH, ORANGE);
    batteryText = tv("", 14, MUTED, false);
    add(c, batteryText, 10);
    batteryBtn = btn("Allow Background Running", ORANGE);
    add(c, batteryBtn, 12);
    batteryBtn.setOnClickListener(v -> requestBatteryExemption());
    refreshBatteryCard();
    return c;
  }
  void refreshBatteryCard() {
    if (batteryText == null || batteryBtn == null) return;
    if (batteryExempt()) {
      batteryText.setText("Allowed — Android will not stop the WhatsApp bot or order alerts when the screen is off.");
      batteryBtn.setText("Background Running Allowed");
      styleBtn(batteryBtn, GREEN, Color.WHITE); batteryBtn.setEnabled(false);
    } else {
      batteryText.setText("Not allowed yet. Tap below and choose Allow, otherwise Android may stop the WhatsApp bot when the screen is off and the connection will break.");
      batteryBtn.setText("Allow Background Running");
      styleBtn(batteryBtn, ORANGE, Color.WHITE); batteryBtn.setEnabled(true);
    }
  }
  protected void onResume() {
    super.onResume();
    resumed = true;
    // Wi-Fi Share: live device list / progress / incoming popup while open.
    WifiShare.setListener(new WifiShare.Listener() {
      public void onDevicesChanged() {
        h.post(() -> { if (tab.equals("tools") && toolMode.equals("wifi")) refreshWifiDevices(); });
      }
      public void onProgress(String text, int pct, boolean active) {
        h.post(() -> {
          if (wifiStatus != null && tab.equals("tools") && toolMode.equals("wifi")) {
            wifiStatus.setText(text);
            wifiStatus.setTextColor(text.contains("Complete") ? GREEN : MUTED);
            if (wifiBar != null) {
              wifiBar.setVisibility(active || pct == 100 ? View.VISIBLE : View.GONE);
              if (pct >= 0) wifiBar.setProgress(pct, motionOn());
            }
            if (wifiQueue != null) wifiQueue.setText(WifiShare.queueStatus());
          }
        });
      }
    });
    CustomerReceive.setListener((text, pct, active) -> h.post(() -> {
      if (custStatus != null && tab.equals("tools") && toolMode.equals("wifi")) {
        custStatus.setText(text);
        custStatus.setTextColor(text.contains("Complete") ? GREEN : MUTED);
        if (custBar != null) {
          custBar.setVisibility(active || pct == 100 ? View.VISIBLE : View.GONE);
          if (pct >= 0) custBar.setProgress(pct, motionOn());
        }
        refreshCustomerCard();
      }
    }));
    refreshBatteryCard();
    if (tab.equals("whatsapp")) updateWa();
    updateWaPill();
  }
  protected void onPause() {
    resumed = false;
    WifiShare.setListener(null);
    CustomerReceive.setListener(null);
    super.onPause();
  }
  // ================= setup / PIN =================
  void setup() { // 3-step wizard: key -> printer -> PIN
    showScreen(false);
    header("Android Agent", "Setup · Step " + setupStep + " of 3");
    LinearLayout c = card();
    if (setupStep == 1) {
      c.addView(tv("1 · Agent Key", 20, INK, true));
      add(c, tv("Paste the AGENT_KEY from the PC config.env. Gemini key is optional.", 15, MUTED, false), 8);
      EditText key = input("Agent key", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
      key.setText(setupKey); add(c, key, 16);
      LinearLayout r = row();
      Button paste = outlineBtn("Paste", ORANGE_DARK, BORDER);
      r.addView(paste, new LinearLayout.LayoutParams(0, -2, 1));
      Button qr = outlineBtn("Scan QR", ORANGE_DARK, BORDER);
      LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(0, -2, 1);
      qlp.leftMargin = dp(8); r.addView(qr, qlp);
      add(c, r, 12);
      paste.setOnClickListener(v -> {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0)
          key.setText(String.valueOf(cm.getPrimaryClip().getItemAt(0).coerceToText(this)));
        else toast("Clipboard is empty");
      });
      // TODO: no QR-code decoder library in this app yet — paste is the working route.
      qr.setOnClickListener(v -> toast("QR scan not available yet — use Paste"));
      EditText gem = input("Gemini API key (optional)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
      gem.setText(setupGem); add(c, gem, 12);
      Button next = btn("Next", ORANGE); add(c, next, 18);
      next.setOnClickListener(v -> {
        setupKey = Api.normalizeKey(key.getText().toString());
        setupGem = gem.getText().toString().trim();
        if (setupKey.length() < 8) { toast("Paste the AGENT_KEY correctly"); return; }
        setupStep = 2; setup();
      });
    } else if (setupStep == 2) {
      c.addView(tv("2 · Printer Setup", 20, INK, true));
      add(c, tv("Auto-scan the shop Wi-Fi for the printer, or type its IP. You can skip and set it later in Settings.", 15, MUTED, false), 8);
      EditText ip = input("Printer IP, e.g. 192.168.1.50", InputType.TYPE_CLASS_TEXT);
      ip.setText(setupIp); add(c, ip, 16);
      Button scan = outlineBtn("Auto-Scan Printer", ORANGE_DARK, BORDER); add(c, scan, 12);
      scan.setOnClickListener(v -> {
        toast("Searching 6s…"); final boolean[] found = {false};
        IppPrint.discover(this, 6000, new IppPrint.DiscoveryCallback() {
          public void onFound(IppPrint.DiscoveredPrinter pr) { found[0] = true;
            h.post(() -> { ip.setText(pr.host); toast("Found: " + pr.name + " " + pr.host); }); }
          public void onError(String e) { h.post(() -> toast(e)); }
          public void onFinished() { h.post(() -> { if (!found[0]) toast("No printer found — type the IP or Skip"); }); }
        });
      });
      LinearLayout r = row();
      Button skip = outlineBtn("Skip", INK, BORDER);
      r.addView(skip, new LinearLayout.LayoutParams(0, -2, 1));
      Button next = btn("Next", ORANGE);
      LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, -2, 1);
      nlp.leftMargin = dp(8); r.addView(next, nlp);
      add(c, r, 18);
      skip.setOnClickListener(v -> { setupIp = ""; setupStep = 3; setup(); });
      next.setOnClickListener(v -> { setupIp = ip.getText().toString().trim(); setupStep = 3; setup(); });
    } else {
      c.addView(tv("3 · Security PIN", 20, INK, true));
      add(c, tv("Set a 4-digit PIN for daily unlock (optional but recommended).", 15, MUTED, false), 8);
      EditText pin = input("4-digit PIN", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
      add(c, pin, 16);
      Button save = btn("Save & Open", ORANGE); add(c, save, 18);
      TextView err = tv("", 14, RED, true); err.setVisibility(View.GONE); add(c, err, 12);
      save.setOnClickListener(v -> {
        if (pin.getText().length() > 0 && pin.getText().length() != 4) { toast("PIN must be 4 digits"); return; }
        save.setEnabled(false); save.setText("Checking key with website…"); err.setVisibility(View.GONE);
        new Thread(() -> {
          String e = Api.validateAgentKey(setupKey);
          h.post(() -> {
            save.setEnabled(true); save.setText("Save & Open");
            if (!e.isEmpty()) { err.setText(e); err.setVisibility(View.VISIBLE); return; }
            Api.saveSecret(this, "agentkey", setupKey);
            if (setupGem.length() > 8) Api.saveSecret(this, "geminikey", setupGem);
            if (pin.getText().length() == 4) Api.saveSecret(this, "pin", pin.getText().toString());
            if (!setupIp.isEmpty()) sp().edit().putString("printer_ip", setupIp).apply();
            setupStep = 1; toast("Agent key OK"); tab = "queue"; home();
          });
        }).start();
      });
    }
    add(content, c, 20);
  }
  void pinGate() {
    String pin = Api.secret(this, "pin");
    if (pin == null) { home(); return; }
    showScreen(false);
    header("Android Agent", "Digital Seva Kendra · rajeshshop.in");
    LinearLayout c = card();
    c.addView(tv("Enter PIN", 20, INK, true));
    final StringBuilder entered = new StringBuilder();
    TextView dots = tv("○ ○ ○ ○", 28, ORANGE, true); dots.setGravity(Gravity.CENTER);
    add(c, dots, 16);
    Runnable refresh = () -> {
      StringBuilder d = new StringBuilder();
      for (int i = 0; i < 4; i++) d.append(i < entered.length() ? "● " : "○ ");
      dots.setText(d.toString().trim());
    };
    String[][] keys = {{"1","2","3"},{"4","5","6"},{"7","8","9"},{"","0","⌫"}};
    for (String[] kr : keys) {
      LinearLayout r = row();
      for (String k : kr) {
        Button b = outlineBtn(k.isEmpty() ? " " : k, INK, BORDER);
        b.setTextSize(20); b.setMinHeight(dp(64));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, -2, 1);
        if (r.getChildCount() > 0) blp.leftMargin = dp(8);
        r.addView(b, blp);
        b.setOnClickListener(v -> {
          if (k.isEmpty()) return;
          if (k.equals("⌫")) { if (entered.length() > 0) entered.deleteCharAt(entered.length() - 1); }
          else if (entered.length() < 4) entered.append(k);
          refresh.run();
          if (entered.length() == 4) {
            if (pin.equals(entered.toString())) home();
            else { toast("Wrong PIN"); entered.setLength(0); refresh.run(); }
          }
        });
      }
      add(c, r, 10);
    }
    if (Build.VERSION.SDK_INT >= 29) {
      Button bio = btn("Fingerprint Unlock", ORANGE); add(c, bio, 16);
      bio.setOnClickListener(v -> biometricUnlock());
    }
    add(content, c, 20);
  }
  void biometricUnlock() { // real BiometricPrompt (API 29+), no extra library
    try {
      android.hardware.biometrics.BiometricManager bm =
          (android.hardware.biometrics.BiometricManager) getSystemService(BIOMETRIC_SERVICE);
      if (bm == null || bm.canAuthenticate() != android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS) {
        toast("Fingerprint not set up on this phone — use PIN"); return;
      }
      android.hardware.biometrics.BiometricPrompt prompt =
          new android.hardware.biometrics.BiometricPrompt.Builder(this)
              .setTitle("Unlock Android Agent").setNegativeButton("Use PIN",
                  getMainExecutor(), (d, w) -> {}).build();
      prompt.authenticate(new android.os.CancellationSignal(), getMainExecutor(),
          new android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
            public void onAuthenticationSucceeded(android.hardware.biometrics.BiometricPrompt.AuthenticationResult r) { home(); }
            public void onAuthenticationError(int code, CharSequence msg) { toast(String.valueOf(msg)); }
          });
    } catch (Exception e) { toast("Fingerprint unavailable — use PIN"); }
  }

  // ================= shared order formatting =================
  String money(String raw) {
    try {
      double d = Double.parseDouble(raw);
      return "₹" + (d == Math.floor(d) ? String.valueOf((long) d) : String.valueOf(d));
    } catch (Exception e) { return "₹" + raw; }
  }
  int pages(JSONObject o) {
    JSONObject po = o.optJSONObject("printOptions");
    int p = po != null ? po.optInt("totalPages", 0) : 0;
    if (p <= 0) p = o.optInt("totalPages", 0);
    if (p <= 0) {
      JSONArray f = o.optJSONArray("files");
      if (f != null) for (int i = 0; i < f.length(); i++)
        p += f.optJSONObject(i) != null ? f.optJSONObject(i).optInt("pages", 0) : 0;
    }
    return p;
  }
  String serviceLabel(JSONObject o) {
    JSONObject po = o.optJSONObject("printOptions");
    String kind = po != null ? po.optString("kind", "doc") : "doc";
    String source = o.optString("source", "").toLowerCase();
    if (kind.equals("passport")) {
      int photos = po != null ? po.optInt("photos", 0) : 0;
      return "Passport Photo" + (photos > 0 ? " · " + photos + " PIC" : "");
    }
    if (kind.contains("id") || kind.contains("pvc")) return "ID / PVC Card";
    String base = source.contains("web") || source.equals("") ? "Web Print" : source.contains("whats") || source.equals("wa") ? "WhatsApp Print"
        : source.contains("tele") || source.equals("tg") ? "Telegram Print" : "Document Print";
    int p = pages(o);
    if (p > 0) return base + " · " + p + (p == 1 ? " page" : " pages");
    return base + " · " + (po != null && po.optBoolean("color") ? "Colour" : "B&W");
  }
  String fileNames(JSONObject o) {
    JSONArray f = o.optJSONArray("files");
    StringBuilder sb = new StringBuilder();
    if (f != null) for (int i = 0; i < f.length(); i++) {
      if (sb.length() > 0) sb.append("\n");
      sb.append(f.optJSONObject(i) != null ? f.optJSONObject(i).optString("name") : "");
    }
    return sb.toString().trim();
  }
  String paymentLabel(JSONObject o) {
    String pay = o.optString("pay_status", ""), s = o.optString("status", "");
    if (pay.equals("paid")) return "UPI Paid";
    if (pay.equals("cash_received")) return "Cash Received";
    if (pay.equals("free")) return "Free";
    if (s.equals("cash_wait") || s.equals("wa_wait") || s.equals("pay_choose")) return "Cash Waiting";
    if (s.equals("pay_wait")) return "Payment Waiting";
    return "Payment Pending";
  }
  TextView statusPill(JSONObject o) {
    String st = o.optString("status", ""), pay = o.optString("pay_status", "");
    if (pay.equals("paid")) return pill("PAID \u2713", PEACH, ORANGE_DARK);
    if (st.equals("cash_wait") || st.equals("wa_wait") || st.equals("pay_choose"))
      return pill("CASH", 0xFFFEF3C7, 0xFFB45309);
    if (st.equals("pay_wait")) return pill("PAY WAIT", 0xFFFEF3C7, 0xFFB45309);
    if (st.equals("pp_preview")) return pill("PREVIEW", PEACH, ORANGE_DARK);
    if (st.equals("approved")) return pill("READY", GREEN_BG, GREEN);
    if (st.equals("printing")) return pill("PRINTING", PEACH, ORANGE_DARK);
    if (st.equals("error")) return pill("ERROR", RED_BG, RED);
    if (st.equals("printed")) return pill("DONE \u2713", GREEN_BG, GREEN);
    if (st.equals("rejected")) return pill("REJECTED", RED_BG, RED);
    if (pay.equals("cash_received")) return pill("CASH \u2713", GREEN_BG, GREEN);
    return pill(st.isEmpty() ? "PENDING" : st.toUpperCase(), PEACH, ORANGE_DARK);
  }
  boolean isWaiting(String st) {
    return st.equals("cash_wait") || st.equals("pay_wait") || st.equals("wa_wait")
        || st.equals("pay_choose") || st.equals("pp_preview") || st.equals("pending");
  }
  boolean shopOpenNow() { // shop hours 7:30 AM – 8:00 PM IST
    Calendar c = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata"));
    int mins = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE);
    return mins >= 450 && mins < 1200;
  }

  // ================= Queue (Design B hero + chips + order cards) =================
  LinearLayout statTile(String value, String label) {
    LinearLayout t = new LinearLayout(this);
    t.setOrientation(LinearLayout.VERTICAL);
    t.setBackground(glass(16)); t.setElevation(dp(2));
    t.setPadding(dp(16), dp(16), dp(16), dp(16));
    t.setMinimumHeight(dp(88));
    TextView v = tv(value, label.equals("Collection") ? 20 : 32, INK, true);
    v.setSingleLine(true); v.setEllipsize(TextUtils.TruncateAt.END);
    t.addView(v);
    TextView l = tv(label, 11, MUTED, false);
    l.setTextSize(12); l.setLetterSpacing(-0.01f);
    l.setSingleLine(true); l.setEllipsize(TextUtils.TruncateAt.END);
    t.addView(l, lp(-1, -2, 1));
    t.setTag(v);
    return t;
  }
  void updateHeroBot() {
    if (heroBig == null) return;
    boolean on = sp().getBoolean("wa_on", false);
    boolean auto = sp().getBoolean("auto_coord", true);
    boolean pc = sp().getBoolean("pc_online", false);
    String a, b;
    if (on) {
      JSONObject st = readWaStatus();
      boolean ready = st != null && st.optString("state", "").equals("ready");
      a = "Phone Bot \u00b7 "; b = ready ? "Online" : "Starting";
    } else if (auto && pc) { a = "PC Primary \u00b7 "; b = "Phone Standby"; }
    else if (auto) { a = "PC Offline \u00b7 "; b = "Phone Starting"; }
    else { a = "PC Primary \u00b7 "; b = "Phone OFF"; }
    android.text.SpannableString ss = new android.text.SpannableString(a + b);
    ss.setSpan(new android.text.style.ForegroundColorSpan(MUTED), 0, a.length(), 0);
    ss.setSpan(new android.text.style.ForegroundColorSpan(INK),
        a.length(), a.length() + b.length(), 0);
    heroBig.setText(ss);
  }
  void buildChips() {
    if (chipRow == null) return;
    chipRow.removeAllViews();
    String[][] defs = {{"all", "All"}, {"website", "Website"},
        {"whatsapp", "WhatsApp"}, {"pending", "Pending"}, {"paused", "Paused"}};
    for (String[] d : defs) {
      final String key = d[0];
      boolean sel = queueFilter.equals(key);
      TextView chip = tv(d[1], 13, sel ? Color.WHITE : MUTED, true);
      chip.setGravity(Gravity.CENTER); chip.setSingleLine(true);
      chip.setMinHeight(dp(44));
      chip.setPadding(dp(16), dp(8), dp(16), dp(8));
      chip.setBackground(sel ? rounded(ORANGE, 999, 0, 0)
          : rounded(CARD, 999, BORDER, 1));
      chip.setClickable(true); chip.setFocusable(true);
      chip.setOnClickListener(v -> { queueFilter = key; buildChips(); render(); });
      LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, -2);
      if (chipRow.getChildCount() > 0) cp.leftMargin = dp(8);
      chipRow.addView(chip, cp);
    }
  }
  LinearLayout hubTile(String title, int res, int bg, int fg, String dest, String mode) {
    LinearLayout t = new LinearLayout(this);
    t.setOrientation(LinearLayout.VERTICAL);
    t.setBackground(glass(20)); t.setElevation(dp(4));
    t.setPadding(dp(16), dp(16), dp(16), dp(16));
    t.setMinimumHeight(dp(128));
    t.setClickable(true); t.setFocusable(true); t.setContentDescription(title);
    t.addView(iconTile(res, PEACH, ORANGE, 48, 24));
    TextView lab = tv(title, 16, INK, true); lab.setLineSpacing(0, 1.3f);
    t.addView(lab, lp(-1, -2, 12));
    pressAnim(t);
    t.setOnClickListener(v -> { tab = dest; if (mode != null) toolMode = mode; home(); });
    return t;
  }
  LinearLayout serviceHub() {
    LinearLayout wrap = new LinearLayout(this);
    wrap.setOrientation(LinearLayout.VERTICAL);
    LinearLayout r1 = row();
    r1.addView(hubTile("Queue\nManagement", R.drawable.ic_queue, 0xFFDCEBFD, 0xFF3B6EA5, "queue", null),
        new LinearLayout.LayoutParams(0, -2, 1));
    LinearLayout.LayoutParams a = new LinearLayout.LayoutParams(0, -2, 1); a.leftMargin = dp(16);
    r1.addView(hubTile("WhatsApp Bot", R.drawable.ic_chat, 0xFFD9F5E3, 0xFF1E9E5A, "whatsapp", null), a);
    wrap.addView(r1);
    LinearLayout r2 = row();
    r2.addView(hubTile("Passport\nStudio", R.drawable.ic_passport, 0xFFE9DFF7, 0xFF7A4FA3, "passport", null),
        new LinearLayout.LayoutParams(0, -2, 1));
    LinearLayout.LayoutParams b = new LinearLayout.LayoutParams(0, -2, 1); b.leftMargin = dp(16);
    r2.addView(hubTile("POS Counter", R.drawable.ic_counter, 0xFFFCE8D5, 0xFFD97706, "counter", null), b);
    wrap.addView(r2, lp(-1, -2, 16));
    LinearLayout r3 = row();
    r3.addView(hubTile("Tools & Utility", R.drawable.ic_tools, 0xFFD7F2EC, 0xFF0F766E, "tools", "menu"),
        new LinearLayout.LayoutParams(0, -2, 1));
    LinearLayout.LayoutParams c = new LinearLayout.LayoutParams(0, -2, 1); c.leftMargin = dp(16);
    r3.addView(hubTile("Settings", R.drawable.ic_settings, 0xFFE7E4F2, ORANGE_DARK, "settings", null), c);
    wrap.addView(r3, lp(-1, -2, 16));
    return wrap;
  }
  void queue() {
    header("Hello, Rajesh", sp().getBoolean("paused", false) ? "Queue paused \u00b7 rajeshshop.in" : "Agent live \u00b7 rajeshshop.in \u00b7 Madargachi");
    boolean paused0 = sp().getBoolean("paused", false);
    // Hero: ink gradient, live dot, bot state, today stats, coordination
    LinearLayout hero = card();
    hero.setBackground(glass(24)); hero.setElevation(dp(8));
    LinearLayout hHead = row();
    hHead.addView(liveDot(paused0 ? AMBER : GREEN));
    TextView hLab = tv("  Active Agent", 16, INK, true);
    hHead.addView(hLab, new LinearLayout.LayoutParams(0, -2, 1));
    agentPill = paused0 ? pill("PAUSED", 0xFFFEF3C7, 0xFFB45309)
        : pill("AGENT ONLINE", GREEN_BG, GREEN);
    hHead.addView(agentPill);
    hero.addView(hHead);
    heroBig = tv("", 15, MUTED, false);
    hero.addView(heroBig, lp(-1, -2, 4));
    updateHeroBot();
    LinearLayout prog = row();
    View progFill = new View(this);
    progFill.setBackground(grad(0xFF7C5CFC, ORANGE_DARK, 999));
    View progRest = new View(this);
    progRest.setBackground(rounded(darkTheme ? 0xFF333340 : 0xFFE7E4F2, 999, 0, 0));
    prog.addView(progFill, new LinearLayout.LayoutParams(0, dp(6), paused0 ? 1f : 3f));
    prog.addView(progRest, new LinearLayout.LayoutParams(0, dp(6), paused0 ? 3f : 2f));
    hero.addView(prog, lp(-1, dp(6), 12));
    LinearLayout stats = row();
    LinearLayout s1 = statTile("\u2014", "Orders today");
    heroOrders = (TextView) s1.getTag();
    LinearLayout s2 = statTile("\u2014", "Waiting");
    heroWaiting = (TextView) s2.getTag();
    LinearLayout s3 = statTile("\u20b9\u2014", "Collection");
    heroCollection = (TextView) s3.getTag();
    stats.addView(s1, new LinearLayout.LayoutParams(0, -2, 1));
    LinearLayout.LayoutParams sp2 = new LinearLayout.LayoutParams(0, -2, 1);
    sp2.leftMargin = dp(8); stats.addView(s2, sp2);
    LinearLayout.LayoutParams sp3 = new LinearLayout.LayoutParams(0, -2, 1);
    sp3.leftMargin = dp(8); stats.addView(s3, sp3);
    hero.addView(stats, lp(-1, -2, 14));
    LinearLayout actBtns = row();
    Button linkWa = smallBtn("Link WhatsApp", ORANGE, Color.WHITE);
    linkWa.setMinHeight(dp(48));
    actBtns.addView(linkWa, new LinearLayout.LayoutParams(0, -2, 1));
    Button pauseBot = smallBtn(paused0 ? "Resume Bot" : "Pause Bot", CARD, INK);
    pauseBot.setMinHeight(dp(48));
    LinearLayout.LayoutParams pbp = new LinearLayout.LayoutParams(0, -2, 1);
    pbp.leftMargin = dp(16); actBtns.addView(pauseBot, pbp);
    hero.addView(actBtns, lp(-1, -2, 16));
    linkWa.setOnClickListener(v -> { tab = "whatsapp"; home(); });
    pauseBot.setOnClickListener(v -> {
      sp().edit().putBoolean("paused", !sp().getBoolean("paused", false)).apply(); home();
    });
    LinearLayout hFoot = row();
    waPill = pill("WhatsApp: PC Primary", PEACH, ORANGE_DARK);
    hFoot.addView(waPill, new LinearLayout.LayoutParams(0, -2, 1));
    Button pause = smallBtn("Pause / Stop \u25be", CARD, INK);
    LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-2, -2);
    pp.leftMargin = dp(8); hFoot.addView(pause, pp);
    hero.addView(hFoot, lp(-1, -2, 14));
    pause.setOnClickListener(v -> new AlertDialog.Builder(this)
        .setTitle("Active Agent")
        .setItems(new String[]{sp().getBoolean("paused", false) ? "Resume queue" : "Pause queue",
            "Stop WhatsApp bot", "Open WhatsApp bot"}, (d, w) -> {
          if (w == 0) { sp().edit().putBoolean("paused", !sp().getBoolean("paused", false)).apply(); home(); }
          else if (w == 1) { stopWa(); home(); }
          else { tab = "whatsapp"; home(); }
        }).show());
    // Auto Coordination row inside hero (default ON, switch logic unchanged)
    View hDiv = new View(this); hDiv.setBackgroundColor(BORDER);
    hero.addView(hDiv, lp(-1, Math.max(1, dp(1)), 16));
    LinearLayout cr = row();
    LinearLayout ccol = new LinearLayout(this);
    ccol.setOrientation(LinearLayout.VERTICAL);
    ccol.addView(tv("Auto Coordination", 15, INK, true));
    ccol.addView(tv("Phone standby while PC is on", 12, MUTED, false), lp(-1, -2, 2));
    cr.addView(ccol, new LinearLayout.LayoutParams(0, -2, 1));
    Switch qSwitch = new Switch(this);
    qSwitch.setShowText(false);
    qSwitch.setChecked(sp().getBoolean("auto_coord", true));
    qSwitch.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
    qSwitch.setTrackTintList(new ColorStateList(
        new int[][]{{android.R.attr.state_checked}, {}},
        new int[]{ORANGE, 0xFF475569}));
    cr.addView(qSwitch);
    hero.addView(cr, lp(-1, -2, 12));
    qSwitch.setOnCheckedChangeListener((v, checked) -> {
      springSwitch(v);
      sp().edit().putBoolean("auto_coord", checked).commit();
      toast(checked ? "Auto coordination ON" : "Auto coordination OFF (manual)");
      updateHeroBot();
    });
    // Coordination banner (spec): PC state + Manual Takeover
    boolean pcOn = sp().getBoolean("pc_online", false);
    LinearLayout banner = card();
    banner.setBackground(rounded(pcOn ? PEACH : GREEN_BG, 12, BORDER, 1));
    LinearLayout br = row();
    LinearLayout bcol = new LinearLayout(this); bcol.setOrientation(LinearLayout.VERTICAL);
    bcol.addView(tv(pcOn ? "PC Agent Online \u2014 Phone in Standby Mode"
        : "PC Offline \u2014 Phone Bot Processing Orders", 15, INK, true));
    bcol.addView(tv("Manual Takeover forces the phone bot active.", 12, MUTED, false), lp(-1, -2, 2));
    br.addView(bcol, new LinearLayout.LayoutParams(0, -2, 1));
    Switch takeover = new Switch(this); takeover.setShowText(false);
    takeover.setChecked(sp().getBoolean("wa_on", false) && !sp().getBoolean("auto_coord", true));
    takeover.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
    takeover.setTrackTintList(new ColorStateList(
        new int[][]{{android.R.attr.state_checked}, {}}, new int[]{ORANGE, 0xFFCBD5E1}));
    br.addView(takeover); banner.addView(br);
    takeover.setOnCheckedChangeListener((v, checked) -> {
      if (checked) { sp().edit().putBoolean("auto_coord", false).commit(); confirmStartWa(); }
      else { sp().edit().putBoolean("auto_coord", true).commit(); toast("Auto coordination ON"); home(); }
    });
    add(content, hero, 14);
    add(content, banner, 12);
    updateWaPill();
    sectionLabel("Service Hub");
    add(content, serviceHub(), 10);
    sectionLabel("Recent Tasks");
    chipRow = row();
    chipRow.setPadding(dp(4), dp(4), dp(4), dp(4));
    buildChips();
    HorizontalScrollView chipScroll = new HorizontalScrollView(this);
    chipScroll.setHorizontalScrollBarEnabled(false);
    chipScroll.addView(chipRow, new HorizontalScrollView.LayoutParams(-2, -2));
    add(content, chipScroll, 12);
    queueErr = card(); queueErr.setBackground(rounded(RED_BG, 24, BORDER, 1));
    queueErr.setVisibility(View.GONE);
    add(content, queueErr, 12);
    status = tv("Loading\u2026", 13, WHITE85, false);
    if (motionOn()) status.animate().alpha(0.35f).setDuration(650)
        .withEndAction(() -> { if (status != null) status.setAlpha(1f); }).start();
    add(content, status, 10);
    list = new LinearLayout(this);
    list.setOrientation(LinearLayout.VERTICAL);
    add(content, list, 10);
    load();
    loadToday();
    h.postDelayed(new Runnable() { public void run() {
      if (!tab.equals("queue") || inDetail) return;
      load(); loadToday(); updateHeroBot();
      h.postDelayed(this, 5000);
    }}, 5000);
  }
  void updateWaPill() {
    if (waPill == null) return;
    if (!sp().getBoolean("wa_on", false)) {
      setPill(waPill, "WhatsApp: PC Primary", PEACH, ORANGE_DARK);
      return;
    }
    JSONObject s = readWaStatus();
    String state = s != null ? s.optString("state", "") : "";
    if (state.equals("ready")) setPill(waPill, "WhatsApp: Phone Online", GREEN_BG, GREEN);
    else if (state.equals("qr")) setPill(waPill, "WhatsApp: Link WhatsApp - Scan QR", PEACH, ORANGE_DARK);
    else if (state.equals("link")) setPill(waPill, "WhatsApp: Link WhatsApp", PEACH, ORANGE_DARK);
    else if (state.equals("error")) setPill(waPill, "WhatsApp: Error", RED_BG, RED);
    else setPill(waPill, "WhatsApp: Phone Starting", PEACH, ORANGE_DARK);
  }
  void loadToday() {
    new Thread(() -> {
      try {
        JSONObject st = new JSONObject(Api.get(this, "admin/stats"));
        int upi = st.optJSONObject("upi") != null ? st.optJSONObject("upi").optInt("amount") : 0;
        int cash = st.optJSONObject("cash") != null ? st.optJSONObject("cash").optInt("amount") : 0;
        h.post(() -> {
          if (!tab.equals("queue") || inDetail || heroOrders == null) return;
          heroOrders.setText(String.valueOf(st.optInt("orders")));
          heroCollection.setText("\u20b9" + (upi + cash));
          updateHeroBot();
        });
      } catch (Exception e) { /* keep placeholders; queue error pill covers it */ }
    }).start();
  }
  void load() {
    final int seq = ++loadSeq;
    new Thread(() -> {
      try {
        JSONObject j = new JSONObject(Api.get(this, "admin/orders"));
        JSONArray fresh = j.getJSONArray("orders");
        h.post(() -> {
          if (seq != loadSeq) return;
          orders = fresh;
          if (!sp().getBoolean("paused", false))
            setPill(agentPill, "AGENT ONLINE", GREEN_BG, GREEN);
          updateWaPill();
          if (queueErr != null) queueErr.setVisibility(View.GONE);
          render();
        });
      } catch (Exception e) {
        h.post(() -> {
          if (seq != loadSeq) return;
          setPill(agentPill, "CONNECTION ERROR", RED_BG, RED);
          String m = e.getMessage() == null ? "" : e.getMessage();
          boolean keyBad = m.contains("401") || m.contains("403") || m.toLowerCase().contains("bad agent key");
          if (status != null) status.setText(keyBad ? "Agent Key wrong — orders cannot load" : "Error: " + m);
          if (queueErr != null && tab.equals("queue")) {
            queueErr.removeAllViews(); queueErr.setVisibility(View.VISIBLE);
            queueErr.addView(tv(keyBad ? "Agent Key is WRONG" : "Cannot load orders", 17, RED, true));
            add(queueErr, tv(keyBad ? "Website rejected the key saved in this phone, so web/WhatsApp orders will not appear. Go to Settings → Agent Key, paste the correct key (Counter → Generate Agent Key, or PC config.env AGENT_KEY value), Check & Save, then Refresh."
              : m + " — check internet, then tap Refresh.", 14, INK, false), 6);
            Button go = btn(keyBad ? "Fix Agent Key in Settings" : "Refresh", RED);
            add(queueErr, go, 10);
            go.setOnClickListener(v -> { if (keyBad) { tab="settings"; home(); } else load(); });
          }
        });
      }
    }).start();
  }
  static String tokenOf(JSONObject o) {   // token may be JSON null -> optString gives "null"
    String t = o == null || o.isNull("token") ? "" : o.optString("token");
    if (t.isEmpty() || t.equals("null")) t = o == null ? "" : o.optString("id");
    return t.equals("null") ? "" : t;
  }
  String orderSubtitle(JSONObject o) {
    JSONObject po = o.optJSONObject("printOptions");
    String kind = po != null ? po.optString("kind", "doc") : "doc";
    StringBuilder sb = new StringBuilder("#" + tokenOf(o));
    if (kind.equals("passport")) {
      int photos = po != null ? po.optInt("photos", 0) : 0;
      if (photos > 0) sb.append(" \u00b7 ").append(photos).append(" PIC");
      sb.append(" \u00b7 White BG");
    } else {
      sb.append(" \u00b7 ").append(po != null ? po.optString("paper", "A4") : "A4");
      sb.append(" \u00b7 ").append(po != null && po.optBoolean("color")
          ? "Colour" : "Black & White");
      int pg = pages(o);
      if (pg > 0) sb.append(" \u00b7 ").append(pg).append(pg == 1 ? " page" : " pages");
    }
    String names = fileNames(o);
    if (!names.isEmpty()) sb.append("\n").append(names.split("\n")[0]);
    return sb.toString();
  }
  void render() {
    if (list == null || !tab.equals("queue") || inDetail) return;
    list.removeAllViews();
    int shown = 0, waiting = 0, active = 0;
    for (int i = 0; i < orders.length(); i++) {
      try {
        JSONObject o = orders.getJSONObject(i);
        String st = o.optString("status");
        boolean done = st.equals("printed") || st.equals("rejected");
        if (!done) active++;
        if (isWaiting(st)) waiting++;
        String src = o.optString("source", "").toLowerCase();
        boolean show = queueFilter.equals("all") ? !done
            : queueFilter.equals("website") ? (!done && (src.contains("web") || src.isEmpty()))
            : queueFilter.equals("whatsapp") ? (!done && (src.contains("whats") || src.equals("wa")))
            : queueFilter.equals("pending") ? isWaiting(st)
            : queueFilter.equals("paused") ? (!done && (st.equals("paused")
                || sp().getBoolean("paused", false)))
            : !done;
        if (!searchQuery.isEmpty()) {
          String hay = (tokenOf(o) + " " + o.optString("customer_name", o.optString("name", ""))
              + " " + o.optString("phone", o.optString("mobile", ""))).toLowerCase();
          if (!hay.contains(searchQuery)) continue;
        }
        if (!show) continue;
        shown++;
        LinearLayout card = card();
        card.setClickable(true); card.setFocusable(true);
        pressAnim(card);
        LinearLayout r = row();
        View accent = new View(this);
        int accentColor = done ? GREEN : isWaiting(st) ? AMBER
            : st.equals("error") ? RED : ORANGE;
        accent.setBackground(rounded(accentColor, 999, 0, 0));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(dp(4), -1);
        alp.rightMargin = dp(16);
        r.addView(accent, alp);
        String svcLabel = serviceLabel(o);
        int tileRes = svcLabel.startsWith("Passport") ? R.drawable.ic_camera
            : svcLabel.startsWith("ID") ? R.drawable.ic_card : R.drawable.ic_doc;
        r.addView(iconTile(tileRes, PEACH, ORANGE, 52, 27));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1);
        cp.leftMargin = dp(16);
        String title = svcLabel.split(" \u00b7 ")[0];
        if (title.endsWith("Print") && !title.equals("Document Print"))
          title = "Document Print";
        TextView svc = tv(title, 16, INK, true);
        svc.setSingleLine(true); svc.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(svc);
        TextView sub = tv(orderSubtitle(o), 13, MUTED, false);
        sub.setMaxLines(2); sub.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(sub, lp(-1, -2, 2));
        r.addView(col, cp);
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.END);
        TextView price = tv(money(o.optString("amount")), 16, INK, true);
        price.setGravity(Gravity.END);
        right.addView(price);
        LinearLayout pillRow = row();
        pillRow.setGravity(Gravity.END);
        pillRow.addView(statusPill(o));
        right.addView(pillRow, lp(-1, -2, 4));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-2, -2);
        rp.leftMargin = dp(8);
        r.addView(right, rp);
        ImageView chev = icon(R.drawable.ic_arrow, MUTED, 18);
        LinearLayout.LayoutParams chp = new LinearLayout.LayoutParams(dp(18), dp(18));
        chp.leftMargin = dp(8); chp.gravity = Gravity.CENTER_VERTICAL;
        r.addView(chev, chp);
        card.addView(r);
        String cust = o.optString("customer_name", o.optString("name", ""));
        String phone = o.optString("phone", o.optString("mobile", ""));
        String when = o.optString("created_at", o.optString("time", ""));
        String meta = (src.contains("whats") || src.equals("wa") ? "WA" : "Web")
            + (cust.isEmpty() ? "" : " \u00b7 " + cust)
            + (phone.isEmpty() ? "" : " \u00b7 " + phone)
            + (when.isEmpty() ? "" : " \u00b7 " + when)
            + " \u00b7 " + paymentLabel(o);
        TextView metaTv = tv(meta, 12, MUTED, false);
        metaTv.setSingleLine(true); metaTv.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(metaTv, lp(-1, -2, 10));
        LinearLayout acts = row();
        Button printB = smallBtn("Print", ORANGE, Color.WHITE);
        acts.addView(printB, new LinearLayout.LayoutParams(0, -2, 1.4f));
        Button pauseB = smallBtn(sp().getBoolean("paused", false) ? "Resume" : "Pause", CARD, 0xFFB45309);
        LinearLayout.LayoutParams pap = new LinearLayout.LayoutParams(0, -2, 1);
        pap.leftMargin = dp(8); acts.addView(pauseB, pap);
        Button rejB = smallBtn("Reject", CARD, RED);
        LinearLayout.LayoutParams rjp = new LinearLayout.LayoutParams(0, -2, 1);
        rjp.leftMargin = dp(8); acts.addView(rejB, rjp);
        card.addView(acts, lp(-1, -2, 10));
        final JSONObject fo = o; final String fst = st;
        printB.setOnClickListener(v -> {
          if (isWaiting(fst)) { toast("Approve payment first \u2014 opening order"); detail(fo); }
          else ippPrintOrder(fo, true);
        });
        pauseB.setOnClickListener(v -> {
          sp().edit().putBoolean("paused", !sp().getBoolean("paused", false)).apply();
          toast(sp().getBoolean("paused", false) ? "Queue paused" : "Queue resumed"); home();
        });
        rejB.setOnClickListener(v -> confirmReject(fo.optString("id")));
        card.setOnClickListener(v -> orderSheet(o));
        list.addView(card, lp(-1, -2, shown == 1 ? 0 : 12));
        String oid = o.optString("id");
        if (!seenOrderIds.contains(oid)) {
          boolean firstBatch = seenOrderIds.isEmpty();
          seenOrderIds.add(oid);
          animateSlide(card, Math.min(shown, 6) * 55);
          if (!firstBatch && motionOn()) // brand-new order highlight pulse
            card.animate().scaleX(1.02f).scaleY(1.02f).setStartDelay(340)
                .setDuration(180).withEndAction(() -> card.animate()
                    .scaleX(1f).scaleY(1f).setDuration(220).start()).start();
        }
      } catch (Exception e) {}
    }
    if (heroWaiting != null) heroWaiting.setText(String.valueOf(waiting));
    if (shown == 0) {
      LinearLayout empty = card();
      LinearLayout eTile = iconTile(R.drawable.ic_check, GREEN_BG, GREEN, 56, 30);
      LinearLayout.LayoutParams etp = new LinearLayout.LayoutParams(dp(56), dp(56));
      etp.gravity = Gravity.CENTER_HORIZONTAL;
      empty.addView(eTile, etp);
      if (motionOn()) {
        floatAnim = android.animation.ObjectAnimator.ofFloat(eTile, "translationY", 0f, -dp(7));
        floatAnim.setDuration(1500);
        floatAnim.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        floatAnim.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        floatAnim.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
        floatAnim.start();
      }
      TextView t = tv(queueFilter.equals("all") ? "No active orders"
          : "Nothing here", 17, INK, true);
      t.setGravity(Gravity.CENTER);
      empty.addView(t, lp(-1, -2, 12));
      TextView s2 = tv("New orders will appear here.", 14, MUTED, false);
      s2.setGravity(Gravity.CENTER);
      empty.addView(s2, lp(-1, -2, 4));
      list.addView(empty);
    }
    if (status != null)
      status.setText((sp().getBoolean("paused", false) ? "PAUSED \u00b7 " : "")
          + (active == 0 ? "Queue is clear"
              : active + " active order(s) \u00b7 tap an order")
          + " \u00b7 " + (shopOpenNow() ? "Shop Open" : "Shop Closed"));
  }

  // ================= Order detail =================
  void orderSheet(JSONObject o) { // fast bottom sheet; full detail still one tap away
    Dialog d = new Dialog(this);
    LinearLayout c = card();
    c.addView(tv("Order #" + tokenOf(o), 18, INK, true));
    add(c, tv(orderSubtitle(o) + "\n" + paymentLabel(o) + " · " + money(o.optString("amount")), 14, MUTED, false), 6);
    final int[] copies = {1};
    LinearLayout sr = row();
    sr.addView(tv("Copies", 15, INK, true), new LinearLayout.LayoutParams(0, -2, 1));
    Button minus = smallBtn("-", CARD, INK); sr.addView(minus);
    TextView cnt = tv("1", 16, INK, true); cnt.setGravity(Gravity.CENTER);
    LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(44), -2);
    sr.addView(cnt, clp);
    Button plus = smallBtn("+", CARD, INK); sr.addView(plus);
    add(c, sr, 14);
    minus.setOnClickListener(v -> { if (copies[0] > 1) copies[0]--; cnt.setText(String.valueOf(copies[0])); });
    plus.setOnClickListener(v -> { copies[0]++; cnt.setText(String.valueOf(copies[0])); });
    final String[] paper = {"A4"}; final boolean[] colour = {false};
    LinearLayout pr = row();
    for (String pp : new String[]{"A4", "4x6"}) {
      Button b = smallBtn(pp, pp.equals("A4") ? ORANGE : CARD, pp.equals("A4") ? Color.WHITE : INK);
      LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, -2, 1);
      if (pr.getChildCount() > 0) blp.leftMargin = dp(8);
      pr.addView(b, blp);
      b.setOnClickListener(v -> { paper[0] = pp; toast("Paper: " + pp); });
    }
    add(c, pr, 12);
    LinearLayout cr2 = row();
    for (String cc : new String[]{"B&W", "Colour"}) {
      Button b = smallBtn(cc, cc.equals("B&W") ? ORANGE : CARD, cc.equals("B&W") ? Color.WHITE : INK);
      LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, -2, 1);
      if (cr2.getChildCount() > 0) blp.leftMargin = dp(8);
      cr2.addView(b, blp);
      b.setOnClickListener(v -> { colour[0] = cc.equals("Colour"); toast(cc); });
    }
    add(c, cr2, 10);
    // TODO: copies/paper/colour chosen here are not sent to the printer yet;
    // Print Now uses the order's saved print options (existing handler).
    Button printNow = btn("Print Now", ORANGE); add(c, printNow, 16);
    printNow.setOnClickListener(v -> { d.dismiss(); ippPrintOrder(o, true); });
    Button full = outlineBtn("Open Full Detail", INK, BORDER); add(c, full, 10);
    full.setOnClickListener(v -> { d.dismiss(); detail(o); });
    d.setContentView(c);
    if (d.getWindow() != null) {
      d.getWindow().setGravity(Gravity.BOTTOM);
      d.getWindow().setLayout(-1, -2);
      d.getWindow().setBackgroundDrawable(new ColorDrawable(0x00000000));
    }
    d.show();
  }
  void detail(JSONObject o) {
    inDetail = true;
    showScreen(true); // bottom nav stays, Queue selected (as in preview)
    String id = o.optString("id"), s = o.optString("status");
    header("Order #" + tokenOf(o),
        serviceLabel(o).split(" · ")[0] + " · " + paymentLabel(o));
    Button back = smallBtn("Back to Queue", CARD, ORANGE_DARK);
    LinearLayout backRow = row();
    backRow.addView(back);
    add(content, backRow, 14);
    back.setOnClickListener(v -> { tab = "queue"; home(); });
    // Preview card
    LinearLayout prev = card();
    ImageView img = new ImageView(this);
    img.setAdjustViewBounds(true);
    img.setScaleType(ImageView.ScaleType.FIT_CENTER);
    img.setBackground(rounded(PEACH, 18, BORDER, 1));
    img.setPadding(dp(8), dp(8), dp(8), dp(8));
    img.setMinimumHeight(dp(220));
    prev.addView(img, new LinearLayout.LayoutParams(-1, -2));
    JSONArray f = o.optJSONArray("files");
    String firstName = f != null && f.length() > 0 && f.optJSONObject(0) != null
        ? f.optJSONObject(0).optString("name") : "";
    int p = pages(o);
    String cap = firstName + (p > 0 ? " · Page 1 of " + p : "")
        + (f != null && f.length() > 1 ? " · " + f.length() + " files" : "");
    if (!cap.trim().isEmpty()) prev.addView(tv(cap, 14, MUTED, false), lp(-1, -2, 12));
    TextView sigLine = tv("", 14, GREEN, true);
    sigLine.setVisibility(View.GONE);
    prev.addView(sigLine, lp(-1, -2, 8));
    add(content, prev, 14);
    if (f != null && f.length() > 0) preview(f.optJSONObject(0), img, sigLine);
    // Info card
    LinearLayout info = card();
    JSONObject po = o.optJSONObject("printOptions");
    String printDesc = (po != null ? po.optString("paper", "A4") : "A4") + " "
        + (po != null && po.optBoolean("color") ? "Colour" : "B&W")
        + (p > 0 ? " · " + p + (p == 1 ? " page" : " pages") : "")
        + " · " + (po != null ? Math.max(1, po.optInt("copies", 1)) : 1) + " copy";
    infoRow(info, "Customer", o.optString("name", "Customer"), 0);
    infoRow(info, "Print", printDesc, 10);
    infoRow(info, "Payment", paymentLabel(o), 10);
    infoRow(info, "Status", s, 10);
    String names = fileNames(o);
    if (!names.isEmpty()) infoRow(info, "Files", names, 10);
    divider(info);
    infoRow(info, "Amount", money(o.optString("amount")), 0);
    add(content, info, 14);
    // Approve / Reject row
    boolean cashState = s.equals("cash_wait") || s.equals("pay_wait")
        || s.equals("pay_choose") || s.equals("wa_wait");
    if (cashState || s.equals("pending") || s.equals("error")) {
      LinearLayout r = row();
      Button ap = btn(cashState ? "Cash Received" : "Approve", GREEN);
      r.addView(ap, new LinearLayout.LayoutParams(0, -2, 1));
      Button rej = outlineBtn("Reject", RED, RED);
      LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0, -2, 1);
      rp.leftMargin = dp(16);
      r.addView(rej, rp);
      add(content, r, 18);
      ap.setOnClickListener(v -> act(cashState ? "admin/cash-approve/" + id : "admin/approve/" + id));
      rej.setOnClickListener(v -> confirmReject(id));
    }
    Button ipp = btn("Print on WiFi Printer", ORANGE);
    add(content, ipp, 14);
    ipp.setOnClickListener(v -> ippPrintOrder(o, true));
    Button print = outlineBtn("Print Screen (WiFi / USB)", INK, BORDER);
    add(content, print, 12);
    print.setOnClickListener(v -> printOrder(o));
    // Quiet text links, as in the preview
    LinearLayout links = row();
    links.setGravity(Gravity.CENTER);
    TextView done = tv("Mark Printed", 14, MUTED, true);
    done.setPadding(dp(8), dp(8), dp(8), dp(8));
    done.setOnClickListener(v -> act("admin/done/" + id));
    links.addView(done);
    links.addView(tv("·", 14, MUTED, false));
    TextView reprint = tv("Reprint", 14, MUTED, true);
    reprint.setPadding(dp(8), dp(8), dp(8), dp(8));
    reprint.setOnClickListener(v -> ippPrintOrder(o, false));
    links.addView(reprint);
    if (!(cashState || s.equals("pending") || s.equals("error"))) {
      links.addView(tv("·", 14, MUTED, false));
      TextView rej = tv("Reject", 14, RED, true);
      rej.setPadding(dp(8), dp(8), dp(8), dp(8));
      rej.setOnClickListener(v -> confirmReject(id));
      links.addView(rej);
    }
    add(content, links, 8);
  }
  void confirmReject(String id) {
    new AlertDialog.Builder(this).setTitle("Reject this order?")
        .setPositiveButton("Reject", (d, w) -> act("admin/reject/" + id))
        .setNegativeButton("Cancel", null).show();
  }
  void preview(JSONObject file, ImageView img, TextView sigLine) {
    if (file == null) return;
    new Thread(() -> {
      try {
        byte[] data = Api.req(this, "GET", "admin/file/" + file.optInt("id"));
        data = sigStamp(data, file.optString("name"));   // badge in preview too, not only print
        String note = lastSigNote;
        if (sigLine != null && note != null && !note.isEmpty())
          h.post(() -> { sigLine.setText(note); sigLine.setVisibility(View.VISIBLE); });
        String name = file.optString("name").toLowerCase();
        Bitmap bm = null;
        if (name.endsWith(".pdf")) {
          File t = new File(getCacheDir(), "prev_" + System.currentTimeMillis() + ".pdf");
          FileOutputStream o = new FileOutputStream(t); o.write(data); o.close();
          PdfRenderer r = new PdfRenderer(ParcelFileDescriptor.open(t, ParcelFileDescriptor.MODE_READ_ONLY));
          PdfRenderer.Page pg = r.openPage(0);
          bm = Bitmap.createBitmap(900, 1273, Bitmap.Config.ARGB_8888);
          bm.eraseColor(Color.WHITE);
          pg.render(bm, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
          pg.close(); r.close();
        } else bm = BitmapFactory.decodeByteArray(data, 0, data.length);
        Bitmap fb = bm;
        h.post(() -> img.setImageBitmap(fb));
      } catch (Exception e) { h.post(() -> toast("Preview failed")); }
    }).start();
  }
  void act(String path) {
    new Thread(() -> {
      try {
        Api.post(this, path);
        boolean positive = path.contains("approve") || path.contains("done");
        h.post(() -> {
          if (positive) successCheck(path.contains("cash") ? "Cash Received" : "Done",
              () -> { tab = "queue"; home(); });
          else { toast("Done"); tab = "queue"; home(); }
        });
      } catch (Exception e) { h.post(() -> toast(e.getMessage())); }
    }).start();
  }

  // ================= Printing (unchanged behaviour) =================
  void ippPrintOrder(JSONObject o, boolean markDone) {
    String ip = sp().getString("printer_ip", "").trim();
    if (ip.isEmpty()) { toast("Set the printer IP in Settings first"); return; }
    JSONArray f = o.optJSONArray("files");
    if (f == null || f.length() == 0) { toast("No file"); return; }
    toast("Printing…");
    new Thread(() -> {
      try {
        JSONObject po = o.optJSONObject("printOptions");
        for (int i = 0; i < f.length(); i++) {
          JSONObject file = f.getJSONObject(i);
          byte[] data = sigStamp(Api.req(this, "GET", "admin/file/" + file.optInt("id")), file.optString("name"));
          String name = file.optString("name");
          boolean pdf = ImagePrint.isPdf(data);
          IppPrint.Options op = new IppPrint.Options();
          op.copies = po != null ? Math.max(1, po.optInt("copies", 1)) : 1;
          op.color = po != null && po.optBoolean("color");
          op.media = po != null && "4x6".equals(po.optString("paper"))
              ? IppPrint.MEDIA_4X6 : IppPrint.MEDIA_A4;
          op.jobName = "#" + tokenOf(o) + " " + name;
          IppPrint.Result r = pdf ? IppPrint.printPdf(ip, data, op) : IppPrint.printJpeg(ip, ImagePrint.normalizeJpeg(data), op);
          if (!r.ok) throw new Exception(r.error != null ? r.error : r.statusText);
        }
        if (markDone) Api.post(this, "admin/done/" + o.optString("id"));
        h.post(() -> { toast("Printed"); tab = "queue"; home(); });
      } catch (Exception e) {
        h.post(() -> toast("WiFi print failed: " + e.getMessage() + " — try Print Screen"));
      }
    }).start();
  }
  void printOrder(JSONObject o) {
    JSONArray f = o.optJSONArray("files");
    if (f == null || f.length() == 0) { toast("No file"); return; }
    new Thread(() -> {
      try {
        for (int i = 0; i < f.length(); i++) {
          JSONObject file = f.getJSONObject(i);
          byte[] data = sigStamp(Api.req(this, "GET", "admin/file/" + file.optInt("id")), file.optString("name"));
          String name = file.optString("name");
          boolean pdf = ImagePrint.isPdf(data);
          File t = new File(getCacheDir(), "print_" + file.optInt("id") + (pdf ? ".pdf" : ".img"));
          FileOutputStream out = new FileOutputStream(t); out.write(data); out.close();
          h.post(() -> printFile(t, name, pdf));
          Thread.sleep(800);
        }
      } catch (Exception e) { h.post(() -> toast("Print download failed: " + e.getMessage())); }
    }).start();
  }
  void printFile(File file, String name, boolean pdf) {
    PrintManager pm = (PrintManager) getSystemService(PRINT_SERVICE);
    PrintAttributes at = new PrintAttributes.Builder()
        .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
        .setMinMargins(PrintAttributes.Margins.NO_MARGINS).build();
    if (pdf) {
      pm.print(name, new PrintDocumentAdapter() {
        public void onLayout(PrintAttributes o, PrintAttributes n, CancellationSignal c,
            LayoutResultCallback cb, Bundle x) {
          cb.onLayoutFinished(new PrintDocumentInfo.Builder(name)
              .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), true);
        }
        public void onWrite(PageRange[] r, ParcelFileDescriptor d, CancellationSignal c,
            WriteResultCallback cb) {
          try {
            FileInputStream in = new FileInputStream(file);
            FileOutputStream out = new FileOutputStream(d.getFileDescriptor());
            byte[] buf = new byte[16384]; int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.flush();
            cb.onWriteFinished(new PageRange[]{PageRange.ALL_PAGES});
          } catch (Exception e) { cb.onWriteFailed(e.getMessage()); }
        }
      }, at);
    } else {
      Bitmap bm = BitmapFactory.decodeFile(file.getAbsolutePath());
      if (bm == null) return;
      pm.print(name, new PrintDocumentAdapter() {
        public void onLayout(PrintAttributes o, PrintAttributes n, CancellationSignal c,
            LayoutResultCallback cb, Bundle x) {
          cb.onLayoutFinished(new PrintDocumentInfo.Builder(name)
              .setContentType(PrintDocumentInfo.CONTENT_TYPE_PHOTO).setPageCount(1).build(), true);
        }
        public void onWrite(PageRange[] r, ParcelFileDescriptor d, CancellationSignal c,
            WriteResultCallback cb) {
          try {
            android.graphics.pdf.PdfDocument doc = new android.graphics.pdf.PdfDocument();
            android.graphics.pdf.PdfDocument.PageInfo info =
                new android.graphics.pdf.PdfDocument.PageInfo.Builder(595, 842, 1).create();
            android.graphics.pdf.PdfDocument.Page page = doc.startPage(info);
            float sc = Math.min(595f / bm.getWidth(), 842f / bm.getHeight());
            page.getCanvas().drawBitmap(bm, null,
                new RectF(0, 0, bm.getWidth() * sc, bm.getHeight() * sc), null);
            doc.finishPage(page);
            doc.writeTo(new FileOutputStream(d.getFileDescriptor()));
            doc.close();
            cb.onWriteFinished(new PageRange[]{PageRange.ALL_PAGES});
          } catch (Exception e) { cb.onWriteFailed(e.getMessage()); }
        }
      }, at);
    }
  }

  // ================= Counter =================
  void counter() {
    header("Reports", "POS Counter \u00b7 Today at the shop");
    LinearLayout today = card();
    today.setBackground(rounded(INK_SOFT, 20, 0, 0));
    TextView todayLab = label("TODAY"); todayLab.setTextColor(0xFFDBEAFE); today.addView(todayLab);
    LinearLayout tRow = row();
    final TextView big = tv("— orders", 30, Color.WHITE, true);
    tRow.addView(big, new LinearLayout.LayoutParams(0, -2, 1));
    final TextView amount = tv("₹—", 30, Color.WHITE, true);
    tRow.addView(amount);
    today.addView(tRow, lp(-1, -2, 4));
    final TextView sub = tv("Loading…", 14, 0xFFDBEAFE, false);
    today.addView(sub, lp(-1, -2, 2));
    add(content, today, 18);
    LinearLayout detailCard = card();
    detailCard.addView(tv("Collection", 18, INK, true));
    final LinearLayout rows = new LinearLayout(this);
    rows.setOrientation(LinearLayout.VERTICAL);
    detailCard.addView(rows, lp(-1, -2, 6));
    add(content, detailCard, 14);
    LinearLayout priceCard = card();
    priceCard.addView(tv("Prices", 18, INK, true));
    final LinearLayout priceRows = new LinearLayout(this);
    priceRows.setOrientation(LinearLayout.VERTICAL);
    priceCard.addView(priceRows, lp(-1, -2, 6));
    add(content, priceCard, 14);
    sectionLabel("QUICK ACTIONS");
    LinearLayout qa = row();
    Button qaQ = outlineBtn("Queue", ORANGE_DARK, BORDER);
    qa.addView(qaQ, new LinearLayout.LayoutParams(0, -2, 1));
    Button qaP = outlineBtn("Passport", ORANGE_DARK, BORDER);
    LinearLayout.LayoutParams qpp = new LinearLayout.LayoutParams(0, -2, 1);
    qpp.leftMargin = dp(8); qa.addView(qaP, qpp);
    Button qaW = outlineBtn("Wi-Fi Share", ORANGE_DARK, BORDER);
    LinearLayout.LayoutParams qwp = new LinearLayout.LayoutParams(0, -2, 1);
    qwp.leftMargin = dp(8); qa.addView(qaW, qwp);
    add(content, qa, 10);
    qaQ.setOnClickListener(v -> { tab = "queue"; home(); });
    qaP.setOnClickListener(v -> { tab = "passport"; home(); });
    qaW.setOnClickListener(v -> { tab = "tools"; toolMode = "wifi"; home(); });
    LinearLayout qa2 = row();
    Button priceBtn = outlineBtn("Price List", ORANGE_DARK, BORDER);
    qa2.addView(priceBtn, new LinearLayout.LayoutParams(0, -2, 1));
    Button cashBtn = outlineBtn("Manual Cash Entry", ORANGE_DARK, BORDER);
    LinearLayout.LayoutParams mclp = new LinearLayout.LayoutParams(0, -2, 1);
    mclp.leftMargin = dp(8); qa2.addView(cashBtn, mclp);
    Button syncBtn = outlineBtn("Sync Counter", ORANGE_DARK, BORDER);
    LinearLayout.LayoutParams sylp = new LinearLayout.LayoutParams(0, -2, 1);
    sylp.leftMargin = dp(8); qa2.addView(syncBtn, sylp);
    add(content, qa2, 10);
    priceBtn.setOnClickListener(v -> new AlertDialog.Builder(this)
        .setTitle("Price List")
        .setMessage("B&W A4 \u20b95\nColour A4 \u20b910\n4x6 Photo \u20b930\nPassport sheet \u20b930 / \u20b950")
        .setPositiveButton("OK", null).show());
    // TODO: no manual-cash API endpoint wired yet; dialog records nothing.
    cashBtn.setOnClickListener(v -> {
      EditText amt = input("Cash amount \u20b9", InputType.TYPE_CLASS_NUMBER);
      new AlertDialog.Builder(this).setTitle("Manual Cash Entry").setView(amt)
          .setPositiveButton("Save", (d, w) ->
              toast("Manual cash entry not connected yet \u2014 use Website Counter"))
          .setNegativeButton("Cancel", null).show();
    });
    syncBtn.setOnClickListener(v -> { toast("Syncing\u2026"); home(); });
    Button web = btn("Open Website", ORANGE);
    add(content, web, 14);
    web.setOnClickListener(v -> startActivity(new Intent(Intent.ACTION_VIEW,
        Uri.parse(Api.SITE + "/counter.html"))));
    new Thread(() -> {
      try {
        JSONObject st = new JSONObject(Api.get(this, "admin/stats"));
        JSONObject pr = new JSONObject(Api.get(this, "admin/prices")).optJSONObject("prices");
        int upiA = st.optJSONObject("upi") != null ? st.optJSONObject("upi").optInt("amount") : 0;
        int cashA = st.optJSONObject("cash") != null ? st.optJSONObject("cash").optInt("amount") : 0;
        h.post(() -> {
          if (!tab.equals("counter")) return;
          big.setText(st.optInt("orders") + " orders");
          amount.setText("₹" + (upiA + cashA));
          sub.setText("UPI ₹" + upiA + " · Cash ₹" + cashA + " · "
              + (shopOpenNow() ? "Shop Open" : "Shop Closed"));
          rows.removeAllViews();
          infoRow(rows, "UPI", "₹" + upiA + " (" + (st.optJSONObject("upi") != null ? st.optJSONObject("upi").optInt("orders") : 0) + ")", 4);
          infoRow(rows, "Cash", "₹" + cashA + " (" + (st.optJSONObject("cash") != null ? st.optJSONObject("cash").optInt("orders") : 0) + ")", 10);
          infoRow(rows, "Pages printed", String.valueOf(st.optInt("pages")), 10);
          priceRows.removeAllViews();
          if (pr != null) {
            infoRow(priceRows, "B&W print", "₹" + pr.optString("bw"), 4);
            infoRow(priceRows, "Colour print", "₹" + pr.optString("color"), 10);
            infoRow(priceRows, "Photo 4×6", "₹" + pr.optString("photo4x6"), 10);
            infoRow(priceRows, "Passport 4×6", "₹" + pr.optString("passport4x6"), 10);
            infoRow(priceRows, "Passport A4", "₹" + pr.optString("passportA4"), 10);
          }
        });
      } catch (Exception e) {
        h.post(() -> { if (tab.equals("counter")) sub.setText("Error: " + e.getMessage()); });
      }
    }).start();
  }

  // ================= WhatsApp (default OFF, PC primary) =================
  // Read status.json directly (not via NodeBridge) so opening this screen
  // does not load the native Node libraries into the UI process.
  JSONObject readWaStatus() {
    try {
      File f = new File(new File(getFilesDir(), "node-bridge"), "status.json");
      if (!f.exists()) return null;
      return new JSONObject(readAllText(f));
    } catch (Exception e) { return null; }
  }
  String readAllText(File f) throws Exception {
    FileInputStream in = new FileInputStream(f);
    String s = new String(readAll(in), "UTF-8");
    in.close();
    return s;
  }
  String tailLog() {
    File dir = new File(getFilesDir(), "node-bridge");
    String[] names = {"bridge.log", "node-stdio.log"};
    for (String name : names) {
      File f = new File(dir, name);
      if (!f.exists() || f.length() == 0) continue;
      try {
        RandomAccessFile raf = new RandomAccessFile(f, "r");
        long len = raf.length(), from = Math.max(0, len - 8192);
        raf.seek(from);
        byte[] buf = new byte[(int) (len - from)];
        raf.readFully(buf);
        raf.close();
        String text = new String(buf, "UTF-8");
        String[] lines = text.split("\n");
        StringBuilder sb = new StringBuilder();
        for (int i = Math.max(0, lines.length - 30); i < lines.length; i++) {
          if (sb.length() > 0) sb.append("\n");
          sb.append(lines[i]);
        }
        String out = sb.toString().trim();
        if (out.length() > 3000) out = "…" + out.substring(out.length() - 3000);
        return name + ":\n" + out;
      } catch (Exception e) { /* try next log */ }
    }
    return "(no log file yet)";
  }
  void whatsapp() {
    header("WhatsApp Bot", "Same as Windows Agent");
    sectionLabel("BOT CONTROL");
    boolean on = sp().getBoolean("wa_on", false);
    // Bot ON/OFF card (preview)
    LinearLayout bot = card();
    LinearLayout r = row();
    waTile = new LinearLayout(this);
    waTile.setGravity(Gravity.CENTER);
    waTile.setBackground(rounded(GREEN_BG, 17, 0, 0));
    waTileIcon = icon(R.drawable.ic_chat, GREEN, 25);
    waTile.addView(waTileIcon, new LinearLayout.LayoutParams(dp(25), dp(25)));
    r.addView(waTile, new LinearLayout.LayoutParams(dp(52), dp(52)));
    LinearLayout col = new LinearLayout(this);
    col.setOrientation(LinearLayout.VERTICAL);
    LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1);
    cp.leftMargin = dp(16);
    waTitle = tv(on ? "Bot is ON on phone" : "Bot is OFF on phone", 17, INK, true);
    waTitle.setSingleLine(true); waTitle.setEllipsize(TextUtils.TruncateAt.END);
    col.addView(waTitle);
    waSub = tv(on ? "Starting…" : "PC is primary", 14, GREEN, true);
    col.addView(waSub, lp(-1, -2, 2));
    r.addView(col, cp);
    waSwitch = new Switch(this);
    waSwitch.setShowText(false);
    waSwitch.setChecked(on);
    waSwitch.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
    waSwitch.setTrackTintList(new ColorStateList(
        new int[][]{{android.R.attr.state_checked}, {}},
        new int[]{ORANGE, 0xFFD8DEE6}));
    r.addView(waSwitch);
    bot.addView(r);
    add(bot, tv("With Auto Coordination ON, you do not need to touch this switch.", 13, MUTED, false), 8);
    waUptime = tv("Uptime 00:00:00", 14, MUTED, true); add(bot, waUptime, 8);
    add(content, bot, 10);
    waSwitch.setOnCheckedChangeListener((v, checked) -> {
      if (waGuard) return;
      springSwitch(v);
      if (checked) { setWaSwitch(false); confirmStartWa(); }
      else stopWa();
    });

    // Auto Coordination card: PC online -> phone standby, PC offline -> auto start
    LinearLayout coord = card();
    LinearLayout cr = row();
    LinearLayout coordTile = new LinearLayout(this);
    coordTile.setGravity(Gravity.CENTER);
    coordTile.setBackground(rounded(PEACH, 17, 0, 0));
    coordTile.addView(icon(R.drawable.ic_sync, ORANGE, 25),
        new LinearLayout.LayoutParams(dp(25), dp(25)));
    cr.addView(coordTile, new LinearLayout.LayoutParams(dp(52), dp(52)));
    LinearLayout ccol = new LinearLayout(this);
    ccol.setOrientation(LinearLayout.VERTICAL);
    LinearLayout.LayoutParams ccp = new LinearLayout.LayoutParams(0, -2, 1);
    ccp.leftMargin = dp(16);
    ccol.addView(tv("Auto Coordination", 17, INK, true));
    coordStatus = tv("", 14, GREEN, true);
    ccol.addView(coordStatus, lp(-1, -2, 2));
    cr.addView(ccol, ccp);
    coordSwitch = new Switch(this);
    coordSwitch.setShowText(false);
    coordSwitch.setChecked(sp().getBoolean("auto_coord", true));
    coordSwitch.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
    coordSwitch.setTrackTintList(new ColorStateList(
        new int[][]{{android.R.attr.state_checked}, {}},
        new int[]{ORANGE, 0xFFD8DEE6}));
    cr.addView(coordSwitch);
    coord.addView(cr);
    add(coord, tv("Phone bot stays standby while the PC bot is ON, and starts "
        + "by itself about 1\u20132 minutes after the PC goes offline. "
        + "Manual Start/Stop turns this OFF.", 13, MUTED, false), 8);
    add(content, coord, 10);
    coordSwitch.setOnCheckedChangeListener((v, checked) -> {
      if (coordGuard) return;
      springSwitch(v);
      sp().edit().putBoolean("auto_coord", checked).commit();
      toast(checked ? "Auto coordination ON" : "Auto coordination OFF (manual)");
      updateWa();
    });
    // Big start/stop button (preview)
    waStartBtn = btn(on ? "Stop WhatsApp Bot" : "Start WhatsApp Bot", on ? RED : GREEN);
    waStartBtn.setMinHeight(dp(48)); waStartBtn.setPadding(dp(16), dp(8), dp(16), dp(8));
    add(content, waStartBtn, 10);
    waStartBtn.setOnClickListener(v -> {
      if (sp().getBoolean("wa_on", false)) stopWa(); else confirmStartWa();
    });
    // Error card (only when status state = error): real error + log tail
    waErrorCard = card();
    waErrorCard.setBackground(rounded(RED_BG, 24, BORDER, 1));
    waErrorCard.addView(tv("Bot error", 17, RED, true));
    waErrorText = tv("", 14, INK, false);
    waErrorCard.addView(waErrorText, lp(-1, -2, 6));
    waErrorCard.addView(label("LOG (LAST LINES)"), lp(-1, -2, 14));
    waLogText = tv("", 11, 0xFF475569, false);
    waLogText.setTypeface(Typeface.MONOSPACE);
    waErrorCard.addView(waLogText, lp(-1, -2, 6));
    waErrorCard.setVisibility(View.GONE);
    add(content, waErrorCard, 14);
    sectionLabel("CONNECTION & LOGIN");
    LinearLayout conn = card();
    conn.addView(tv("Device Linking", 17, INK, true));
    LinearLayout seg = row();
    Button segPair = smallBtn("Pairing Code", ORANGE, Color.WHITE);
    seg.addView(segPair, new LinearLayout.LayoutParams(0, -2, 1));
    Button segQr = smallBtn("QR Code", CARD, INK);
    LinearLayout.LayoutParams sglp = new LinearLayout.LayoutParams(0, -2, 1);
    sglp.leftMargin = dp(8); seg.addView(segQr, sglp);
    add(conn, seg, 10);
    segPair.setOnClickListener(v -> { waPairSection.setVisibility(View.VISIBLE); waQr.setVisibility(View.GONE); });
    segQr.setOnClickListener(v -> { waPairSection.setVisibility(View.GONE);
      waQr.setVisibility(View.VISIBLE);
      if (waQr.getDrawable() == null) toast("Start the bot to get a QR code"); });
    waConn = tv("Scan QR once to pair this phone.\nSession stays saved in the app.",
        13, MUTED, false);
    conn.addView(waConn, lp(-1, -2, 4));
    // Pairing-code login: enter mobile number, get 8-digit code (no QR scan)
    waPairSection = new LinearLayout(this);
    waPairSection.setOrientation(LinearLayout.VERTICAL);
    waPairSection.addView(tv("Login with mobile number", 15, INK, true));
    waPairSection.addView(tv("Enter shop number, tap once, type the code in WhatsApp → Linked devices → Link with phone number.",
        13, MUTED, false), lp(-1, -2, 4));
    waPhone = input("WhatsApp number, e.g. 91XXXXXXXXXX",
        InputType.TYPE_CLASS_PHONE);
    String savedPhone = sp().getString("wa_phone", "");
    if (!savedPhone.isEmpty()) waPhone.setText(savedPhone);
    waPairSection.addView(waPhone, lp(-1, -2, 8));
    Button pairBtn = btn("Fresh Login + Get Pairing Code", ORANGE);
    pairBtn.setMinHeight(dp(48)); pairBtn.setPadding(dp(16), dp(8), dp(16), dp(8));
    waPairSection.addView(pairBtn, lp(-1, -2, 8));
    pairBtn.setOnClickListener(v -> requestPairingCode());
    waPairCode = tv("", 28, INK, true);
    waPairCode.setGravity(Gravity.CENTER);
    waPairCode.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
    waPairCode.setLetterSpacing(0.12f);
    waPairCode.setTextIsSelectable(true);
    waPairCode.setBackground(rounded(PEACH, 18, BORDER, 1));
    waPairCode.setPadding(dp(16), dp(8), dp(16), dp(8));
    waPairCode.setVisibility(View.GONE);
    waPairSection.addView(waPairCode, lp(-1, -2, 10));
    Button copyCode = outlineBtn("Copy Code", ORANGE_DARK, BORDER);
    waPairSection.addView(copyCode, lp(-1, -2, 8));
    copyCode.setOnClickListener(v -> {
      String code = waPairCode.getText().toString().trim();
      if (code.isEmpty()) { toast("No pairing code yet"); return; }
      ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
      cm.setPrimaryClip(ClipData.newPlainText("Pairing code", code));
      toast("Code copied");
    });
    Button refreshQr = outlineBtn("Refresh QR", ORANGE_DARK, BORDER);
    waPairSection.addView(refreshQr, lp(-1, -2, 8));
    refreshQr.setOnClickListener(v -> { lastQrKey = ""; updateWa(); toast("QR refreshed"); });
    waPairMsg = tv("", 14, MUTED, false);
    waPairMsg.setGravity(Gravity.CENTER);
    waPairMsg.setVisibility(View.GONE);
    waPairSection.addView(waPairMsg, lp(-1, -2, 8));
    conn.addView(waPairSection, lp(-1, -2, 2));
    waQr = new ImageView(this);
    waQr.setAdjustViewBounds(true);
    waQr.setScaleType(ImageView.ScaleType.FIT_CENTER);
    waQr.setVisibility(View.GONE);
    LinearLayout.LayoutParams qrp = new LinearLayout.LayoutParams(dp(170), dp(170));
    qrp.topMargin = dp(8); qrp.gravity = Gravity.CENTER_HORIZONTAL;
    conn.addView(waQr, qrp);
    waRestartRow = row();
    Button restart = outlineBtn("Restart WhatsApp", INK, BORDER);
    restart.setTextSize(16);
    waRestartRow.addView(restart, new LinearLayout.LayoutParams(0, -2, 1));
    Button logout = outlineBtn("Logout (fresh login)", RED, 0xFFFECACA);
    logout.setTextSize(16);
    LinearLayout.LayoutParams lop = new LinearLayout.LayoutParams(0, -2, 1);
    lop.leftMargin = dp(16);
    waRestartRow.addView(logout, lop);
    waRestartRow.setVisibility(on ? View.VISIBLE : View.GONE);
    conn.addView(waRestartRow, lp(-1, -2, 10));
    restart.setOnClickListener(v -> NodeBridge.sendControl(this, "restart-wa", null));
    logout.setOnClickListener(v -> NodeBridge.sendControl(this, "logout", null));
    add(content, conn, 10);
    sectionLabel("FEATURES & KEEP-ALIVE");
    LinearLayout feat = card();
    TextView featHead = tv("Bot Features", 15, INK, true);
    feat.addView(featHead);
    LinearLayout featList = new LinearLayout(this);
    featList.setOrientation(LinearLayout.VERTICAL);
    featList.setVisibility(View.VISIBLE);
    feat.addView(featList);
    featHead.setOnClickListener(v -> {
      boolean open = featList.getVisibility() != View.VISIBLE;
      featList.setVisibility(open ? View.VISIBLE : View.GONE);
      featHead.setText(open ? "Bot Features" : "Bot Features");
    });
    String[] items = {"Order flow  1 · 2 · 3", "Passport preview confirm",
        "Cash Approve / Reject", "Double tick + blue tick", "Gemini help + voice notes"};
    for (String it : items) {
      LinearLayout fr = row();
      fr.addView(icon(R.drawable.ic_check, GREEN, 20));
      TextView t = tv(it, 14, INK, false);
      LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1);
      tp.leftMargin = dp(16);
      fr.addView(t, tp);
      featList.addView(fr, lp(-1, -2, 8));
    }
    add(content, feat, 10);
    sectionLabel("SYSTEM HEALTH");
    LinearLayout health = card();
    boolean battOk = batteryExempt();
    LinearLayout hr1 = row();
    hr1.addView(icon(battOk ? R.drawable.ic_check : R.drawable.ic_warning, battOk ? GREEN : RED, 22));
    TextView ht1 = tv("  Battery Optimization: " + (battOk ? "Unrestricted" : "Restricted"), 14, INK, true);
    hr1.addView(ht1, new LinearLayout.LayoutParams(0, -2, 1));
    if (!battOk) { Button fix = smallBtn("Fix", RED, Color.WHITE);
      fix.setOnClickListener(v -> requestBatteryExemption()); hr1.addView(fix); }
    health.addView(hr1);
    LinearLayout hr2 = row();
    hr2.addView(icon(R.drawable.ic_check, GREEN, 22));
    hr2.addView(tv("  Background Service: Running", 14, INK, true),
        new LinearLayout.LayoutParams(0, -2, 1));
    health.addView(hr2, lp(-1, -2, 10));
    add(content, health, 10);
    add(content, batteryCard(), 12);
    lastQrKey = "";
    updateWa();
    h.postDelayed(new Runnable() {
      public void run() {
        if (!tab.equals("whatsapp")) return;
        updateWa();
        h.postDelayed(this, 2000);
      }
    }, 2000);
  }
  void setWaSwitch(boolean checked) {
    waGuard = true;
    if (waSwitch != null) waSwitch.setChecked(checked);
    waGuard = false;
  }
  void confirmStartWa() {
    new AlertDialog.Builder(this)
        .setTitle("Is the PC bot OFF?")
        .setMessage("Auto Coordination already starts the phone bot by itself "

            + "when the PC goes offline, and keeps it standby while the PC is ON. "

            + "Manual start turns Auto Coordination OFF. "

            + "Do not turn the phone bot ON while the shop PC is ON — "

            + "both on the same number can disconnect WhatsApp.")
        .setPositiveButton("PC is OFF, Start", (d, w) -> startWa())
        .setNegativeButton("Cancel", null).show();
  }
  void startWa() {
    sp().edit().putLong("wa_since", System.currentTimeMillis()).apply();
    NodeBridge.clearStaleStopControl(this);
    // Manual start: auto coordination OFF so auto does not fight the owner.
    sp().edit().putBoolean("wa_on", true).putBoolean("auto_coord", false).commit();
    // Write config from the main process first: the :node process reading
    // SharedPreferences secrets is not multi-process safe.
    try { NodeBridge.writeConfig(this, Api.secret(this, "agentkey"),
        Api.secret(this, "geminikey"), null); } catch (Exception e) {}
    Intent s = new Intent(this, NodeService.class);
    if (Build.VERSION.SDK_INT >= 26) startForegroundService(s); else startService(s);
    toast("Phone bot starting · Auto coordination OFF (manual)");
    home();
    if (!batteryExempt()) h.postDelayed(() -> new AlertDialog.Builder(this)
        .setTitle("Allow background running?")
        .setMessage("Android may stop the WhatsApp bot when the screen is off. Allow background running so the connection does not break.")
        .setPositiveButton("Allow", (d, w) -> requestBatteryExemption())
        .setNegativeButton("Later", null).show(), 600);
  }
  void requestPairingCode() {
    String digits = waPhone == null ? "" : waPhone.getText().toString().replaceAll("[^0-9]", "");
    if (digits.length() < 10) {
      toast("Enter the WhatsApp number with country code, e.g. 91XXXXXXXXXX");
      return;
    }
    sp().edit().putString("wa_phone", digits).apply();
    if (sp().getBoolean("wa_on", false)) {
      sendPairingControl(digits);
      toast("Requesting pairing code…");
    } else {
      // Bot is OFF: same PC-primary confirm, then start + queue the request
      // (control.json is read by Node on boot, so the code comes by itself).
      new AlertDialog.Builder(this)
          .setTitle("Is the PC bot OFF?")
          .setMessage("Auto Coordination already starts the phone bot by itself "

              + "when the PC goes offline, and keeps it standby while the PC is ON. "

              + "Manual start turns Auto Coordination OFF. "

              + "Do not turn the phone bot ON while the shop PC is ON — "

              + "both on the same number can disconnect WhatsApp.")
          .setPositiveButton("PC is OFF, Start", (d, w) -> {
            startWa();
            sendPairingControl(digits);
            toast("Bot starting — pairing code will appear here");
          })
          .setNegativeButton("Cancel", null).show();
    }
  }
  void sendPairingControl(String digits) {
    try {
      JSONObject extra = new JSONObject();
      extra.put("phone", digits);
      NodeBridge.sendControl(this, "pairing-code", extra);
    } catch (Exception e) {}
    if (waPairMsg != null) {
      waPairMsg.setText("Requesting code for +" + digits + " …");
      waPairMsg.setTextColor(MUTED);
      waPairMsg.setVisibility(View.VISIBLE);
    }
  }
  void stopWa() {
    sp().edit().remove("wa_since").apply();
    // Manual stop: auto coordination OFF so auto does not restart it.
    sp().edit().putBoolean("wa_on", false).putBoolean("auto_coord", false).commit();
    try { NodeBridge.writeConfig(this, Api.secret(this, "agentkey"), Api.secret(this, "geminikey"), null); } catch (Exception e) {}
    try { NodeBridge.sendControl(this, "wa-off", null); } catch (Exception e) {}
    toast("Phone bot OFF · Auto coordination OFF (manual)");
    home();
  }
  void updateWa() {
    boolean on = sp().getBoolean("wa_on", false);
    if (waUptime != null) {
      long since = sp().getLong("wa_since", 0);
      long sec = on && since > 0 ? (System.currentTimeMillis() - since) / 1000 : 0;
      waUptime.setText(String.format("Uptime %02d:%02d:%02d", sec / 3600, (sec / 60) % 60, sec % 60));
    }
    JSONObject s2 = readWaStatus();
    JSONObject s = readWaStatus();
    String state = s != null ? s.optString("state", "") : "";
    String error = s != null ? s.optString("error", "") : "";
    String number = s != null ? s.optString("number", "") : "";
    String pairCode = s != null ? s.optString("pairingCode", "") : "";
    String pairErr = s != null ? s.optString("pairingError", "") : "";
    long updatedAt = s != null ? s.optLong("updatedAt", 0) : 0;
    boolean stale = on && updatedAt > 0 && System.currentTimeMillis() - updatedAt > 60000
        && !state.equals("error");
    waTitle.setText(on ? "Bot is ON on phone" : "Bot is OFF on phone");
    setWaSwitch(on);
    if (coordSwitch != null && coordStatus != null) {
      boolean auto = sp().getBoolean("auto_coord", true);
      coordGuard = true; coordSwitch.setChecked(auto); coordGuard = false;
      long coordLast = sp().getLong("coord_last", 0);
      boolean pcOnline = sp().getBoolean("pc_online", false);
      if (!auto) {
        coordStatus.setText("Auto OFF — manual control");
        coordStatus.setTextColor(MUTED);
      } else if (coordLast == 0 || System.currentTimeMillis() - coordLast > 90000) {
        coordStatus.setText("Checking PC status…");
        coordStatus.setTextColor(ORANGE_DARK);
      } else if (pcOnline) {
        coordStatus.setText("PC online — phone bot standby (auto)");
        coordStatus.setTextColor(GREEN);
      } else if (on) {
        coordStatus.setText("PC offline — phone bot active (auto)");
        coordStatus.setTextColor(GREEN);
      } else {
        coordStatus.setText("PC offline — phone bot starting (auto)");
        coordStatus.setTextColor(ORANGE_DARK);
      }
    }
    waStartBtn.setText(on ? "Stop WhatsApp Bot" : "Start WhatsApp Bot");
    styleBtn(waStartBtn, on ? RED : GREEN, Color.WHITE);
    waRestartRow.setVisibility(on ? View.VISIBLE : View.GONE);
    // tile + subtitle + connection text by state
    int tileBg = GREEN_BG, tileFg = GREEN;
    if (!on) {
      waSub.setText("PC is primary"); waSub.setTextColor(GREEN);
      waConn.setText("Pair this phone once — scan the QR, or login with "
          + "the mobile number below. Session stays saved in the app.");
    } else if (state.equals("ready")) {
      waSub.setText("Connected" + (number.isEmpty() ? "" : " · +" + number));
      waSub.setTextColor(GREEN);
      waConn.setText("WhatsApp is connected on this phone.\n"
          + "Keep the PC bot OFF while this is ON.");
    } else if (state.equals("link")) {
      tileBg = PEACH; tileFg = ORANGE;
      long waitUntil = s != null ? s.optLong("linkWaitUntil", 0) : 0;
      long waitMin = waitUntil > System.currentTimeMillis() ? Math.max(1, (waitUntil - System.currentTimeMillis() + 59999) / 60000) : 0;
      waSub.setText("Link WhatsApp");
      waSub.setTextColor(ORANGE_DARK);
      waConn.setText("WhatsApp is not linked on this phone yet. Scan the QR when it appears, or login with the mobile number below."
          + (waitMin > 0 ? "\nNext QR in about " + waitMin + " min (waiting avoids a WhatsApp restriction). Tap Restart WhatsApp or request a pairing code to try now." : ""));
    } else if (state.equals("qr")) {
      tileBg = PEACH; tileFg = ORANGE;
      waSub.setText(pairCode.isEmpty() ? "Link WhatsApp - waiting for QR scan" : "Enter the pairing code");
      waSub.setTextColor(ORANGE_DARK);
      waConn.setText(pairCode.isEmpty()
          ? "Login with mobile number below, or scan the QR."
          : "Type the code in WhatsApp → Linked devices → Link with phone number.");
    } else if (state.equals("error")) {
      tileBg = RED_BG; tileFg = RED;
      waSub.setText("Error — see below"); waSub.setTextColor(RED);
      waConn.setText("The bot could not start. The error and log are shown above.");
    } else if (stale) {
      tileBg = PEACH; tileFg = ORANGE;
      waSub.setText("Not responding"); waSub.setTextColor(ORANGE_DARK);
      waConn.setText("The bot has not reported for over a minute. "
          + "Tap Stop, then Start again.");
    } else {
      tileBg = PEACH; tileFg = ORANGE;
      String nice = state.equals("extracting") ? "Preparing bot files…"
          : state.equals("authenticated") ? "Paired — connecting…"
          : state.equals("disconnected") ? "Disconnected — reconnecting…"
          : state.equals("loggedout") ? "Logged out — fresh QR coming…"
          : state.equals("no-key") ? "Agent key missing"
          : "Starting…";
      waSub.setText(nice); waSub.setTextColor(ORANGE_DARK);
      waConn.setText("Please wait a few seconds. "
          + "Then scan the QR, or login with the mobile number below.");
    }
    waTile.setBackground(rounded(tileBg, 17, 0, 0));
    waTileIcon.setColorFilter(tileFg);
    // QR image
    String qrPath = s != null ? s.optString("qrPng", "") : "";
    if (on && state.equals("qr") && !qrPath.isEmpty()) {
      File qf = new File(qrPath);
      String key = qrPath + ":" + qf.lastModified() + ":" + qf.length();
      if (!key.equals(lastQrKey)) {
        lastQrKey = key;
        Bitmap bm = BitmapFactory.decodeFile(qrPath);
        if (bm != null) waQr.setImageBitmap(bm);
      }
      waQr.setVisibility(View.VISIBLE);
    } else {
      waQr.setVisibility(View.GONE);
      lastQrKey = "";
    }
    // Pairing code (8 chars, shown as XXXX-XXXX) + pairing message/error
    if (waPairCode != null) {
      boolean showCode = on && !pairCode.isEmpty() && !state.equals("ready");
      if (showCode) {
        String c = pairCode.replaceAll("[^A-Za-z0-9]", "").toUpperCase();
        waPairCode.setText(c.length() == 8 ? c.substring(0, 4) + "-" + c.substring(4) : c);
        waPairCode.setVisibility(View.VISIBLE);
        waPairMsg.setText("Type it now in WhatsApp. Do not tap the button again while typing.");
        waPairMsg.setTextColor(MUTED);
        waPairMsg.setVisibility(View.VISIBLE);
      } else {
        waPairCode.setVisibility(View.GONE);
        if (!pairErr.isEmpty() && on) {
          waPairMsg.setText(pairErr);
          waPairMsg.setTextColor(RED);
          waPairMsg.setVisibility(View.VISIBLE);
        } else if (state.equals("ready")) {
          waPairMsg.setVisibility(View.GONE);
        }
        // else keep the "Requesting code…" message set by the button
      }
      if (waPairSection != null)
        waPairSection.setVisibility(state.equals("ready") && on ? View.GONE : View.VISIBLE);
    }
    String keyErr = s != null ? s.optString("keyError", "") : "";
    // Error card: actual error text + log tail whenever status is error
    if (!keyErr.isEmpty() && on) {
      waErrorCard.setVisibility(View.VISIBLE);
      waErrorText.setText(keyErr);
      waLogText.setText(tailLog());
    } else if (state.equals("error")) {
      waErrorCard.setVisibility(View.VISIBLE);
      waErrorText.setText((error.isEmpty() ? "No error message was saved." : error)
          + (on ? "" : "\n(This is from the last run — the bot is OFF now.)"));
      waLogText.setText(tailLog());
    } else {
      waErrorCard.setVisibility(View.GONE);
    }
  }

  // ================= Passport =================
  Spinner spinner(String[] items) {
    Spinner spn = new Spinner(this);
    ArrayAdapter<String> ad = new ArrayAdapter<String>(this,
        android.R.layout.simple_spinner_item, items);
    ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
    spn.setAdapter(ad);
    spn.setBackground(rounded(PEACH, 18, BORDER, 1));
    spn.setPadding(dp(16), dp(16), dp(16), dp(16));
    return spn;
  }
  void passport() {
    header("Passport Studio", "Passport photo sheet");
    sectionLabel("STEP 1 \u00b7 PHOTO");
    LinearLayout c = card();
    c.addView(tv("Make a passport sheet", 19, INK, true));
    add(c, tv("Choose a photo — the original background is kept by default. Tick the option below only if the customer wants it removed (white). The sheet is made here, no PC needed.", 14, MUTED, false), 8);
    LinearLayout srcRow = row();
    Button camB = outlineBtn("Camera", ORANGE_DARK, BORDER);
    srcRow.addView(camB, new LinearLayout.LayoutParams(0, -2, 1));
    Button pick = outlineBtn("Gallery", ORANGE_DARK, BORDER);
    LinearLayout.LayoutParams gplp = new LinearLayout.LayoutParams(0, -2, 1);
    gplp.leftMargin = dp(8); srcRow.addView(pick, gplp);
    Button recentB = outlineBtn("Recent WA", ORANGE_DARK, BORDER);
    LinearLayout.LayoutParams rwlp = new LinearLayout.LayoutParams(0, -2, 1);
    rwlp.leftMargin = dp(8); srcRow.addView(recentB, rwlp);
    add(c, srcRow, 16);
    camB.setOnClickListener(v -> {
      Intent i = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE);
      try { startActivityForResult(i, 16); } catch (Exception e) { toast("No camera app found"); }
    });
    pick.setOnClickListener(v -> {
      Intent i = new Intent(Intent.ACTION_GET_CONTENT); i.setType("image/*");
      startActivityForResult(i, 7);
    });
    // TODO: no Recent-WA media index in the app yet; Gallery is the working route.
    recentB.setOnClickListener(v -> toast("Recent WA not available yet \u2014 use Gallery"));
    final ImageView img = new ImageView(this);
    img.setAdjustViewBounds(true); img.setScaleType(ImageView.ScaleType.FIT_CENTER);
    img.setBackground(rounded(PEACH, 18, BORDER, 1)); img.setMinimumHeight(dp(180));
    if (passportPhoto != null) { img.setImageBitmap(passportPhoto); animateZoom(img); }
    c.addView(img, lp(-1, -2, 14));
    c.addView(label("STEP 2 \u00b7 OPTIONS"), lp(-1, -2, 18));
    final CheckBox bg = new CheckBox(this);
    bg.setText("Remove background (white) — only if customer asks"); bg.setChecked(false);   // V2.40 default: original background
    bg.setTextSize(16); bg.setTextColor(INK);
    bg.setButtonTintList(ColorStateList.valueOf(ORANGE));
    c.addView(bg, lp(-1, -2, 12));
    c.addView(label("BACKGROUND COLOUR"), lp(-1, -2, 10));
    final Spinner bgCol = spinner(new String[]{"White", "Blue", "Orange", "Green"});
    c.addView(bgCol, lp(-1, -2, 8));
    c.addView(label("PHOTO SIZE"), lp(-1, -2, 16));
    final Spinner size = spinner(new String[]{"30x35 (3x3.5cm)", "35x45", "25x35", "2x2 inch"});
    c.addView(size, lp(-1, -2, 8));
    final CheckBox a4 = new CheckBox(this);
    a4.setText("A4 sheet (otherwise 4×6)"); a4.setTextSize(16); a4.setTextColor(INK);
    a4.setButtonTintList(ColorStateList.valueOf(ORANGE));
    c.addView(a4, lp(-1, -2, 12));
    c.addView(label("HOW MANY PHOTOS"), lp(-1, -2, 10));
    final Spinner count = spinner(new String[]{"6"});
    c.addView(count, lp(-1, -2, 8));
    Runnable refill = () -> {
      String sk = size.getSelectedItem().toString().split(" ")[0];
      int[] counts = PassportSheet.allowedCounts(sk, a4.isChecked());
      String[] items = new String[counts.length];
      for (int i = 0; i < counts.length; i++) items[i] = counts[i] + " PIC";
      ArrayAdapter<String> ad = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, items);
      ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
      count.setAdapter(ad);
      if (items.length > 1) count.setSelection(1);
    };
    size.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
      public void onItemSelected(AdapterView<?> p, View v, int i, long id) { refill.run(); }
      public void onNothingSelected(AdapterView<?> p) {}
    });
    a4.setOnCheckedChangeListener((b, chk) -> refill.run());
    refill.run();
    c.addView(label("LAYOUT"), lp(-1, -2, 16));
    LinearLayout layRow = row();
    String[][] layouts = {{"4x6 · 6", "0", "6"}, {"4x6 · 8", "0", "8"},
        {"A4 · 30", "1", "30"}, {"A4 · 36", "1", "36"}, {"Custom", "", ""}};
    for (String[] L : layouts) {
      Button lb = smallBtn(L[0], CARD, INK); lb.setTextSize(12);
      LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(0, -2, 1);
      if (layRow.getChildCount() > 0) llp.leftMargin = dp(8);
      layRow.addView(lb, llp);
      lb.setOnClickListener(v -> {
        if (L[1].isEmpty()) { toast("Custom: choose size and count below"); return; }
        a4.setChecked(L[1].equals("1")); refill.run();
        for (int i = 0; i < count.getCount(); i++)
          if (count.getItemAtPosition(i).toString().startsWith(L[2] + " ")) count.setSelection(i);
        toast("Layout " + L[0]);
      });
    }
    c.addView(layRow, lp(-1, -2, 8));
    LinearLayout cutRow = row();
    cutRow.addView(tv("Cut Border", 15, INK, true), new LinearLayout.LayoutParams(0, -2, 1));
    Switch cutSwitch = new Switch(this); cutSwitch.setShowText(false);
    cutSwitch.setChecked(sp().getBoolean("pp_cut_border", true));
    cutSwitch.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
    cutSwitch.setTrackTintList(new ColorStateList(
        new int[][]{{android.R.attr.state_checked}, {}}, new int[]{ORANGE, 0xFFCBD5E1}));
    cutRow.addView(cutSwitch);
    c.addView(cutRow, lp(-1, -2, 12));
    // NOTE: preference saved; sheet builder does not read it yet (TODO in report).
    cutSwitch.setOnCheckedChangeListener((v, chk) ->
        sp().edit().putBoolean("pp_cut_border", chk).apply());
    c.addView(label("STEP 3 \u00b7 MAKE & PRINT"), lp(-1, -2, 18));
    Button make = btn("Make Sheet", ORANGE);
    add(c, make, 16);
    final TextView ppStatus = tv("", 14, MUTED, true);
    add(c, ppStatus, 10);
    final LinearLayout printSlot = new LinearLayout(this);
    printSlot.setOrientation(LinearLayout.VERTICAL);
    c.addView(printSlot, lp(-1, -2, 0));
    add(content, c, 10);
    make.setOnClickListener(v -> {
      if (passportPhoto == null) { toast("Choose a photo first"); return; }
      String sk = size.getSelectedItem().toString().split(" ")[0];
      int n = Integer.parseInt(count.getSelectedItem().toString().split(" ")[0]);
      int[] cols = {0xFFFFFFFF, 0xFFD6E8FA, 0xFFFFE3C4, 0xFFD3F0D8};
      int bgColor = cols[bgCol.getSelectedItemPosition()];
      make.setEnabled(false); ppStatus.setText(bg.isChecked() ? "Removing background…" : "Making sheet…");
      new Thread(() -> {
        try {
          Bitmap photo = passportPhoto; String note = "";
          if (bg.isChecked()) {
            try { photo = BgRemoval.remove(this, passportPhoto); note = "Background removed · "; }
            catch (Throwable e) { note = "Background removal failed (" + e.getMessage() + "), original used · "; }
          }
          float[] rect = FaceFrame.cropRect(passportPhoto, sk);
          Bitmap sheet = rect != null
            ? PassportSheet.buildSheetRect(photo, Math.min(n, PassportSheet.perSheet(sk, a4.isChecked())), sk, a4.isChecked(), bgColor, rect)
            : PassportSheet.buildSheet(photo, Math.min(n, PassportSheet.perSheet(sk, a4.isChecked())), sk, a4.isChecked(), bgColor);
          File t = new File(getCacheDir(), "passport_sheet.jpg");
          PassportSheet.saveJpeg(sheet, t);
          final String fnote = note;
          Bitmap preview = sheet.getWidth() > 900 ? Bitmap.createScaledBitmap(sheet, 900, sheet.getHeight() * 900 / sheet.getWidth(), true) : sheet;
          h.post(() -> {
            make.setEnabled(true);
            ppStatus.setText(fnote + "Sheet ready: " + n + " PIC · " + sk + (a4.isChecked() ? " · A4" : " · 4×6"));
            img.setImageBitmap(preview); animateZoom(img);
            printSlot.removeAllViews();
            Button pr = btn("Print Sheet (WiFi Printer)", GREEN);
            printSlot.addView(pr, lp(-1, -2, 14));
            pr.setOnClickListener(x -> {
              String ip = sp().getString("printer_ip", "").trim();
              if (ip.isEmpty()) { toast("Set the printer IP in Settings"); return; }
              new Thread(() -> {
                try {
                  byte[] d = readAll(new FileInputStream(t));
                  IppPrint.Options op = new IppPrint.Options();
                  op.color = true; op.media = a4.isChecked() ? IppPrint.MEDIA_A4 : IppPrint.MEDIA_4X6;
                  op.jobName = "Passport sheet";
                  IppPrint.Result r = IppPrint.printJpeg(ip, d, op);
                  h.post(() -> toast(r.ok ? "Printed" : "Print failed: " + r.error));
                } catch (Exception e) { h.post(() -> toast(e.getMessage())); }
              }).start();
            });
            Button ps = outlineBtn("Print Screen (WiFi / USB)", INK, BORDER);
            printSlot.addView(ps, lp(-1, -2, 10));
            ps.setOnClickListener(x -> printFile(t, "Passport sheet", false));
            Button saveShare = outlineBtn("Save / Share", ORANGE_DARK, BORDER);
            printSlot.addView(saveShare, lp(-1, -2, 10));
            saveShare.setOnClickListener(x -> {
              try {
                File dst = new File(getExternalFilesDir(null), "passport_sheet.jpg");
                java.nio.file.Files.copy(t.toPath(), dst.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                Intent i = new Intent(Intent.ACTION_SEND); i.setType("image/jpeg");
                i.putExtra(Intent.EXTRA_STREAM, Uri.parse(
                    "content://com.therajesh.agent.update/passport_sheet.jpg"));
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(i, "Share passport sheet"));
                toast("Saved: " + dst.getAbsolutePath());
              } catch (Exception e) { toast("Save failed: " + e.getMessage()); }
            });
          });
        } catch (Throwable e) { h.post(() -> { make.setEnabled(true); ppStatus.setText("Sheet failed: " + e.getMessage()); }); }
      }).start();
    });
  }
  // Signed PDF: verify + badge stamp via embedded Node (same core as Windows/website). Fail-open.
  volatile String lastSigNote = "";
  byte[] sigStamp(byte[] data, String name) {
    lastSigNote = "";
    if (data == null || !name.toLowerCase().endsWith(".pdf")) return data;
    try {
      File dir = NodeBridge.bridgeDir(this); dir.mkdirs();
      String id = String.valueOf(System.currentTimeMillis());
      File in = new File(dir, "sig-in-" + id + ".pdf"), out = new File(dir, "sig-out-" + id + ".pdf"), res = new File(dir, "sig-res-" + id + ".json");
      FileOutputStream fo = new FileOutputStream(in); fo.write(data); fo.close();
      JSONObject extra = new JSONObject();
      extra.put("in", in.getAbsolutePath()); extra.put("out", out.getAbsolutePath()); extra.put("result", res.getAbsolutePath());
      NodeBridge.sendControl(this, "sig-stamp", extra);
      for (int i = 0; i < 60 && !res.exists(); i++) Thread.sleep(500);
      byte[] result = data;
      if (res.exists()) {
        JSONObject v = new JSONObject(new String(readAll(new FileInputStream(res)), "UTF-8"));
        if (v.optBoolean("stamped") && out.exists()) {
          result = readAll(new FileInputStream(out));
          String kind = v.optString("kind");
          lastSigNote = ("valid".equals(kind) ? "Signature valid" : "invalid".equals(kind) ? "Signature Invalid" : "? Signature Not Verified")
              + (v.optString("signer").isEmpty() ? "" : " · " + v.optString("signer")) + " — badge stamped";
          h.post(() -> toast(lastSigNote));
        } else if (v.optBoolean("signed")) {
          lastSigNote = "Signed PDF: " + v.optString("kind");
          h.post(() -> toast(lastSigNote));
        }
      }
      in.delete(); out.delete(); res.delete();
      return result;
    } catch (Exception e) { return data; }
  }
  static byte[] readAll(InputStream in) throws Exception {
    ByteArrayOutputStream b = new ByteArrayOutputStream();
    byte[] buf = new byte[16384]; int n;
    while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
    return b.toByteArray();
  }
  protected void onActivityResult(int req, int res, Intent data) {
    super.onActivityResult(req, res, data);
    if (res == RESULT_OK && req >= 11 && req <= 14) {
      try {
        if (req == 11 && data != null && data.getExtras() != null
            && data.getExtras().get("data") instanceof Bitmap) {
          scanPages.add((Bitmap) data.getExtras().get("data")); tab = "tools"; toolMode = "scanner"; home(); return;
        }
        if (data != null && data.getData() != null) {
          Bitmap b = loadPicked(data.getData());
          if (req == 12) { scanPages.add(b); toolMode = "scanner"; }
          else if (req == 13) { idFront = b; toolMode = "idcard"; }
          else if (req == 14) { idBack = b; toolMode = "idcard"; }
          tab = "tools"; home(); return;
        }
      } catch (Exception e) { toast("Could not read that photo"); }
    }
    if (req == 15 && res == RESULT_OK && data != null) {   // Wi-Fi Share file pick (multiple)
      wifiUris.clear();
      if (data.getClipData() != null) {
        for (int i = 0; i < data.getClipData().getItemCount(); i++)
          wifiUris.add(data.getClipData().getItemAt(i).getUri());
      } else if (data.getData() != null) wifiUris.add(data.getData());
      for (Uri u : wifiUris) try {
        getContentResolver().takePersistableUriPermission(u,
            Intent.FLAG_GRANT_READ_URI_PERMISSION);
      } catch (Exception ignored) {}
      tab = "tools"; toolMode = "wifi"; home(); return;
    }
    if (req == 16 && res == RESULT_OK && data != null && data.getExtras() != null
        && data.getExtras().get("data") instanceof Bitmap) {
      passportPhoto = (Bitmap) data.getExtras().get("data");
      tab = "passport"; home(); return;
    }
    if (req == 7 && res == RESULT_OK && data != null && data.getData() != null) {
      try {
        InputStream in1 = getContentResolver().openInputStream(data.getData());
        int rot = PassportSheet.exifRotationDegrees(in1); in1.close();
        InputStream in2 = getContentResolver().openInputStream(data.getData());
        BitmapFactory.Options bo = new BitmapFactory.Options(); bo.inJustDecodeBounds = true;
        BitmapFactory.decodeStream(in2, null, bo); in2.close();
        int sample = 1; while (bo.outWidth / sample > 1600 || bo.outHeight / sample > 1600) sample *= 2;
        InputStream in = getContentResolver().openInputStream(data.getData());
        BitmapFactory.Options o2 = new BitmapFactory.Options(); o2.inSampleSize = sample;
        passportPhoto = PassportSheet.rotate(BitmapFactory.decodeStream(in, null, o2), rot);
        in.close();
        tab = "passport"; home();
      } catch (Exception e) { toast("Could not read that photo"); }
    }
  }


  // ================= Tools: Scanner / ID-PVC / Telegram / P2P =================
  void tools() {
    if (toolMode.equals("scanner")) { scanner(); return; }
    if (toolMode.equals("idcard")) { idcard(); return; }
    if (toolMode.equals("telegram")) { telegram(); return; }
    if (toolMode.equals("p2p")) { p2p(); return; }
    if (toolMode.equals("wifi")) { wifiShare(); return; }
    header("Services", "Tools & Utility \u00b7 Everything for the counter");
    String[][] tools = {
      {"Wi-Fi Share", "Customer files by QR, same Wi-Fi", "wifi"},
      {"Scanner", "Camera scan to PDF, enhance & print", "scanner"},
      {"ID Card / PVC", "Front + back card sheet on A4", "idcard"},
      {"P2P File Share", "Direct transfer to PC or phone", "p2p"},
      {"Telegram", "Sync & quick-print Telegram files", "telegram"}};
    int[] icons = {R.drawable.ic_wifi, R.drawable.ic_scan, R.drawable.ic_card,
        R.drawable.ic_p2p, R.drawable.ic_telegram};
    for (int i = 0; i < tools.length; i += 2) {
      LinearLayout r = row();
      for (int j = i; j < Math.min(i + 2, tools.length); j++) {
        final String mode = tools[j][2];
        LinearLayout tile = card(); tile.setMinimumHeight(dp(132));
        tile.setClickable(true); tile.setFocusable(true); pressAnim(tile);
        tile.addView(iconTile(icons[j], PEACH, ORANGE, 50, 26));
        tile.addView(tv(tools[j][0], 16, INK, true), lp(-1, -2, 10));
        tile.addView(tv(tools[j][1], 12, MUTED, false), lp(-1, -2, 3));
        tile.setOnClickListener(v -> { toolMode = mode; home(); });
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1);
        if (j > i) tlp.leftMargin = dp(16);
        r.addView(tile, tlp);
        animatePop(tile, 60 + j * 50);
      }
      if (i + 1 >= tools.length) r.addView(new View(this),
          new LinearLayout.LayoutParams(0, -2, 1));
      add(content, r, i == 0 ? 16 : 12);
    }
    TextView strip = tv("Standby \u2014 PC is primary", 13, MUTED, true);
    strip.setGravity(Gravity.CENTER); strip.setPadding(dp(16), dp(8), dp(16), dp(8));
    strip.setBackground(rounded(PEACH, 999, BORDER, 1));
    add(content, strip, 16);
  }
  void toolBack(String title, String sub) {
    header(title, sub);
    Button back = smallBtn("Back to Tools", CARD, ORANGE_DARK);
    add(content, back, 14);
    back.setOnClickListener(v -> { toolMode = "menu"; home(); });
  }
  Bitmap loadPicked(Uri uri) throws Exception {
    InputStream i1 = getContentResolver().openInputStream(uri);
    int rot = PassportSheet.exifRotationDegrees(i1); i1.close();
    InputStream i2 = getContentResolver().openInputStream(uri);
    BitmapFactory.Options bo = new BitmapFactory.Options(); bo.inJustDecodeBounds = true;
    BitmapFactory.decodeStream(i2, null, bo); i2.close();
    int sample = 1; while (bo.outWidth / sample > 2000 || bo.outHeight / sample > 2000) sample *= 2;
    InputStream in = getContentResolver().openInputStream(uri);
    BitmapFactory.Options o = new BitmapFactory.Options(); o.inSampleSize = sample;
    Bitmap b = PassportSheet.rotate(BitmapFactory.decodeStream(in, null, o), rot); in.close();
    return b;
  }
  void scanner() {
    toolBack("Scanner", "Scan pages to PDF");
    LinearLayout c = card(); cardTitle(c, R.drawable.ic_scan, "Camera Scanner", PEACH, ORANGE);
    add(c, tv(scanPages.size() + " page(s) scanned. Add pages, then make the PDF.", 14, MUTED, false), 8);
    for (Bitmap b : scanPages) {
      ImageView iv = new ImageView(this); iv.setImageBitmap(b);
      iv.setAdjustViewBounds(true); iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
      iv.setBackground(rounded(PEACH, 18, BORDER, 1)); iv.setMinimumHeight(dp(160));
      c.addView(iv, lp(-1, -2, 12));
    }
    Button cam = btn("Scan Page (Camera)", ORANGE); add(c, cam, 16);
    cam.setOnClickListener(v -> startActivityForResult(
        new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE), 11));
    Button gal = outlineBtn("Add Page from Gallery", INK, BORDER); add(c, gal, 10);
    gal.setOnClickListener(v -> { Intent i = new Intent(Intent.ACTION_GET_CONTENT);
      i.setType("image/*"); startActivityForResult(i, 12); });
    if (!scanPages.isEmpty()) {
      Button clear = outlineBtn("Clear Pages", RED, BORDER); add(c, clear, 10);
      clear.setOnClickListener(v -> { scanPages.clear(); home(); });
      Button make = btn("Make PDF & Save", GREEN); add(c, make, 14);
      final TextView st = tv("", 14, MUTED, true); add(c, st, 10);
      make.setOnClickListener(v -> new Thread(() -> {
        try {
          List<Bitmap> pages = new ArrayList<>();
          for (Bitmap b : scanPages) pages.add(Tools.enhance(b, true));
          File f = new File(getCacheDir(), "scan_" + System.currentTimeMillis() + ".pdf");
          Tools.makePdf(pages, f);
          String where = ExternalFiles.save(this, f.getName(), readAll(new FileInputStream(f)), "application/pdf");
          h.post(() -> { st.setText("Saved " + where);
            Button pr = btn("Print Scan (WiFi Printer)", GREEN); add(c, pr, 12);
            pr.setOnClickListener(x -> ippPrintFile(f, true));
            Button ps = outlineBtn("Print Screen (WiFi / USB)", INK, BORDER); add(c, ps, 10);
            ps.setOnClickListener(x -> printFile(f, "Scan", true)); });
        } catch (Exception e) { h.post(() -> st.setText("Scan failed: " + e.getMessage())); }
      }).start());
    }
    add(content, c, 14);
  }
  void ippPrintFile(File f, boolean pdf) {
    String ip = sp().getString("printer_ip", "").trim();
    if (ip.isEmpty()) { toast("Set the printer IP in Settings first"); return; }
    toast("Printing…");
    new Thread(() -> {
      try {
        byte[] d = readAll(new FileInputStream(f));
        IppPrint.Options op = new IppPrint.Options(); op.color = true;
        op.media = IppPrint.MEDIA_A4; op.jobName = f.getName();
        IppPrint.Result r = pdf ? IppPrint.printPdf(ip, d, op) : IppPrint.printJpeg(ip, ImagePrint.normalizeJpeg(d), op);
        h.post(() -> toast(r.ok ? "Printed" : "Print failed: " + r.error));
      } catch (Exception e) { h.post(() -> toast("Print failed: " + e.getMessage())); }
    }).start();
  }
  void idcard() {
    toolBack("ID / PVC Card", "Card sheet on A4");
    LinearLayout c = card(); cardTitle(c, R.drawable.ic_card, "ID Card Sheet", PEACH, ORANGE);
    add(c, tv("Choose front and back photos. Sheet is made at PVC card size (85.6 × 54 mm) on A4.", 14, MUTED, false), 8);
    Button bf = outlineBtn(idFront == null ? "Choose Front Photo" : "Front — Change", ORANGE_DARK, BORDER);
    add(c, bf, 16);
    bf.setOnClickListener(v -> { Intent i = new Intent(Intent.ACTION_GET_CONTENT);
      i.setType("image/*"); startActivityForResult(i, 13); });
    if (idFront != null) { ImageView iv = new ImageView(this); iv.setImageBitmap(idFront);
      iv.setAdjustViewBounds(true); iv.setMinimumHeight(dp(140)); c.addView(iv, lp(-1, -2, 12)); }
    Button bb = outlineBtn(idBack == null ? "Choose Back Photo" : "Back — Change", ORANGE_DARK, BORDER);
    add(c, bb, 12);
    bb.setOnClickListener(v -> { Intent i = new Intent(Intent.ACTION_GET_CONTENT);
      i.setType("image/*"); startActivityForResult(i, 14); });
    if (idBack != null) { ImageView iv = new ImageView(this); iv.setImageBitmap(idBack);
      iv.setAdjustViewBounds(true); iv.setMinimumHeight(dp(140)); c.addView(iv, lp(-1, -2, 12)); }
    c.addView(label("HOW MANY CARDS"), lp(-1, -2, 16));
    final Spinner pairs = spinner(new String[]{"1 Card", "2 Cards", "3 Cards", "4 Cards"});
    c.addView(pairs, lp(-1, -2, 8));
    Button make = btn("Make ID Card Sheet", ORANGE); add(c, make, 16);
    final TextView st = tv("", 14, MUTED, true); add(c, st, 10);
    final LinearLayout slot = new LinearLayout(this); slot.setOrientation(LinearLayout.VERTICAL);
    c.addView(slot, lp(-1, -2, 0));
    make.setOnClickListener(v -> {
      if (idFront == null) { toast("Choose the front photo first"); return; }
      int n = pairs.getSelectedItemPosition() + 1; make.setEnabled(false); st.setText("Making sheet…");
      new Thread(() -> {
        try {
          Bitmap sheet = Tools.idSheet(idFront, idBack, n);
          File f = new File(getCacheDir(), "id_card_sheet.jpg");
          PassportSheet.saveJpeg(sheet, f);
          String where = ExternalFiles.save(this, "id_card_sheet_" + System.currentTimeMillis() + ".jpg",
              readAll(new FileInputStream(f)), "image/jpeg");
          Bitmap prev = Bitmap.createScaledBitmap(sheet, 800, sheet.getHeight() * 800 / sheet.getWidth(), true);
          h.post(() -> { make.setEnabled(true); st.setText("Sheet ready Saved " + where);
            ImageView iv = new ImageView(this); iv.setImageBitmap(prev); iv.setAdjustViewBounds(true);
            slot.removeAllViews(); slot.addView(iv, lp(-1, -2, 12));
            Button pr = btn("Print Sheet (WiFi Printer)", GREEN); slot.addView(pr, lp(-1, -2, 12));
            pr.setOnClickListener(x -> ippPrintFile(f, false));
            Button ps = outlineBtn("Print Screen (WiFi / USB)", INK, BORDER); slot.addView(ps, lp(-1, -2, 10));
            ps.setOnClickListener(x -> printFile(f, "ID card sheet", false)); });
        } catch (Exception e) { h.post(() -> { make.setEnabled(true); st.setText("Failed: " + e.getMessage()); }); }
      }).start();
    });
    add(content, c, 14);
  }
  void telegram() {
    toolBack("Telegram", "Bot and Telegram orders");
    LinearLayout c = card(); cardTitle(c, R.drawable.ic_telegram, "Telegram Bot", PEACH, ORANGE);
    tgStatus = tv("Checking…", 15, MUTED, true); add(c, tgStatus, 10);
    add(c, tv("Telegram orders come into the same Live Queue with a Telegram label. Cash orders can be approved there. The bot runs on the website server, so it works even when the PC is off.", 14, MUTED, false), 8);
    Button setup = btn("Setup / Repair Telegram Bot", ORANGE); add(c, setup, 16);
    setup.setOnClickListener(v -> new Thread(() -> {
      try { String r = Api.post(this, "admin/tg-setup");
        h.post(() -> { toast("Telegram setup done"); telegramRefresh(); }); }
      catch (Exception e) { h.post(() -> toast("Setup failed: " + e.getMessage())); }
    }).start());
    Button queueBtn = outlineBtn("Open Live Queue", INK, BORDER); add(c, queueBtn, 10);
    queueBtn.setOnClickListener(v -> { tab = "queue"; home(); });
    add(content, c, 14);
    telegramRefresh();
  }
  void telegramRefresh() {
    new Thread(() -> {
      try {
        JSONObject tg = new JSONObject(Api.get(this, "admin/tg-status")).optJSONObject("tg");
        String s = tg == null ? "No status" :
          (tg.optBoolean("configured") ? "Bot ON" : "Bot not configured")
          + (tg.optString("username").isEmpty() ? "" : " · @" + tg.optString("username"));
        h.post(() -> { if (tgStatus != null) tgStatus.setText(s); });
      } catch (Exception e) { h.post(() -> { if (tgStatus != null) tgStatus.setText("Status error: " + e.getMessage()); }); }
    }).start();
  }
  void p2p() {
    toolBack("P2P Receive", "Direct from customer phone");
    LinearLayout c = card(); cardTitle(c, R.drawable.ic_p2p, "P2P Receiver (Standby)", PEACH, ORANGE);
    add(c, tv("Use only when the shop PC is OFF. If the PC receiver is online it stays primary and this phone waits. Received files save to Documents/Android Agent and show below.", 14, MUTED, false), 8);
    p2pStatus = tv("Starting receiver…", 15, MUTED, true); add(c, p2pStatus, 10);
    p2pView = new WebView(this);
    p2pView.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(220)));
    WebSettings ws = p2pView.getSettings();
    ws.setJavaScriptEnabled(true); ws.setDomStorageEnabled(true);
    p2pView.addJavascriptInterface(new Object() {
      @JavascriptInterface public void status(String s) {
        h.post(() -> { if (p2pStatus != null) p2pStatus.setText("P2P: " + s); }); }
      @JavascriptInterface public void order(String json) {
        h.post(() -> { if (p2pStatus != null) p2pStatus.setText("P2P order received " + json); toast("P2P order received"); }); }
      @JavascriptInterface public void file(String name, String b64) {
        new Thread(() -> { try {
          ExternalFiles.save(MainActivity.this, "p2p_" + System.currentTimeMillis() + "_" + name,
              android.util.Base64.decode(b64, 0), ExternalFiles.mimeOf(name));
        } catch (Exception e) {} }).start(); }
    }, "AndroidP2P");
    String key = Api.secret(this, "agentkey");
    String html = "<html><head><meta name='viewport' content='width=device-width,initial-scale=1'>"
      + "<style>body{font-family:sans-serif;background:#fff6ec;color:#17202b;padding:14px}"
      + "#p2pBadge{display:inline-block;padding:8px 14px;border-radius:999px;font-weight:700}</style></head><body>"
      + "<div id='p2pBadge'>P2P Receiver: Connecting…</div><div id='log'></div>"
      + "<script>window.__P2P_AUTH__=function(){return {'x-agent-key':" + JSONObject.quote(key == null ? "" : key) + "}};</script>"
      + "<script src='" + Api.SITE + "/p2p.js'></script>"
      + "<script src='" + Api.SITE + "/p2p-counter.js'></script>"
      + "<script>var seen={};setInterval(function(){try{AndroidP2P.status(P2PCounter.status());"
      + "P2PCounter.orders().forEach(function(o){if(seen[o.id])return;seen[o.id]=1;"
      + "AndroidP2P.order('#'+(o.token||o.id)+' Rs '+(o.amount||'')+' '+(o.status||''));"
      + "(o.files||[]).forEach(function(f){var b=P2PCounter.blob(f.id);if(!b)return;"
      + "var r=new FileReader();r.onload=function(){AndroidP2P.file(f.name||'file',String(r.result).split(',')[1]||'')};r.readAsDataURL(b)});});"
      + "}catch(e){}},3000);</script></body></html>";
    p2pView.loadDataWithBaseURL(Api.SITE + "/", html, "text/html", "UTF-8", null);
    c.addView(p2pView, lp(-1, -2, 14));
    add(content, c, 14);
  }

  // ================= Wi-Fi Share (v2.27) =================
  void wifiShare() {
    WifiShare.start(this);
    WifiShare.discoverNow();
    toolBack("Wi-Fi Share", "Same Wi-Fi \u00b7 auto-connect \u00b7 auto-accept \u00b7 auto-resume");
    sectionLabel("CUSTOMER");
    // Customer Receive card (v2.28): customer scans the QR on the same
    // Wi-Fi and uploads from their browser; files land in
    // Documents/Android Agent/RajeshShare/Customer.
    LinearLayout cust = card();
    cardTitle(cust, R.drawable.ic_download, "Customer Receive", GREEN_BG, GREEN);
    add(cust, tv("Customer scans this QR with their phone camera (same shop Wi-Fi) "
        + "and chooses files — nothing is received until you tap Accept here "
        + "(Reject = no files). No internet, no app. Accepted files save to "
        + "Documents/Android Agent/RajeshShare/Customer.", 14, MUTED, false), 8);
    custQr = new ImageView(this);
    custQr.setScaleType(ImageView.ScaleType.FIT_CENTER);
    custQr.setBackground(rounded(Color.WHITE, 18, BORDER, 1));
    custQr.setPadding(dp(8), dp(8), dp(8), dp(8));
    LinearLayout.LayoutParams qrp = new LinearLayout.LayoutParams(dp(230), dp(230));
    qrp.topMargin = dp(16); qrp.gravity = Gravity.CENTER_HORIZONTAL;
    cust.addView(custQr, qrp);
    custUrl = tv("", 14, ORANGE_DARK, true);
    custUrl.setGravity(Gravity.CENTER); custUrl.setTextIsSelectable(true);
    add(cust, custUrl, 10);
    custBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
    custBar.setMax(100); custBar.setVisibility(View.GONE);
    try { custBar.getProgressDrawable().setColorFilter(GREEN, PorterDuff.Mode.SRC_IN); }
    catch (Exception ignored) {}
    cust.addView(custBar, lp(-1, dp(10), 10));
    custStatus = tv(CustomerReceive.lastStatus, 15,
        CustomerReceive.lastStatus.contains("Complete") ? GREEN : MUTED, true);
    add(cust, custStatus, 8);
    add(cust, waveDots(GREEN), 8);
    custApproveBox = new LinearLayout(this);
    custApproveBox.setOrientation(LinearLayout.VERTICAL);
    custApproveBox.setBackground(rounded(PEACH, 18, BORDER, 1));
    custApproveBox.setPadding(dp(16), dp(16), dp(16), dp(16));
    custApproveBox.setVisibility(View.GONE);
    custApproveText = tv("", 15, INK, true);
    custApproveBox.addView(custApproveText);
    LinearLayout approveBtns = row();
    Button custAccept = btn("Accept", GREEN);
    approveBtns.addView(custAccept, new LinearLayout.LayoutParams(0, -2, 1));
    Button custReject = btn("Reject", RED);
    LinearLayout.LayoutParams rbp = new LinearLayout.LayoutParams(0, -2, 1);
    rbp.leftMargin = dp(8); approveBtns.addView(custReject, rbp);
    custApproveBox.addView(approveBtns, lp(-1, -2, 12));
    add(cust, custApproveBox, 12);
    custAccept.setOnClickListener(v -> {
      if (CustomerReceive.decide(CustomerReceive.pendingId(), true))
        toast("Accepted — customer is sending");
      refreshCustomerCard();
    });
    custReject.setOnClickListener(v -> {
      if (CustomerReceive.decide(CustomerReceive.pendingId(), false))
        toast("Rejected — no files received");
      refreshCustomerCard();
    });
    LinearLayout custBtns = row();
    custToggle = smallBtn("Stop", CARD, RED);
    custBtns.addView(custToggle, new LinearLayout.LayoutParams(0, -2, 1));
    Button custNew = smallBtn("New QR", CARD, ORANGE_DARK);
    LinearLayout.LayoutParams nbp = new LinearLayout.LayoutParams(0, -2, 1);
    nbp.leftMargin = dp(8); custBtns.addView(custNew, nbp);
    Button custCopy = smallBtn("Copy Link", CARD, INK);
    LinearLayout.LayoutParams cbp = new LinearLayout.LayoutParams(0, -2, 1);
    cbp.leftMargin = dp(8); custBtns.addView(custCopy, cbp);
    add(cust, custBtns, 14);
    Button custFolder = btn("Open Customer Folder", GREEN);
    add(cust, custFolder, 12);
    custToggle.setOnClickListener(v -> {
      if (CustomerReceive.isRunning()) CustomerReceive.stop();
      else CustomerReceive.start(this);
      refreshCustomerCard();
    });
    custNew.setOnClickListener(v -> {
      CustomerReceive.stop(); CustomerReceive.start(this);
      toast("New QR ready — old link stopped working");
      refreshCustomerCard();
    });
    custCopy.setOnClickListener(v -> {
      String url = CustomerReceive.url();
      if (url.isEmpty()) { toast("No link yet — connect this phone to shop Wi-Fi"); return; }
      ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
      if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Customer Receive", url));
      toast("Link copied");
    });
    custFolder.setOnClickListener(v -> openReceivedFolder("RajeshShare/Customer"));
    add(content, cust, 10);
    refreshCustomerCard();
    sectionLabel("SHOP PC \u00b7 SEND & RECEIVE");
    // Devices card: auto-updates every few seconds, no manual IP ever.
    LinearLayout c = card(); cardTitle(c, R.drawable.ic_wifi, "Devices on this Wi-Fi", PEACH, ORANGE);
    String ip = WifiShare.localIp();
    add(c, tv("This phone: " + WifiShare.deviceName(this)
        + (ip.isEmpty() ? "" : " · " + ip)
        + "\nListening always — the shop PC appears here automatically when both are on the same Wi-Fi.", 14, MUTED, false), 8);
    wifiDeviceList = new LinearLayout(this);
    wifiDeviceList.setOrientation(LinearLayout.VERTICAL);
    c.addView(wifiDeviceList, lp(-1, -2, 6));
    Button discover = outlineBtn("Discover Devices", ORANGE_DARK, BORDER);
    add(c, discover, 14);
    discover.setOnClickListener(v -> { WifiShare.discoverNow(); toast("Searching on Wi-Fi…"); });
    add(content, c, 14);
    // Send card
    LinearLayout s = card(); cardTitle(s, R.drawable.ic_upload, "Send Files", PEACH, ORANGE);
    wifiSelected = tv("", 15, INK, true); add(s, wifiSelected, 10);
    wifiPicked = tv("", 14, MUTED, false); add(s, wifiPicked, 6);
    Button pick = outlineBtn("Choose Files", INK, BORDER); add(s, pick, 14);
    pick.setOnClickListener(v -> {
      Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
      i.addCategory(Intent.CATEGORY_OPENABLE);
      i.setType("*/*");
      i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
      startActivityForResult(i, 15);
    });
    wifiSendBtn = btn("Send", ORANGE); add(s, wifiSendBtn, 12);
    wifiCode = tv("", 15, ORANGE_DARK, true); add(s, wifiCode, 10);
    wifiBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
    wifiBar.setMax(100); wifiBar.setVisibility(View.GONE);
    try { wifiBar.getProgressDrawable().setColorFilter(ORANGE, PorterDuff.Mode.SRC_IN); }
    catch (Exception ignored) {}
    s.addView(wifiBar, lp(-1, dp(10), 8));
    wifiStatus = tv(WifiShare.lastStatus == null ? "" : WifiShare.lastStatus, 15,
        WifiShare.lastStatus != null && WifiShare.lastStatus.contains("Complete") ? GREEN : MUTED, true);
    add(s, wifiStatus, 8);
    wifiQueue = tv(WifiShare.queueStatus(), 13, MUTED, false); add(s, wifiQueue, 6);
    add(s, waveDots(ORANGE), 8);
    wifiSendBtn.setOnClickListener(v -> startWifiSend());
    add(content, s, 14);
    // Receive info card
    LinearLayout r = card(); cardTitle(r, R.drawable.ic_download, "Receive Files", GREEN_BG, GREEN);
    add(r, tv("Files from the PC or another phone are received automatically \u2014 no Accept / Reject, no code. Progress shows here and in the notification, and finishes at \u2713 Complete \u2014 100%. Multiple files wait in a queue and come one by one.\n\nReceived files save to Documents/Android Agent/RajeshShare. If Wi-Fi drops mid-file, the transfer resumes by itself from where it stopped \u2014 the file is never lost and never needs restarting.", 14, MUTED, false), 8);
    Button openFolder = btn("Open Received Folder", GREEN); add(r, openFolder, 14);
    openFolder.setOnClickListener(v -> openWifiFolder());
    add(content, r, 14);
    refreshWifiDevices();
    refreshWifiSendCard();
  }
  void refreshCustomerCard() {
    if (custQr == null) return;
    String url = CustomerReceive.url();
    boolean running = CustomerReceive.isRunning();
    if (!url.isEmpty()) {
      custQr.setImageBitmap(qrBitmap(url));
      custQr.setVisibility(View.VISIBLE);
      custUrl.setText(url);
    } else {
      custQr.setVisibility(View.GONE);
      custUrl.setText(running
          ? "Connect this phone to the shop Wi-Fi to show the QR"
          : "Stopped — tap Start to show the QR");
    }
    if (custToggle != null) {
      custToggle.setText(running ? "Stop" : "Start");
      styleBtn(custToggle, CARD, running ? RED : GREEN);
    }
    if (custStatus != null && !CustomerReceive.lastStatus.isEmpty()) {
      custStatus.setText(CustomerReceive.lastStatus);
      custStatus.setTextColor(
          CustomerReceive.lastStatus.contains("Complete") ? GREEN : MUTED);
    }
    if (custApproveBox != null) {
      String pending = CustomerReceive.pendingSummary();
      custApproveBox.setVisibility(pending.isEmpty() ? View.GONE : View.VISIBLE);
      if (!pending.isEmpty() && custApproveText != null)
        custApproveText.setText("Customer wants to send: " + pending
            + "\nAccept to receive, Reject for no files.");
    }
  }
  Bitmap qrBitmap(String text) {
    boolean[][] m = QrCode.encode(text);
    int n = m.length, quiet = 4, scale = Math.max(4, 660 / (n + quiet * 2));
    int size = (n + quiet * 2) * scale;
    Bitmap bm = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
    Canvas cv = new Canvas(bm);
    cv.drawColor(Color.WHITE);
    Paint p = new Paint();
    p.setColor(Color.BLACK); p.setAntiAlias(false);
    for (int y = 0; y < n; y++) for (int x = 0; x < n; x++)
      if (m[y][x]) cv.drawRect((x + quiet) * scale, (y + quiet) * scale,
          (x + quiet + 1) * scale, (y + quiet + 1) * scale, p);
    return bm;
  }
  void refreshWifiDevices() {
    if (wifiDeviceList == null) return;
    java.util.List<WifiShare.Device> list = WifiShare.devices();
    // Keep the selection pointing at the freshest record for that device.
    if (wifiDevice != null) {
      WifiShare.Device fresh = null;
      for (WifiShare.Device d : list) if (d.key().equals(wifiDevice.key())) fresh = d;
      wifiDevice = fresh;
    }
    if (wifiDevice == null && list.size() == 1) wifiDevice = list.get(0);
    wifiDeviceList.removeAllViews();
    if (list.isEmpty()) {
      add(wifiDeviceList, tv("Searching… open Wi-Fi Share on the shop PC (same Wi-Fi). It will appear here automatically.", 14, MUTED, false), 8);
    }
    for (WifiShare.Device d : list) {
      final WifiShare.Device dev = d;
      boolean sel = wifiDevice != null && wifiDevice.key().equals(d.key());
      LinearLayout rowCard = new LinearLayout(this);
      rowCard.setOrientation(LinearLayout.HORIZONTAL);
      rowCard.setGravity(Gravity.CENTER_VERTICAL);
      rowCard.setBackground(rounded(sel ? PEACH : CREAM, 18, sel ? ORANGE : BORDER, 1));
      rowCard.setPadding(dp(16), dp(16), dp(16), dp(16));
      rowCard.setClickable(true); rowCard.setFocusable(true);
      int iconRes = "windows".equalsIgnoreCase(d.platform) || "pc".equalsIgnoreCase(d.platform)
          ? R.drawable.ic_computer : R.drawable.ic_phone;
      rowCard.addView(iconTile(iconRes, CARD, ORANGE, 44, 24));
      LinearLayout col = new LinearLayout(this);
      col.setOrientation(LinearLayout.VERTICAL);
      LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1);
      cp.leftMargin = dp(16);
      col.addView(tv(d.name, 16, INK, true));
      col.addView(tv((d.platform.isEmpty() ? "Device" : d.platform) + " · " + d.ip, 13, MUTED, false), lp(-1, -2, 2));
      rowCard.addView(col, cp);
      rowCard.addView(pill(sel ? "SELECTED" : "TAP TO SELECT", sel ? ORANGE : 0xFFF1F0EC,
          sel ? Color.WHITE : MUTED));
      rowCard.setOnClickListener(v -> { wifiDevice = dev; refreshWifiDevices(); refreshWifiSendCard(); });
      wifiDeviceList.addView(rowCard, lp(-1, -2, 10));
    }
    refreshWifiSendCard();
  }
  void refreshWifiSendCard() {
    if (wifiSelected == null) return;
    wifiSelected.setText(wifiDevice == null
        ? "No device selected yet — wait for the PC to appear above"
        : "Send to: " + wifiDevice.name + " (" + wifiDevice.ip + ")");
    if (wifiUris.isEmpty()) {
      wifiPicked.setText("No files chosen yet.");
    } else {
      StringBuilder sb = new StringBuilder();
      long total = 0;
      for (Uri u : wifiUris) {
        WifiShare.CursorInfo ci = WifiShare.queryUri(this, u);
        if (sb.length() > 0) sb.append("\n");
        sb.append("• ").append(ci.name);
        if (ci.size >= 0) { sb.append(" (").append(WifiShare.fmtSize(ci.size)).append(")"); total += ci.size; }
      }
      if (wifiUris.size() > 1) sb.append("\nTotal: ").append(WifiShare.fmtSize(total));
      wifiPicked.setText(sb.toString());
    }
    if (wifiSendBtn != null) {
      wifiSendBtn.setText(wifiSendJobs > 0
          ? "Add to Queue (" + wifiSendJobs + " sending/queued)" : "Send");
      wifiSendBtn.setEnabled(wifiDevice != null && !wifiUris.isEmpty());
    }
  }
  void startWifiSend() {
    if (wifiDevice == null) { toast("Wait for the PC to appear, then tap it"); return; }
    if (wifiUris.isEmpty()) { toast("Choose files first"); return; }
    wifiSendJobs++;
    final java.util.List<Uri> send = new ArrayList<>(wifiUris);
    wifiUris.clear();   // free the picker at once: more files can queue up
    refreshWifiSendCard();
    if (wifiBar != null) { wifiBar.setVisibility(View.VISIBLE); wifiBar.setProgress(0); }
    if (wifiStatus != null) wifiStatus.setText(wifiSendJobs > 1
        ? "Queued \u2014 will send automatically after the current transfer\u2026"
        : "Preparing\u2026");
    WifiShare.sendFiles(this, wifiDevice, send, new WifiShare.SendCallback() {
      public void onCode(String code) {
        h.post(() -> { if (wifiCode != null)
          wifiCode.setText("Direct transfer \u2014 the receiver auto-accepts, no code or confirmation needed."); });
      }
      public void onProgress(String text, int pct) {
        h.post(() -> {
          if (wifiStatus != null) {
            wifiStatus.setText(text);
            wifiStatus.setTextColor(text.contains("Complete") ? GREEN : MUTED);
          }
          if (wifiBar != null && pct >= 0) {
            wifiBar.setVisibility(View.VISIBLE); wifiBar.setProgress(pct);
          }
          if (wifiQueue != null) wifiQueue.setText(WifiShare.queueStatus());
        });
      }
      public void onDone(String summary) {
        h.post(() -> {
          wifiSendJobs = Math.max(0, wifiSendJobs - 1);
          boolean complete = summary.contains("Complete");
          if (wifiStatus != null) {
            wifiStatus.setText(summary);
            wifiStatus.setTextColor(complete ? GREEN : MUTED);
          }
          if (wifiBar != null && complete) {
            wifiBar.setVisibility(View.VISIBLE); wifiBar.setProgress(100, motionOn());
          }
          if (wifiQueue != null) wifiQueue.setText(WifiShare.queueStatus());
          toast(summary);
          refreshWifiSendCard();
        });
      }
      public void onError(String message) {
        h.post(() -> {
          wifiSendJobs = Math.max(0, wifiSendJobs - 1);
          if (wifiStatus != null) { wifiStatus.setText(message); wifiStatus.setTextColor(RED); }
          if (wifiQueue != null) wifiQueue.setText(WifiShare.queueStatus());
          toast(message);
          refreshWifiSendCard();
        });
      }
    });
  }

  // ================= Agent Log (Settings) =================
  String tailFile(File f, int maxLines, int maxChars) {
    if (!f.exists() || f.length() == 0) return "(empty / not created yet)";
    try {
      RandomAccessFile raf = new RandomAccessFile(f, "r");
      long len = raf.length(), from = Math.max(0, len - 262144);
      raf.seek(from);
      byte[] buf = new byte[(int) (len - from)];
      raf.readFully(buf); raf.close();
      String[] lines = new String(buf, "UTF-8").split("\n");
      StringBuilder sb = new StringBuilder();
      for (int i = Math.max(0, lines.length - maxLines); i < lines.length; i++) {
        if (sb.length() > 0) sb.append("\n");
        sb.append(lines[i]);
      }
      String out = sb.toString().trim();
      if (out.length() > maxChars) out = "…" + out.substring(out.length() - maxChars);
      return out.isEmpty() ? "(empty)" : out;
    } catch (Exception e) { return "(could not read: " + e.getMessage() + ")"; }
  }
  String agentLogText() {
    StringBuilder sb = new StringBuilder();
    sb.append("Android Agent Log\n");
    sb.append("Time: ").append(new java.util.Date().toString()).append("\n");
    sb.append("Phone bot switch: ").append(sp().getBoolean("wa_on", false) ? "ON" : "OFF").append("\n");
    sb.append("Auto coordination: ").append(sp().getBoolean("auto_coord", true) ? "ON" : "OFF")
        .append(" · PC online: ").append(sp().getBoolean("pc_online", false) ? "yes" : "no")
        .append(" · ").append(sp().getString("coord_state", "")).append("\n");
    JSONObject s = readWaStatus();
    if (s == null) sb.append("WhatsApp status: (no status file yet — bot never started)\n");
    else {
      sb.append("WhatsApp status: ").append(s.optString("state", "?"));
      if (!s.optString("number").isEmpty()) sb.append(" · +").append(s.optString("number"));
      sb.append("\n");
      if (!s.optString("error").isEmpty())
        sb.append("Error: ").append(s.optString("error")).append("\n");
      long upd = s.optLong("updatedAt", 0);
      if (upd > 0) sb.append("Status updated: ").append(new java.util.Date(upd).toString()).append("\n");
    }
    File dir = new File(getFilesDir(), "node-bridge");
    sb.append("\n--- bridge.log (Baileys / WhatsApp) ---\n");
    sb.append(tailFile(new File(dir, "bridge.log"), 120, 12000));
    sb.append("\n\n--- node-stdio.log (Node startup) ---\n");
    sb.append(tailFile(new File(dir, "node-stdio.log"), 60, 6000));
    return sb.toString();
  }

  // ================= Settings =================
  LinearLayout keyRow(EditText e) { // masked input + Paste + Show/Hide
    LinearLayout r = row();
    r.addView(e, new LinearLayout.LayoutParams(0, -2, 1));
    Button paste = smallBtn("Paste", CARD, ORANGE_DARK);
    LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-2, -2);
    plp.leftMargin = dp(8); r.addView(paste, plp);
    Button eye = smallBtn("Show", CARD, ORANGE_DARK);
    LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(-2, -2);
    elp.leftMargin = dp(8); r.addView(eye, elp);
    paste.setOnClickListener(v -> {
      ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
      if (cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0)
        e.setText(String.valueOf(cm.getPrimaryClip().getItemAt(0).coerceToText(this)));
      else toast("Clipboard is empty");
    });
    eye.setOnClickListener(v -> {
      boolean hidden = (e.getInputType() & InputType.TYPE_TEXT_VARIATION_PASSWORD) != 0;
      e.setInputType(InputType.TYPE_CLASS_TEXT | (hidden
          ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
          : InputType.TYPE_TEXT_VARIATION_PASSWORD));
      eye.setText(hidden ? "Hide" : "Show");
    });
    return r;
  }
  void settings() {
    header("Account", "Settings \u00b7 Printer, keys and app");
    Button lockBtn = outlineBtn("Lock App", INK, BORDER);
    add(content, lockBtn, 14);
    lockBtn.setOnClickListener(v -> {
      if (Api.secret(this, "pin") == null) toast("Set a PIN in Settings first");
      else { unlocked = false; pinGate(); }
    });
    sectionLabel("1 · PRINTER SETUP");
    add(content, batteryCard(), 10);
    sectionLabel("PRINTER");
    LinearLayout printer = card();
    cardTitle(printer, R.drawable.ic_printer, "WiFi Printer", PEACH, ORANGE);
    add(printer, tv("Printer IP — shown on the printer screen / network page, "
        + "for example 192.168.1.50.", 14, MUTED, false), 6);
    EditText ip = input("192.168.1.50", InputType.TYPE_CLASS_TEXT);
    ip.setText(sp().getString("printer_ip", ""));
    add(printer, ip, 14);
    Button saveIp = btn("Save Printer IP", ORANGE);
    add(printer, saveIp, 14);
    saveIp.setOnClickListener(v -> {
      sp().edit().putString("printer_ip", ip.getText().toString().trim()).apply();
      toast("Saved");
    });
    Button test = outlineBtn("Test Print", INK, BORDER);
    add(printer, test, 12);
    test.setOnClickListener(v -> {
      String t = ip.getText().toString().trim();
      if (t.isEmpty()) { toast("Enter the printer IP"); return; }
      toast("Checking…");
      new Thread(() -> {
        IppPrint.PrinterInfo pi = IppPrint.getPrinterAttributes(t);
        h.post(() -> toast(pi.ok
            ? "Printer: " + pi.makeModel + " · " + pi.stateText + " · PDF: " + (pi.supportsPdf ? "yes" : "no")
            : "Not reachable: " + pi.error));
      }).start();
    });
    Button disc = outlineBtn("Auto-Discover", INK, BORDER);
    add(printer, disc, 12);
    disc.setOnClickListener(v -> {
      toast("Searching 6s…");
      final boolean[] found = {false};
      IppPrint.discover(this, 6000, new IppPrint.DiscoveryCallback() {
        public void onFound(IppPrint.DiscoveredPrinter p) {
          found[0] = true;
          h.post(() -> { ip.setText(p.host); toast("Found: " + p.name + " " + p.host); });
        }
        public void onError(String e) { h.post(() -> toast(e)); }
        public void onFinished() {
          h.post(() -> { if (!found[0]) toast("No IPP printer found — enter the IP by hand"); });
        }
      });
    });
    add(content, printer, 10);
    // Auto-print card
    LinearLayout autoCard = card();
    cardTitle(autoCard, R.drawable.ic_printer, "Auto-Print", GREEN_BG, GREEN);
    CheckBox auto = new CheckBox(this);
    auto.setText("Auto-print approved orders to WiFi printer");
    auto.setTextSize(16); auto.setTextColor(INK); auto.setMinHeight(dp(48));
    auto.setButtonTintList(ColorStateList.valueOf(ORANGE));
    auto.setChecked(sp().getBoolean("auto_ipp", false));
    autoCard.addView(auto, lp(-1, -2, 10));
    auto.setOnCheckedChangeListener((v, c) -> sp().edit().putBoolean("auto_ipp", c).apply());
    add(autoCard, tv("If auto-print is ON here, keep the PC auto-print OFF, "
        + "otherwise orders print twice. Cash orders never auto-print.",
        13, ORANGE_DARK, false), 8);
    add(content, autoCard, 14);
    sectionLabel("2 · KEYS & AUTH");
    // Agent key card (re-enter if website rejected it)
    LinearLayout keyCard = card();
    cardTitle(keyCard, R.drawable.ic_key, "Agent Key", PEACH, ORANGE);
    add(keyCard, tv("If orders do not load or the log says “Website rejected the AGENT_KEY”, "
        + "paste the key again — only the value after AGENT_KEY= in the PC config.env. "
        + "It is checked with the website before saving.", 14, MUTED, false), 6);
    EditText agentKeyIn = input("AGENT_KEY value",
        InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
    add(keyCard, keyRow(agentKeyIn), 14);
    Button saveKey = btn("Check & Save Agent Key", ORANGE);
    add(keyCard, saveKey, 12);
    TextView keyMsg = tv("", 14, RED, true);
    keyMsg.setVisibility(View.GONE);
    add(keyCard, keyMsg, 10);
    saveKey.setOnClickListener(v -> {
      String k = Api.normalizeKey(agentKeyIn.getText().toString());
      saveKey.setEnabled(false); saveKey.setText("Checking…");
      new Thread(() -> {
        String err = Api.validateAgentKey(k);
        h.post(() -> {
          saveKey.setEnabled(true); saveKey.setText("Check & Save Agent Key");
          if (!err.isEmpty()) { keyMsg.setText(err); keyMsg.setTextColor(RED); keyMsg.setVisibility(View.VISIBLE); return; }
          Api.saveSecret(this, "agentkey", k);
          try { NodeBridge.writeConfig(this, k, Api.secret(this, "geminikey"), null); } catch (Exception e) {}
          keyMsg.setText("Agent key OK Saved. If the bot is ON, stop and start it once.");
          keyMsg.setTextColor(GREEN); keyMsg.setVisibility(View.VISIBLE);
        });
      }).start();
    });
    add(content, keyCard, 14);
    // Gemini key card
    LinearLayout gemCard = card();
    cardTitle(gemCard, R.drawable.ic_shield, "Gemini AI Key", PEACH, ORANGE);
    add(gemCard, tv("Optional — used for WhatsApp AI help and voice notes.", 14, MUTED, false), 6);
    EditText gem = input("Gemini API key (optional)",
        InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
    add(gemCard, keyRow(gem), 14);
    Button saveGem = outlineBtn("Save Gemini Key", INK, BORDER);
    add(gemCard, saveGem, 12);
    saveGem.setOnClickListener(v -> {
      if (gem.getText().length() > 8) {
        Api.saveSecret(this, "geminikey", gem.getText().toString().trim());
        toast("Saved");
      } else toast("Paste the Gemini key first");
    });
    add(content, gemCard, 14);
    sectionLabel("3 · LOGS & DEBUG");
    // Agent Log card: WhatsApp/Node/Baileys status + logs, copy/share for support
    LinearLayout logCard = card();
    logCard.setPadding(dp(16), dp(16), dp(16), dp(16));
    TextView logHead = tv("Agent Log  +", 15, INK, true);
    logCard.addView(logHead);
    LinearLayout logBody = new LinearLayout(this);
    logBody.setOrientation(LinearLayout.VERTICAL);
    logBody.setVisibility(View.GONE);
    logCard.addView(logBody);
    logHead.setOnClickListener(v -> {
      boolean open = logBody.getVisibility() != View.VISIBLE;
      logBody.setVisibility(open ? View.VISIBLE : View.GONE);
      logHead.setText(open ? "Agent Log  −" : "Agent Log  +");
    });
    final TextView logView = tv(agentLogText(), 12, 0xFF334155, false);
    logView.setTypeface(Typeface.MONOSPACE);
    logView.setTextIsSelectable(true);
    logView.setBackground(rounded(PEACH, 18, BORDER, 1));
    logView.setPadding(dp(16), dp(8), dp(16), dp(8));
    add(logBody, logView, 10);
    Button copyLog = btn("Copy Log", ORANGE);
    add(logBody, copyLog, 10);
    copyLog.setOnClickListener(v -> {
      ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
      cm.setPrimaryClip(ClipData.newPlainText("Android Agent Log", agentLogText()));
      toast("Log copied");
    });
    Button shareLog = outlineBtn("Share Log", INK, BORDER);
    add(logBody, shareLog, 8);
    shareLog.setOnClickListener(v -> {
      Intent i = new Intent(Intent.ACTION_SEND);
      i.setType("text/plain");
      i.putExtra(Intent.EXTRA_SUBJECT, "Android Agent Log");
      i.putExtra(Intent.EXTRA_TEXT, agentLogText());
      startActivity(Intent.createChooser(i, "Share Agent Log"));
    });
    Button refreshLog = outlineBtn("Refresh Log", INK, BORDER);
    add(logBody, refreshLog, 8);
    refreshLog.setOnClickListener(v -> logView.setText(agentLogText()));
    add(content, logCard, 14);
    // App update card (GitHub Releases)
    LinearLayout upd = card();
    cardTitle(upd, R.drawable.ic_update, "App Update", PEACH, ORANGE);
    String curVn = "";
    try { curVn = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) {}
    add(upd, tv("Current version: v" + curVn + ". Updates come from GitHub (dskmadargachi/android-agent). "
        + "Installing keeps your WhatsApp login and keys.", 14, MUTED, false), 6);
    Button checkUpd = btn("Check for Update", ORANGE);
    add(upd, checkUpd, 12);
    TextView updMsg = tv("", 14, MUTED, false);
    add(upd, updMsg, 10);
    checkUpd.setOnClickListener(v -> checkForUpdate(checkUpd, updMsg));
    add(content, upd, 14);
    // More card
    LinearLayout more = card();
    sectionLabel("4 · HARDWARE & APP");
    cardTitle(more, R.drawable.ic_settings, "Hardware & Reset", PEACH, ORANGE);
    Button usb = outlineBtn("USB Printer Check (OTG)", INK, BORDER);
    add(more, usb, 14);
    usb.setOnClickListener(v -> {
      UsbManager um = (UsbManager) getSystemService(USB_SERVICE);
      toast(um.getDeviceList().isEmpty() ? "No USB device"
          : "USB device: " + um.getDeviceList().size());
    });
    Button reset = outlineBtn("Reset App / Clear Session", RED, 0xFFFECACA);
    add(more, reset, 12);
    reset.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Reset?")
        .setMessage("This clears the saved keys and settings on this phone.")
        .setPositiveButton("Reset", (d, w) -> { try { NodeBridge.sendControl(this, "wa-off", null); } catch (Exception e) {} sp().edit().clear().commit(); setup(); })
        .setNegativeButton("Cancel", null).show());
    add(content, more, 14);
    String vn = "";
    try { vn = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) {}
    TextView ver = tv("Android Agent v" + vn + " · Digital Seva Kendra\nPC primary, phone bot default OFF.",
        13, WHITE85, false);
    ver.setGravity(Gravity.CENTER);
    add(content, ver, 20);
  }

  // ================= GitHub update =================
  int[] verParts(String v) {
    String[] a = v.replaceAll("[^0-9.]", "").split("\\.");
    int[] r = new int[Math.max(3, a.length)];
    for (int i = 0; i < a.length; i++) try { r[i] = Integer.parseInt(a[i]); } catch (Exception e) {}
    return r;
  }
  boolean newer(String latest, String cur) {
    int[] a = verParts(latest), b = verParts(cur);
    for (int i = 0; i < Math.max(a.length, b.length); i++) {
      int x = i < a.length ? a[i] : 0, y = i < b.length ? b[i] : 0;
      if (x != y) return x > y;
    }
    return false;
  }
  void checkForUpdate(Button btn, TextView msg) {
    btn.setEnabled(false); btn.setText("Checking…"); msg.setText("Checking GitHub for the latest version…");
    new Thread(() -> {
      try {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(
          "https://api.github.com/repos/dskmadargachi/android-agent/releases/latest").openConnection();
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("User-Agent", "AndroidAgent");
        c.setConnectTimeout(15000); c.setReadTimeout(15000);
        if (c.getResponseCode() != 200) throw new Exception("GitHub HTTP " + c.getResponseCode());
        StringBuilder sb = new StringBuilder(); byte[] buf = new byte[8192]; int n;
        InputStream in = c.getInputStream();
        while ((n = in.read(buf)) > 0) sb.append(new String(buf, 0, n, "UTF-8"));
        JSONObject rel = new JSONObject(sb.toString());
        String tag = rel.optString("tag_name", "");
        String cur = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        if (!newer(tag, cur)) {
          h.post(() -> { btn.setEnabled(true); btn.setText("Check for Update");
            msg.setText("You are on the latest version (v" + cur + ")."); });
          return;
        }
        String url = ""; JSONArray assets = rel.optJSONArray("assets");
        if (assets != null) for (int i = 0; i < assets.length(); i++) {
          JSONObject a = assets.getJSONObject(i);
          if (a.optString("name", "").endsWith(".apk")) { url = a.optString("browser_download_url", ""); break; }
        }
        if (url.isEmpty()) throw new Exception("No APK in release " + tag);
        final String dl = url;
        h.post(() -> new AlertDialog.Builder(this).setTitle("Update available: " + tag)
          .setMessage("Download and install " + tag + "? Your WhatsApp login and keys stay.")
          .setPositiveButton("Download & Install", (d, w) -> downloadUpdate(dl, btn, msg))
          .setNegativeButton("Later", null).show());
        h.post(() -> { btn.setEnabled(true); btn.setText("Check for Update"); msg.setText("Update available: " + tag); });
      } catch (Exception e) {
        h.post(() -> { btn.setEnabled(true); btn.setText("Check for Update");
          msg.setText("Update check failed: " + e.getMessage()); });
      }
    }).start();
  }
  void downloadUpdate(String url, Button btn, TextView msg) {
    btn.setEnabled(false); btn.setText("Downloading…"); msg.setText("Downloading update…");
    new Thread(() -> {
      try {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        c.setInstanceFollowRedirects(true); c.setConnectTimeout(20000); c.setReadTimeout(60000);
        File out = new File(getCacheDir(), "update.apk");
        InputStream in = c.getInputStream(); FileOutputStream fos = new FileOutputStream(out);
        byte[] buf = new byte[65536]; int n; long total = 0;
        while ((n = in.read(buf)) > 0) { fos.write(buf, 0, n); total += n; }
        fos.close(); in.close();
        if (total < 1000000) throw new Exception("Download too small");
        h.post(() -> {
          btn.setEnabled(true); btn.setText("Check for Update"); msg.setText("Downloaded. Opening installer…");
          Intent i = new Intent(Intent.ACTION_VIEW);
          i.setDataAndType(Uri.parse("content://com.therajesh.agent.update/update.apk"),
              "application/vnd.android.package-archive");
          i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
          try { startActivity(i); } catch (Exception e) { toast("Allow install from this app, then try again"); }
        });
      } catch (Exception e) {
        h.post(() -> { btn.setEnabled(true); btn.setText("Check for Update");
          msg.setText("Download failed: " + e.getMessage()); });
      }
    }).start();
  }
}
