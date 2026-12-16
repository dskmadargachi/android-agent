package com.therajesh.agent;
import android.content.Context; import android.content.SharedPreferences; import android.util.Base64;
import java.io.*; import java.net.*; import java.security.KeyStore; import javax.crypto.*; import javax.crypto.spec.GCMParameterSpec;
import android.security.keystore.*;
public class Api {
  public static final String SITE="https://rajeshshop.in";
  public static final String BASE=SITE+"/api/";
  // v2.21 domain move: therajesh.shop -> rajeshshop.in. Stored settings
  // (SharedPreferences / node-bridge config.json) from older versions may
  // still carry the old domain; migrate only that substring so the saved
  // login, PIN, Agent Key and Gemini key stay exactly as they are.
  public static String migrateText(String s){
    if(s==null)return null;
    return s.replace("www.therajesh.shop","rajeshshop.in")
            .replace("therajesh.shop","rajeshshop.in")
            .replace("WWW.THERAJESH.SHOP","RAJESHSHOP.IN")
            .replace("THERAJESH.SHOP","RAJESHSHOP.IN");
  }
  public static void migrateSiteSettings(Context c){
    try{
      SharedPreferences p=sp(c);
      SharedPreferences.Editor ed=null;
      for(java.util.Map.Entry<String,?> e:p.getAll().entrySet()){
        Object v=e.getValue();
        if(v instanceof String){
          String m=migrateText((String)v);
          if(!m.equals(v)){ if(ed==null)ed=p.edit(); ed.putString(e.getKey(),m); }
        }else if(v instanceof java.util.Set){
          java.util.Set<String> out=new java.util.HashSet<String>(); boolean changed=false;
          for(Object o:(java.util.Set<?>)v){ String m=migrateText(String.valueOf(o));
            if(!m.equals(o))changed=true; out.add(m); }
          if(changed){ if(ed==null)ed=p.edit(); ed.putStringSet(e.getKey(),out); }
        }
      }
      if(ed!=null)ed.commit();
    }catch(Exception ignored){}
  }
  static SharedPreferences sp(Context c){return c.getSharedPreferences("agent",Context.MODE_PRIVATE);}
  private static SecretKey key()throws Exception{
    KeyStore ks=KeyStore.getInstance("AndroidKeyStore"); ks.load(null);
    if(ks.containsAlias("rajesh")) return ((KeyStore.SecretKeyEntry)ks.getEntry("rajesh",null)).getSecretKey();
    KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
    g.init(new KeyGenParameterSpec.Builder("rajesh",KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
      .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
    return g.generateKey();
  }
  public static void saveSecret(Context c,String name,String val){
    try{ Cipher ci=Cipher.getInstance("AES/GCM/NoPadding"); ci.init(Cipher.ENCRYPT_MODE,key());
      sp(c).edit().putString(name,Base64.encodeToString(ci.getIV(),0)+":"+Base64.encodeToString(ci.doFinal(val.getBytes("UTF-8")),0 )).commit();
    }catch(Exception e){}
  }
  public static String secret(Context c,String name){
    try{ String s=sp(c).getString(name,null); if(s==null)return null; String[]p=s.split(":");
      Cipher ci=Cipher.getInstance("AES/GCM/NoPadding");
      ci.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(p[0],0)));
      return new String(ci.doFinal(Base64.decode(p[1],0)),"UTF-8");
    }catch(Exception e){return null;}
  }
  public static String normalizeKey(String k){
    if(k==null)return "";
    String s=k.trim();
    if(s.toUpperCase().startsWith("AGENT_KEY")){int i=s.indexOf('='); if(i>=0)s=s.substring(i+1).trim();}
    s=s.replaceAll("^[\"']|[\"']$","").replaceAll("\\s+","");
    return s;
  }
  // Returns "" if key accepted, else clear owner-facing error.
  public static String validateAgentKey(String candidate){
    String k=normalizeKey(candidate);
    if(k.length()<8)return "Paste the AGENT_KEY correctly (only the value after AGENT_KEY= in config.env).";
    try{
      HttpURLConnection h=(HttpURLConnection)new URL(BASE+"admin/orders").openConnection();
      h.setRequestMethod("GET");h.setConnectTimeout(15000);h.setReadTimeout(20000);
      h.setRequestProperty("x-agent-key",k);
      int code=h.getResponseCode();
      if(code>=200&&code<300)return "";
      if(code==401||code==403)return "AGENT_KEY is WRONG - website rejected it. On the PC open config.env and copy only the value after AGENT_KEY= (not the whole line), then paste again.";
      return "Website check failed (HTTP "+code+"). Check internet and try again.";
    }catch(Exception e){return "Could not reach rajeshshop.in to check the key ("+e.getMessage()+"). Check internet and try again.";}
  }
  public static byte[] req(Context c,String method,String path)throws Exception{
    HttpURLConnection h=(HttpURLConnection)new URL(BASE+path).openConnection();
    h.setRequestMethod(method); h.setConnectTimeout(15000); h.setReadTimeout(30000);
    String k=normalizeKey(secret(c,"agentkey")); if(!k.isEmpty())h.setRequestProperty("x-agent-key",k);
    if(method.equals("POST")){h.setDoOutput(true);h.getOutputStream().write("{}".getBytes());}
    int code=h.getResponseCode(); InputStream in=code<400?h.getInputStream():h.getErrorStream();
    ByteArrayOutputStream b=new ByteArrayOutputStream(); byte[]buf=new byte[16384];int n;
    if(in!=null)while((n=in.read(buf))>0)b.write(buf,0,n);
    if(code>=400)throw new Exception("HTTP "+code+" "+new String(b.toByteArray(),"UTF-8"));
    return b.toByteArray();
  }
  public static String get(Context c,String p)throws Exception{return new String(req(c,"GET",p),"UTF-8");}
  public static String post(Context c,String p)throws Exception{return new String(req(c,"POST",p),"UTF-8");}
  public static String postJson(Context c,String path,String json)throws Exception{
    HttpURLConnection h=(HttpURLConnection)new URL(BASE+path).openConnection();
    h.setRequestMethod("POST");h.setConnectTimeout(15000);h.setReadTimeout(30000);h.setDoOutput(true);
    String k=normalizeKey(secret(c,"agentkey"));if(!k.isEmpty())h.setRequestProperty("x-agent-key",k);
    h.setRequestProperty("content-type","application/json");
    h.getOutputStream().write(json.getBytes("UTF-8"));
    int code=h.getResponseCode();InputStream in=code<400?h.getInputStream():h.getErrorStream();
    ByteArrayOutputStream b=new ByteArrayOutputStream();byte[]buf=new byte[16384];int n;
    if(in!=null)while((n=in.read(buf))>0)b.write(buf,0,n);
    if(code>=400)throw new Exception("HTTP "+code+" "+new String(b.toByteArray(),"UTF-8"));
    return new String(b.toByteArray(),"UTF-8");}
}
