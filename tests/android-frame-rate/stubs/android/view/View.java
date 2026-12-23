package android.view;

import android.content.Context;
import android.os.Build;

// a view alone in its window, which attaches and draws it
public class View {
  public static final float REQUESTED_FRAME_RATE_CATEGORY_DEFAULT = Float.NaN;
  public static final float REQUESTED_FRAME_RATE_CATEGORY_HIGH = -4;

  private int width, height;
  private boolean dirty;
  private float requestedFrameRate = REQUESTED_FRAME_RATE_CATEGORY_DEFAULT;

  public View(Context context) {}
  public final int getWidth() { return width; }
  public final int getHeight() { return height; }
  public boolean isHardwareAccelerated() { return true; }
  public void invalidate() { dirty = true; }
  protected void onAttachedToWindow() {}
  protected void onLayout(boolean changed, int left, int top, int right, int bottom) {}

  public void setRequestedFrameRate(float rate) {
    if (Build.VERSION.SDK_INT < 35) throw new NoSuchMethodError("View.setRequestedFrameRate");
    requestedFrameRate = rate;
  }

  public final void attach(int nextWidth, int nextHeight) {
    onAttachedToWindow();
    width = nextWidth;
    height = nextHeight;
    onLayout(true, 0, 0, width, height);
  }

  // the rate the view votes for as the window draws it
  public final float traverse() {
    if (!dirty) throw new AssertionError("the window has nothing to draw");
    dirty = false;
    return requestedFrameRate;
  }
}
