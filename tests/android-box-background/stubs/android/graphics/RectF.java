package android.graphics;

public final class RectF {
  public float left, top, right, bottom;

  public RectF() {}
  public RectF(float left, float top, float right, float bottom) { set(left, top, right, bottom); }
  public RectF(Rect rect) { set(rect); }
  public RectF(RectF rect) { set(rect.left, rect.top, rect.right, rect.bottom); }

  public void set(float left, float top, float right, float bottom) {
    this.left = left;
    this.top = top;
    this.right = right;
    this.bottom = bottom;
  }

  public void set(Rect rect) { set(rect.left, rect.top, rect.right, rect.bottom); }
  public void setEmpty() { set(0, 0, 0, 0); }
  public boolean isEmpty() { return left >= right || top >= bottom; }
  public float width() { return right - left; }
  public float height() { return bottom - top; }
  public void inset(float x, float y) { set(left + x, top + y, right - x, bottom - y); }
  public void offset(float x, float y) { set(left + x, top + y, right + x, bottom + y); }
}
