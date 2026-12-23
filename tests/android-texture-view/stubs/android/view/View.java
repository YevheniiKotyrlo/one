package android.view;

import android.content.Context;
import android.os.Build;

// a view alone in its window. attach, detach, layout, traverse, stop and show are the window's
public class View {
  public static final int VISIBLE = 0, INVISIBLE = 4, GONE = 8;
  public static final float REQUESTED_FRAME_RATE_CATEGORY_DEFAULT = Float.NaN;
  public static final float REQUESTED_FRAME_RATE_CATEGORY_HIGH = -4;

  private int width, height, visibility;
  private boolean dirty;
  private float requestedFrameRate = REQUESTED_FRAME_RATE_CATEGORY_DEFAULT;

  public View(Context context) {}
  public final int getWidth() { return width; }
  public final int getHeight() { return height; }
  public boolean isHardwareAccelerated() { return true; }
  public void invalidate() { dirty = true; }
  public boolean isDirty() { return dirty; }
  public void setVisibility(int next) {
    visibility = next;
    onVisibilityChanged(this, next);
  }
  public void setRequestedFrameRate(float rate) {
    if (Build.VERSION.SDK_INT < 35) throw new NoSuchMethodError("View.setRequestedFrameRate");
    requestedFrameRate = rate;
  }
  public float getRequestedFrameRate() { return requestedFrameRate; }

  protected void onAttachedToWindow() {}
  protected void onDetachedFromWindow() {}
  protected void onLayout(boolean changed, int left, int top, int right, int bottom) {}
  protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {}
  protected void onVisibilityChanged(View changed, int visibility) {}
  protected void onWindowVisibilityChanged(int visibility) {}
  protected void destroyHardwareResources() {}
  protected void draw() {}

  public final void attach() {
    dirty = true;
    onAttachedToWindow();
  }
  public final void detach() { onDetachedFromWindow(); }
  public final void layout(int left, int top, int right, int bottom) {
    int oldWidth = width, oldHeight = height;
    width = right - left;
    height = bottom - top;
    boolean changed = width != oldWidth || height != oldHeight;
    if (changed) {
      dirty = true;
      onSizeChanged(width, height, oldWidth, oldHeight);
    }
    onLayout(changed, left, top, right, bottom);
  }
  // a window drops its layers as its activity stops, and only an activity's own hides its views
  public final void stop() {
    onWindowVisibilityChanged(GONE);
    destroyHardwareResources();
  }
  public final void show() {
    dirty = true;
    onWindowVisibilityChanged(VISIBLE);
  }
  public final void traverse() {
    if (!dirty || visibility != VISIBLE) return;
    dirty = false;
    draw();
  }
}
