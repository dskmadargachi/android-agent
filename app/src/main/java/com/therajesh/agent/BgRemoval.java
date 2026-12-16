package com.therajesh.agent;
import android.content.Context; import android.graphics.*;
import org.tensorflow.lite.Interpreter;
import java.io.*; import java.nio.*;
/** On-device background removal: MediaPipe selfie segmentation TFLite (256x256). */
public class BgRemoval {
  private static Interpreter interp;
  public static float lastFocalX=0.5f,lastFocalY=0.42f; public static float lastCoverage=-1f;
  public static synchronized Bitmap remove(Context ctx, Bitmap src) throws Exception {
    if (interp == null) {
      // Asset is deflate-compressed in the APK, so openFd() throws
      // "cannot be opened as a file descriptor" on the phone (silent
      // fallback = background never removed). Read the bytes instead.
      InputStream in = ctx.getAssets().open("selfie_segmenter.tflite");
      ByteArrayOutputStream bos = new ByteArrayOutputStream(); byte[] chunk = new byte[65536]; int n;
      while ((n = in.read(chunk)) > 0) bos.write(chunk, 0, n); in.close();
      ByteBuffer buf = ByteBuffer.allocateDirect(bos.size()); buf.order(ByteOrder.nativeOrder());
      buf.put(bos.toByteArray()); buf.rewind();
      Interpreter.Options o = new Interpreter.Options(); o.setNumThreads(4);
      interp = new Interpreter(buf, o);
    }
    int[] is = interp.getInputTensor(0).shape(); // [1,256,256,3]
    int ih = is[1], iw = is[2];
    Bitmap small = Bitmap.createScaledBitmap(src, iw, ih, true);
    ByteBuffer input = ByteBuffer.allocateDirect(4 * iw * ih * 3); input.order(ByteOrder.nativeOrder());
    int[] px = new int[iw * ih]; small.getPixels(px, 0, iw, 0, 0, iw, ih);
    for (int p : px) { input.putFloat(Color.red(p) / 255f); input.putFloat(Color.green(p) / 255f); input.putFloat(Color.blue(p) / 255f); }
    int[] os = interp.getOutputTensor(0).shape(); // [1,256,256,1]
    int oh = os[1], ow = os[2];
    float[][][][] out = new float[1][oh][ow][1];
    input.rewind(); interp.run(input, out);
    // mask at output res -> scale to src, feather alpha
    Bitmap maskSmall = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888);
    int[] mp = new int[ow * oh];
    for (int y = 0; y < oh; y++) for (int x = 0; x < ow; x++) {
      float v = out[0][y][x][0];
      float a = v < 0.35f ? 0f : v > 0.65f ? 1f : (v - 0.35f) / 0.30f;
      mp[y * ow + x] = Color.argb((int) (a * 255), 255, 255, 255);
    }
    maskSmall.setPixels(mp, 0, ow, 0, 0, ow, oh);
    int minX=ow,maxX=-1,minY=oh,maxY=-1;
    for(int y=0;y<oh;y++)for(int x=0;x<ow;x++)if(out[0][y][x][0]>0.5f){if(x<minX)minX=x;if(x>maxX)maxX=x;if(y<minY)minY=y;if(y>maxY)maxY=y;}
    int fg=0; for(int y=0;y<oh;y++)for(int x=0;x<ow;x++)if(out[0][y][x][0]>0.5f)fg++;
    lastCoverage=(float)fg/(ow*oh);
    if(lastCoverage<0.02f||lastCoverage>0.97f) throw new Exception("segmentation mask implausible coverage="+lastCoverage);
    if(maxX>minX&&maxY>minY){lastFocalX=(minX+maxX)/2f/ow;lastFocalY=(minY+Math.min(maxY-minY,(maxX-minX)*1.3f)*0.38f)/oh;}
    Bitmap mask = Bitmap.createScaledBitmap(maskSmall, src.getWidth(), src.getHeight(), true);
    Bitmap result = Bitmap.createBitmap(src.getWidth(), src.getHeight(), Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(result);
    c.drawBitmap(src, 0, 0, null);
    Paint p = new Paint(); p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
    c.drawBitmap(mask, 0, 0, p);
    return result;
  }
}
