package dev.peach.core;

import java.util.ArrayList;
import java.util.function.Consumer;

// android tells of a move amid its own work, so the page hears of it once the main thread is free. the frame
// that shows the move tells the page of it first
final class PeachReports {
  interface Report { void deliver(boolean inFrame); }

  private final Consumer<Runnable> post;
  private final Runnable onceFree;
  private ArrayList<Report> waiting = new ArrayList<>();

  PeachReports(Consumer<Runnable> post, Runnable requestFrame) {
    this.post = post;
    onceFree = () -> { if (deliver(false)) requestFrame.run(); };
  }

  void add(Report report) {
    if (waiting.isEmpty()) post.accept(onceFree);
    waiting.add(report);
  }

  // whether any waited. what the page makes a view report meanwhile waits for the next time
  boolean deliver(boolean inFrame) {
    if (waiting.isEmpty()) return false;
    ArrayList<Report> reports = waiting;
    waiting = new ArrayList<>();
    for (Report report : reports) report.deliver(inFrame);
    return true;
  }
}
