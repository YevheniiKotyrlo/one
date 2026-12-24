package dev.peach.core;

import android.content.Context;
import android.os.PerformanceHintManager;
import android.os.Process;
import android.util.Log;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

// a try, by the property debug.one.hints: 1 names the main thread, 2 the render thread too, 3 also says that each frame
// took twice its time, 4 says how long each frame took, and at the end of a rest that it is late already
final class PeachHints {
  private static final int MODE = mode();
  private static final long REST = 100_000_000L;
  private PerformanceHintManager.Session session;
  private long target, began, said;
  private int frames;

  private static int mode() {
    try {
      return Integer.parseInt((String) Class.forName("android.os.SystemProperties")
          .getMethod("get", String.class, String.class).invoke(null, "debug.one.hints", "0"));
    } catch (ReflectiveOperationException | NumberFormatException none) {
      return 0;
    }
  }

  private static int renderThread() {
    File[] threads = new File("/proc/self/task").listFiles();
    if (threads == null) return 0;
    for (File thread : threads) {
      try {
        if (new String(Files.readAllBytes(new File(thread, "comm").toPath())).trim().equals("RenderThread"))
          return Integer.parseInt(thread.getName());
      } catch (IOException ended) {
        // a thread that ended meanwhile
      }
    }
    return 0;
  }

  void begin(Context context, double refreshMs) {
    if (MODE == 0) return;
    began = System.nanoTime();
    long next = (long) (refreshMs * 700_000);
    if (session == null) {
      if (++frames != 20) return;
      int render = MODE == 1 ? 0 : renderThread();
      int[] threads = render == 0 ? new int[] {Process.myTid()} : new int[] {Process.myTid(), render};
      session = context.getSystemService(PerformanceHintManager.class).createHintSession(threads, next);
      Log.i("One", "hints " + MODE + ", " + threads.length + " threads, session " + session);
      if (session == null) return;
    } else if (next != target) {
      session.updateTargetWorkDuration(next);
    }
    target = next;
    if (MODE == 4 && began - said > REST) say(target * 3 / 2);
  }

  void end() {
    if (session == null) return;
    if (MODE == 3) say(target * 2);
    else if (MODE == 4) say(System.nanoTime() - began);
  }

  private void say(long took) {
    said = System.nanoTime();
    session.reportActualWorkDuration(took);
  }
}
