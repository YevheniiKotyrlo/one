package android.graphics;

import java.io.InputStream;

public final class BitmapFactory {
  public static final class Options {
    public boolean inJustDecodeBounds;
    public int outWidth, outHeight;
  }

  private BitmapFactory() {}

  public static Bitmap decodeStream(InputStream input, Object padding, Options options) { return null; }
}
