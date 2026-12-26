package android.os;

import java.util.concurrent.LinkedBlockingQueue;

/** The main thread's, whose work the check runs one at a time. */
public final class Handler {
  public static final LinkedBlockingQueue<Runnable> posted = new LinkedBlockingQueue<>();

  public Handler(Looper looper) {}

  public boolean post(Runnable work) { return posted.add(work); }
}
