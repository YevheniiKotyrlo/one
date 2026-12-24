package android.graphics;

public class Paint {
  public static final int ANTI_ALIAS_FLAG = 1;
  public enum Style { FILL, STROKE }
  public enum Cap { BUTT, ROUND }

  Style style = Style.FILL;
  float strokeWidth;
  private int color = Color.BLACK;

  public Paint() {}
  public Paint(int flags) {}
  public void setAntiAlias(boolean on) {}
  public void setColor(int color) { this.color = color; }
  public int getColor() { return color; }
  public void setAlpha(int alpha) { color = alpha << 24 | color & 0xffffff; }
  public void setStyle(Style style) { this.style = style; }
  public void setStrokeWidth(float width) { strokeWidth = width; }
  public float getStrokeWidth() { return strokeWidth; }
  public void setStrokeCap(Cap cap) {}
  public PathEffect setPathEffect(PathEffect effect) { return effect; }
  public MaskFilter setMaskFilter(MaskFilter filter) { return filter; }
  public ColorFilter setColorFilter(ColorFilter filter) { return filter; }
  public Shader setShader(Shader shader) { return shader; }
  public void setFilterBitmap(boolean filter) {}
}
