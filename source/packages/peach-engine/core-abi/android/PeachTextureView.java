package dev.peach.core;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.os.Build;
import android.os.Handler;
import android.view.TextureView;

// a TextureView draws a frame once its SurfaceTexture announces it. the announcement is a message,
// so it runs after the traversal of the vsync that queued the frame, and a frame queued over one
// still waiting gets none. frameQueued announces each frame instead, before the traversal that is
// to draw it
class PeachTextureView extends TextureView {
  // keeps the listener the view sets, which the platform's own message would call too late
  private static final class Frames extends SurfaceTexture {
    private OnFrameAvailableListener listener;

    Frames() { super(false); }

    @Override public void setOnFrameAvailableListener(OnFrameAvailableListener next, Handler handler) {
      listener = next;
    }

    void announce() {
      if (listener != null) listener.onFrameAvailable(this);
    }
  }

  private Frames frames;

  PeachTextureView(Context context) {
    super(context);
    setOpaque(false);
  }

  @Override protected void onAttachedToWindow() {
    super.onAttachedToWindow();
    prepareSurfaceTexture();
  }

  @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
    super.onLayout(changed, left, top, right, bottom);
    prepareSurfaceTexture();
  }

  // Android drops the layers of a window that stops, and a dialog's views hear only that it shows again
  @Override protected void onWindowVisibilityChanged(int visibility) {
    super.onWindowVisibilityChanged(visibility);
    if (visibility == VISIBLE && frames != null) frames.announce();
  }

  private void prepareSurfaceTexture() {
    final int width = getWidth(), height = getHeight();
    if (isAvailable() || !isHardwareAccelerated() || width <= 0 || height <= 0) return;
    frames = new Frames();
    frames.setDefaultBufferSize(width, height);
    setSurfaceTexture(frames);
    getSurfaceTextureListener().onSurfaceTextureAvailable(frames, width, height);
  }

  // moving is whether the app draws every display frame. from Android 15 a display with an adaptive
  // rate runs a view that asks for none at about 60 Hz
  final void frameQueued(boolean moving) {
    if (frames == null) return;
    if (Build.VERSION.SDK_INT >= 35)
      setRequestedFrameRate(moving ? REQUESTED_FRAME_RATE_CATEGORY_HIGH : REQUESTED_FRAME_RATE_CATEGORY_DEFAULT);
    frames.announce();
  }
}
