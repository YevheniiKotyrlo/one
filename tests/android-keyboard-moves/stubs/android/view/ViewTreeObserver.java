package android.view;

public final class ViewTreeObserver {
  public boolean isAlive() { return true; }

  public void registerFrameCommitCallback(Runnable callback) {}

  public boolean unregisterFrameCommitCallback(Runnable callback) { return true; }
}
