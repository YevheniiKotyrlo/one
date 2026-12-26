package android.os;

import android.view.animation.AnimationUtils;

public final class SystemClock {
  private SystemClock() {}

  public static long uptimeMillis() { return AnimationUtils.now; }
}
