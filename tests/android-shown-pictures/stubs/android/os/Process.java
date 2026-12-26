package android.os;

public final class Process {
  public static final int THREAD_PRIORITY_DEFAULT = 0;
  public static final int THREAD_PRIORITY_BACKGROUND = 10;
  public static final int THREAD_PRIORITY_MORE_FAVORABLE = -1;

  private Process() {}

  public static void setThreadPriority(int priority) {}
}
