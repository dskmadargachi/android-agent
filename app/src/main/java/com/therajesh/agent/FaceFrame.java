package com.therajesh.agent;
import android.graphics.*;
import android.media.FaceDetector;
/** Auto passport framing: detect face (built-in FaceDetector), crop so head
 *  is centred, space above head, shoulders/upper chest visible.
 *  Fallback: person-mask bbox from BgRemoval. Returns crop rect in source px
 *  {left,top,width,height} or null. */
public class FaceFrame {
  public static String lastInfo="";
  public static float[] cropRect(Bitmap src, String sizeKey){
    int[] p=PassportSheet.photoSize(sizeKey); float aspect=(float)p[0]/p[1];
    float[] r=fromFace(src,aspect);
    if(r!=null){lastInfo="face";return r;}
    r=fromMask(src,aspect);
    if(r!=null){lastInfo="mask";return r;}
    lastInfo="none"; return null;
  }
  static float[] frame(float cx,float headTop,float headH,float aspect){
    // head height = 56% of photo height, head top at 9% from top (space above)
    float ch=headH/0.56f, cw=ch*aspect;
    return new float[]{cx-cw/2f, headTop-0.09f*ch, cw, ch};
  }
  static float[] fromFace(Bitmap src,float aspect){
    try{
      int w=src.getWidth(),h=src.getHeight();
      float sc=Math.min(1f,640f/Math.max(w,h));
      int sw=Math.max(2,Math.round(w*sc)); if(sw%2==1)sw--;
      int sh=Math.max(2,Math.round(h*sc));
      Bitmap small=Bitmap.createScaledBitmap(src,sw,sh,true);
      Bitmap rgb=small.copy(Bitmap.Config.RGB_565,false);
      FaceDetector fd=new FaceDetector(sw,sh,3);
      FaceDetector.Face[] faces=new FaceDetector.Face[3];
      int n=fd.findFaces(rgb,faces);
      FaceDetector.Face best=null;
      for(int i=0;i<n;i++) if(faces[i]!=null&&faces[i].confidence()>0.35f&&(best==null||faces[i].eyesDistance()>best.eyesDistance()))best=faces[i];
      if(best==null)return null;
      PointF mid=new PointF(); best.getMidPoint(mid);
      float eye=best.eyesDistance()/sc; // source px
      float cx=mid.x/sc, eyeY=mid.y/sc;
      float headH=eye*3.4f;            // pupil distance -> head height
      float headTop=eyeY-headH*0.42f;  // eyes ~42% down from crown
      if(headH<src.getHeight()*0.08f||headH>src.getHeight()*1.2f)return null;
      return frame(cx,headTop,headH,aspect);
    }catch(Throwable e){return null;}
  }
  static float[] fromMask(Bitmap src,float aspect){
    float[] b=BgRemoval.lastBBox; // {minX,minY,maxX,maxY} fractions
    if(b==null)return null;
    float bw=(b[2]-b[0])*src.getWidth(), bh=(b[3]-b[1])*src.getHeight();
    if(bw<20||bh<20)return null;
    float cx=(b[0]+b[2])/2f*src.getWidth();
    float headTop=b[1]*src.getHeight();
    // Shoulder/person width -> head height approx; also cap by person height
    float headH=Math.min(bw*0.62f,bh*0.55f);
    return frame(cx,headTop,headH,aspect);
  }
}
