package dev.peach.core;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Display;
import android.view.Window;
import android.view.WindowManager;

// asks for the display's highest rate while the app moves, as a view does for itself from Android 15. a display that
// rests runs slower, and may stay slow for what then begins to move. each ask lays the window out, so one lasts until
// nothing has moved for a second
final class PeachWindowRate {
  private static final long REST_MS = 1000;
  private static final float SLOWEST_HIGH_RATE = 80;

  private final Window window;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private final Runnable rest = this::rest;
  private boolean asking;
  private long movedAt;

  PeachWindowRate(Window window) { this.window = window; }

  // the app drew a frame and wants the next at the next vsync
  void moved() {
    movedAt = SystemClock.uptimeMillis();
    // an app's own native code may ask for another rate
    if (asking || window.getAttributes().preferredRefreshRate != 0) return;
    float highest = highestRate();
    if (highest < SLOWEST_HIGH_RATE) return;
    asking = true;
    ask(highest);
    handler.postDelayed(rest, REST_MS);
  }

  void close() { handler.removeCallbacks(rest); }

  private void rest() {
    long left = movedAt + REST_MS - SystemClock.uptimeMillis();
    if (left > 0) {
      handler.postDelayed(rest, left);
      return;
    }
    asking = false;
    ask(0);
  }

  private void ask(float rate) {
    WindowManager.LayoutParams attributes = window.getAttributes();
    attributes.preferredRefreshRate = rate;
    window.setAttributes(attributes);
  }

  private float highestRate() {
    Display display = window.getContext().getDisplay();
    Display.Mode mode = display.getMode();
    float highest = 0;
    for (Display.Mode each : display.getSupportedModes())
      if (each.getPhysicalWidth() == mode.getPhysicalWidth() && each.getPhysicalHeight() == mode.getPhysicalHeight())
        highest = Math.max(highest, each.getRefreshRate());
    return highest;
  }
}
