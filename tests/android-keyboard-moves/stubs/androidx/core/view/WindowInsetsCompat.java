package androidx.core.view;

import androidx.core.graphics.Insets;

/** The insets of a window that only its keyboard covers. */
public final class WindowInsetsCompat {
  private final int keyboard;

  public WindowInsetsCompat(int keyboard) { this.keyboard = keyboard; }

  public Insets getInsets(int types) { return new Insets(keyboard); }

  public static final class Type {
    private Type() {}

    public static int ime() { return 1; }
  }
}
