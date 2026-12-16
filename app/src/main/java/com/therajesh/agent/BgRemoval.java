package com.therajesh.agent;
import android.content.Context; import android.graphics.*;
import org.tensorflow.lite.Interpreter;
import java.io.*; import java.nio.*; import java.util.*;
/** On-device background removal: U2NetP TFLite (320x320, standard ops only).
 *  Replaces MediaPipe selfie_segmenter, whose Convolution2DTransposeBias
 *  custom op is not in plain TensorFlow Lite (select-TF-ops/Flex does not
 *  provide MediaPipe custom ops either), so it failed on the phone with
 *  "Encountered unresolved custom op: Convolution2DTransposeBias". */
public class BgRemoval {
  private static Interpreter interp;
  public static float lastFocalX=0.5f,lastFocalY=0.42f; public static float lastCoverage=-1f; public static float[] lastBBox=null;
  public static synchronized Bitmap remove(Context ctx, Bitmap src) throws Exception {
    if (interp == null) {
      // Asset is deflate-compressed in the APK, so openFd() throws on the
      // phone. Read the bytes instead.
      InputStream in = ctx.getAssets().open("u2netp.tflite");
      ByteArrayOutputStream bos = new ByteArrayOutputStream(); byte[] chunk = new byte[65536]; int n;
      while ((n = in.read(chunk)) > 0) bos.write(chunk, 0, n); in.close();
      ByteBuffer buf = ByteBuffer.allocateDirect(bos.size()); buf.order(ByteOrder.nativeOrder());
      buf.put(bos.toByteArray()); buf.rewind();
      Interpreter.Options o = new Interpreter.Options(); o.setNumThreads(4);
      interp = new Interpreter(buf, o);
    }
    int[] is = interp.getInputTensor(0).shape(); // [1,320,320,3]
    int ih = is[1], iw = is[2];
    Bitmap small = Bitmap.createScaledBitmap(src, iw, ih, true);
    ByteBuffer input = ByteBuffer.allocateDirect(4 * iw * ih * 3); input.order(ByteOrder.nativeOrder());
    int[] px = new int[iw * ih]; small.getPixels(px, 0, iw, 0, 0, iw, ih);
    // U2Net/rembg preprocessing: /255 then ImageNet mean/std.
    float[] mean={0.485f,0.456f,0.406f}, std={0.229f,0.224f,0.225f};
    for (int p : px) {
      input.putFloat((Color.red(p)/255f-mean[0])/std[0]);
      input.putFloat((Color.green(p)/255f-mean[1])/std[1]);
      input.putFloat((Color.blue(p)/255f-mean[2])/std[2]);
    }
    // Model has 7 outputs (fused + 6 side maps); fused map is "...:0".
    int outCount = interp.getOutputTensorCount();
    int pick = 0;
    for (int i=0;i<outCount;i++) if (interp.getOutputTensor(i).name().endsWith(":0")) { pick=i; break; }
    int[] os = interp.getOutputTensor(pick).shape(); // [1,320,320,1]
    int oh = os[1], ow = os[2];
    Map<Integer,Object> outputs = new HashMap<>();
    float[][][][][] all = new float[outCount][][][][];
    for (int i=0;i<outCount;i++) { int[] s=interp.getOutputTensor(i).shape(); all[i]=new float[1][s[1]][s[2]][1]; outputs.put(i, all[i]); }
    input.rewind(); interp.runForMultipleInputsOutputs(new Object[]{input}, outputs);
    float[][][][] out = all[pick];
    float mn=Float.MAX_VALUE, mx=-Float.MAX_VALUE;
    for(int y=0;y<oh;y++)for(int x=0;x<ow;x++){float v=out[0][y][x][0]; if(v<mn)mn=v; if(v>mx)mx=v;}
    float range = Math.max(1e-6f, mx-mn);
    // mask at output res -> scale to src, feather alpha
    Bitmap maskSmall = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888);
    int[] mp = new int[ow * oh];
    int minX=ow,maxX=-1,minY=oh,maxY=-1,fg=0;
    for (int y = 0; y < oh; y++) for (int x = 0; x < ow; x++) {
      float v = (out[0][y][x][0]-mn)/range; // rembg-style min-max normalize
      float a = v < 0.05f ? 0f : v > 0.95f ? 1f : (v - 0.05f) / 0.90f;
      mp[y * ow + x] = Color.argb((int) (a * 255), 255, 255, 255);
      if(v>0.5f){fg++; if(x<minX)minX=x; if(x>maxX)maxX=x; if(y<minY)minY=y; if(y>maxY)maxY=y;}
    }
    maskSmall.setPixels(mp, 0, ow, 0, 0, ow, oh);
    lastCoverage=(float)fg/(ow*oh);
    if(lastCoverage<0.02f||lastCoverage>0.97f) throw new Exception("segmentation mask implausible coverage="+lastCoverage);
    if(maxX>minX&&maxY>minY){lastBBox=new float[]{(float)minX/ow,(float)minY/oh,(float)maxX/ow,(float)maxY/oh};lastFocalX=(minX+maxX)/2f/ow;lastFocalY=(minY+Math.min(maxY-minY,(maxX-minX)*1.3f)*0.38f)/oh;}
    Bitmap mask = Bitmap.createScaledBitmap(maskSmall, src.getWidth(), src.getHeight(), true);
    Bitmap result = Bitmap.createBitmap(src.getWidth(), src.getHeight(), Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(result);
    c.drawBitmap(src, 0, 0, null);
    Paint p = new Paint(); p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
    c.drawBitmap(mask, 0, 0, p);
    return result;
  }
}
