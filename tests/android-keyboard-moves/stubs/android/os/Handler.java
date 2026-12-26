package android.os;

import java.util.ArrayList;
import java.util.List;

/** The main thread's messages, which run once a frame is over. */
public final class Handler {
  private static final ArrayList<Runnable> messages = new ArrayList<>();

  public Handler(Looper looper) {}

  public static void reset() { messages.clear(); }

  public static boolean idle() { return messages.isEmpty(); }

  public static void runMessages() {
    List<Runnable> due = new ArrayList<>(messages);
    messages.clear();
    due.forEach(Runnable::run);
  }

  public boolean post(Runnable message) { return messages.add(message); }

  public boolean postAtFrontOfQueue(Runnable message) {
    messages.add(0, message);
    return true;
  }

  public void removeCallbacks(Runnable message) { messages.removeIf(each -> each == message); }

  public void removeCallbacksAndMessages(Object token) { messages.clear(); }
}
