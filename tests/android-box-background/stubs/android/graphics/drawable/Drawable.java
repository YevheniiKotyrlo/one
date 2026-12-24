package android.graphics.drawable;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Outline;
import android.graphics.Rect;

public abstract class Drawable {
  public int invalidated;
  private final Rect bounds = new Rect(0, 0, 0, 0);

  public final Rect getBounds() { return bounds; }
  public void setBounds(Rect rect) { setBounds(rect.left, rect.top, rect.right, rect.bottom); }

  public void setBounds(int left, int top, int right, int bottom) {
    if (bounds.left == left && bounds.top == top && bounds.right == right && bounds.bottom == bottom) return;
    bounds.set(left, top, right, bottom);
    onBoundsChange(bounds);
  }

  public void invalidateSelf() { invalidated++; }
  protected void onBoundsChange(Rect bounds) {}
  public void getOutline(Outline outline) {}
  public abstract void draw(Canvas canvas);
  public abstract void setAlpha(int alpha);
  public abstract void setColorFilter(ColorFilter filter);
  public abstract int getOpacity();
}
