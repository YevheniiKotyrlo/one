package android.os;

public final class Looper {
  private static final Thread main = Thread.currentThread();

  private Looper() {}

  public static Looper getMainLooper() { return null; }
  public static boolean isMain() { return Thread.currentThread() == main; }
}
