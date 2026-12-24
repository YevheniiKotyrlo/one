package android.graphics;

public final class Color {
  public static final int TRANSPARENT = 0;
  public static final int BLACK = 0xff000000;

  private Color() {}

  public static int alpha(int color) { return color >>> 24; }

  public static int argb(float alpha, float red, float green, float blue) {
    return Math.round(alpha * 255) << 24 | Math.round(red * 255) << 16 | Math.round(green * 255) << 8 | Math.round(blue * 255);
  }

  // puts a color over a premultiplied pixel
  public static void over(double[] pixel, int color) {
    double alpha = alpha(color) / 255.0;
    for (int channel = 0; channel < 3; channel++)
      pixel[channel] = (color >> 16 - channel * 8 & 255) / 255.0 * alpha + pixel[channel] * (1 - alpha);
    pixel[3] = alpha + pixel[3] * (1 - alpha);
  }
}
