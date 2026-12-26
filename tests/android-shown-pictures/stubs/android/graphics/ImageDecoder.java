package android.graphics;

import android.graphics.drawable.Drawable;
import android.os.Looper;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Semaphore;

/** Decodes a picture written as its size, `400x300`, and one with frames as `400x300 frames`. Takes nothing else. */
public final class ImageDecoder {
  public static final class DecodeException extends IOException {
    private static final long serialVersionUID = 1;
    DecodeException() { super("no picture android reads"); }
  }

  public static final class Source {
    private final String text;
    private Source(String text) { this.text = text; }
  }

  public static final class Size {
    private final int width, height;

    private Size(int width, int height) {
      this.width = width;
      this.height = height;
    }

    public int getWidth() { return width; }
    public int getHeight() { return height; }
  }

  public static final class ImageInfo {
    private final Size size;
    private final boolean animated;

    private ImageInfo(Size size, boolean animated) {
      this.size = size;
      this.animated = animated;
    }

    public Size getSize() { return size; }
    public boolean isAnimated() { return animated; }
  }

  public interface OnHeaderDecodedListener {
    void onHeaderDecoded(ImageDecoder decoder, ImageInfo info, Source source);
  }

  /** The size of each decode, in the order they ended. */
  public static final List<String> decodes = Collections.synchronizedList(new ArrayList<>());
  /** Holds each decode's pixels back until the check lets it go on. */
  public static volatile Semaphore gate;

  private Size target;

  private ImageDecoder() {}

  public static Source createSource(ByteBuffer bytes) {
    return new Source(StandardCharsets.UTF_8.decode(bytes.duplicate()).toString());
  }

  public void setTargetSize(int width, int height) { target = new Size(width, height); }

  public static Bitmap decodeBitmap(Source source, OnHeaderDecodedListener listener) throws IOException {
    if (Looper.isMain()) throw new AssertionError("a picture is decoded on the main thread");
    String[] parts = source.text.split("[x ]");
    if (!source.text.matches("\\d+x\\d+( frames)?")) throw new DecodeException();
    ImageDecoder decoder = new ImageDecoder();
    decoder.target = new Size(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]));
    listener.onHeaderDecoded(decoder, new ImageInfo(decoder.target, parts.length == 3), source);
    if (gate != null) gate.acquireUninterruptibly();
    Bitmap bitmap = new Bitmap(decoder.target.width, decoder.target.height);
    decodes.add(bitmap.toString());
    return bitmap;
  }

  public static Drawable decodeDrawable(Source source, OnHeaderDecodedListener listener) throws IOException {
    decodeBitmap(source, listener);
    return new Drawable();
  }
}
