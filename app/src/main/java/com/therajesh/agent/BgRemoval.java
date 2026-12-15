package com.therajesh.agent;
import android.content.Context; import android.graphics.*;
import org.tensorflow.lite.Interpreter;
import java.io.*; import java.nio.*; import java.nio.channels.FileChannel;
/** On-device background removal: MediaPipe selfie segmentation TFLite (256x256). */
public class BgRemoval {
  private static Interpreter interp;
  public static float lastFocalX=0.5f,lastFocalY=0.42f;
  public static synchronized Bitmap remove(Context ctx, Bitmap src) throws Exception {
    if (interp == null) {
      android.content.res.AssetFileDescriptor fd = ctx.getAssets().openFd("selfie_segmenter.tflite");
      FileInputStream in = new FileInputStream(fd.getFileDescriptor());
      MappedByteBuffer buf = in.getChannel().map(FileChannel.MapMode.READ_ONLY, fd.getStartOffset(), fd.getDeclaredLength());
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
    interp.run(input, out);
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
