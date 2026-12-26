package dev.peach.core;

/** What the frame loop asks of the display: its callback at the next refresh. */
final class PeachDisplayLink {
  interface Frame { void render(double vsync, double deadline, double shown); }

  static PeachDisplayLink display;

  private final Frame frame;
  private boolean asked;

  PeachDisplayLink(Frame frame) {
    this.frame = frame;
    display = this;
  }

  void schedule(double delay) { asked = true; }

  void cancel() { asked = false; }

  boolean asked() { return asked; }

  /** Whether a refresh has the callback among its own, which comes then whether it is cancelled meanwhile or not. */
  boolean due() {
    boolean due = asked;
    asked = false;
    return due;
  }

  void vsync(double time) { frame.render(time, Double.NaN, Double.NaN); }
}
