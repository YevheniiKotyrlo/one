package androidx.core.view;

import java.util.List;

public final class WindowInsetsAnimationCompat {
  private final long duration;

  public WindowInsetsAnimationCompat(long duration) { this.duration = duration; }

  public int getTypeMask() { return WindowInsetsCompat.Type.ime(); }

  public long getDurationMillis() { return duration; }

  public static final class BoundsCompat {}

  public abstract static class Callback {
    public static final int DISPATCH_MODE_CONTINUE_ON_SUBTREE = 1;

    public Callback(int dispatchMode) {}

    public void onPrepare(WindowInsetsAnimationCompat animation) {}

    public BoundsCompat onStart(WindowInsetsAnimationCompat animation, BoundsCompat bounds) { return bounds; }

    public abstract WindowInsetsCompat onProgress(WindowInsetsCompat insets, List<WindowInsetsAnimationCompat> animations);

    public void onEnd(WindowInsetsAnimationCompat animation) {}
  }
}
