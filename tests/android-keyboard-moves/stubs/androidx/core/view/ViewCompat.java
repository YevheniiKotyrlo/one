package androidx.core.view;

import android.view.View;

public final class ViewCompat {
  public interface OnApplyWindowInsetsListener { WindowInsetsCompat onApplyWindowInsets(View view, WindowInsetsCompat insets); }

  public static WindowInsetsAnimationCompat.Callback animation;
  public static OnApplyWindowInsetsListener insets;

  private ViewCompat() {}

  public static void setWindowInsetsAnimationCallback(View view, WindowInsetsAnimationCompat.Callback callback) { animation = callback; }

  public static void setOnApplyWindowInsetsListener(View view, OnApplyWindowInsetsListener listener) { insets = listener; }
}
