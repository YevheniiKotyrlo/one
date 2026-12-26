package android.graphics;

public final class Bitmap {
  public enum Config { ARGB_8888 }
  public static final int DENSITY_NONE = 0;

  private final int width, height;
  private boolean recycled;

  Bitmap(int width, int height) {
    this.width = width;
    this.height = height;
  }

  public static Bitmap createBitmap(int width, int height, Config config) { return new Bitmap(width, height); }

  public int getWidth() { return width; }
  public int getHeight() { return height; }
  public int getAllocationByteCount() { return 4 * width * height; }
  public void setDensity(int density) {}
  public void prepareToDraw() {}

  public void recycle() { recycled = true; }
  public boolean isRecycled() { return recycled; }

  @Override public String toString() { return width + "x" + height; }
}
