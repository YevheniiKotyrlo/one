package dev.peach.core;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.os.Handler;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/** Loads pictures and shows them in elements of several sizes, over stand-ins of Android's decoder and main thread. */
public final class ShownPicturesCheck {
  // as many decodes as the loader has threads for, and more
  private static final int MANY = 8;

  private final PeachImageLoader loader =
      new PeachImageLoader(new Context(), (request, width, height, error) -> {});

  private static final class Element {
    final PeachImageLoader loader;
    final List<String> shown = new ArrayList<>();
    Bitmap bitmap;
    final PeachImageLoader.ShownPicture picture;

    Element(PeachImageLoader loader) {
      this.loader = loader;
      picture = loader.new ShownPicture(next -> {
        if (bitmap != null && bitmap.isRecycled()) throw new AssertionError("an element draws a freed bitmap");
        bitmap = next;
        shown.add(String.valueOf(next));
      });
    }

    Element show(PeachImageLoader.Picture of, float width, float height) {
      picture.show(of, loader.size(of, width, height, 1));
      return this;
    }

    void end() { picture.end(); }
  }

  private static void expect(Object expected, Object actual, String what) {
    if (!expected.equals(actual)) throw new AssertionError(what + ": " + actual + ", expected " + expected);
  }

  // the next piece of work posted to the main thread
  private static void turn() {
    try {
      Runnable work = Handler.posted.poll(20, TimeUnit.SECONDS);
      if (work == null) throw new AssertionError("nothing comes to the main thread");
      work.run();
    } catch (InterruptedException error) {
      throw new AssertionError(error);
    }
  }

  private static List<String> decodes() {
    List<String> made = new ArrayList<>(ImageDecoder.decodes);
    ImageDecoder.decodes.clear();
    return made;
  }

  private static List<String> drawings() {
    List<String> made = new ArrayList<>(PeachVector.drawn);
    PeachVector.drawn.clear();
    return made;
  }

  private static PeachImageLoader.Address address(String picture) {
    return new PeachImageLoader.Address("data:image/any," + picture);
  }

  private PeachImageLoader.Picture load(String picture) {
    PeachImageLoader.Picture[] loaded = new PeachImageLoader.Picture[1];
    loader.load(address(picture), load -> loaded[0] = load.dropParse());
    turn();
    return loaded[0];
  }

  private void aSmallOneComesWithItsLoad() {
    PeachImageLoader.Picture small = load("400x300");
    expect(List.of("400x300"), decodes(), "the load decodes a small picture");
    expect(List.of("400x300"), new Element(loader).show(small, 200, 150).shown, "and an element shows it at once");
    expect(List.of("400x300"), new Element(loader).show(small, 1000, 750).shown, "however large");
    expect(List.of(), decodes(), "with no other decode");
  }

  private void aLargeOneIsDecodedAsItIsShown() {
    PeachImageLoader.Picture large = load("4000x3000");
    expect(List.of(), decodes(), "the load leaves a large picture encoded");
    expect(4000, large.width, "and knows its size");
    Element first = new Element(loader).show(large, 400, 300), second = new Element(loader).show(large, 400, 300);
    turn();
    expect(List.of("400x300"), decodes(), "elements of one size share a decode");
    expect(first.bitmap, second.bitmap, "and its bitmap");
    Element later = new Element(loader).show(large, 300, 225);
    expect(first.bitmap, later.bitmap, "a later one takes the bitmap at hand");
    expect(List.of(), decodes(), "and asks for none");
    Element wide = new Element(loader).show(large, 1000, 300);
    expect(List.of("400x300"), wide.shown, "one that needs more shows it meanwhile");
    turn();
    expect(List.of("400x300", "1000x750"), wide.shown, "and covers its box once its own is decoded");
    decodes();
    Element whole = new Element(loader).show(load("20000x10000"), 20000, 10000);
    turn();
    if (whole.bitmap.getAllocationByteCount() > 4 * 4096 * 4096 + 4 * 20000)
      throw new AssertionError("a picture is decoded to more than android draws: " + whole.bitmap);
    decodes();
  }

  private void oneThatGrowsAsksForItsLastSize() {
    PeachImageLoader.Picture large = load("4000x3000");
    ImageDecoder.gate = new Semaphore(0);
    Element element = new Element(loader).show(large, 400, 300);
    for (int width = 440; width <= 800; width += 40) element.show(large, width, width * .75f);
    ImageDecoder.gate.release(2);
    turn();
    expect(List.of("400x300"), element.shown, "an element that grew shows the bitmap it waited for");
    Bitmap first = element.bitmap;
    turn();
    ImageDecoder.gate = null;
    expect(List.of("400x300", "800x600"), element.shown, "then the one of its last size");
    expect(List.of("400x300", "800x600"), decodes(), "with no decode for the sizes between");
    turn();
    expect(true, first.isRecycled(), "and the first is freed");
    element.show(large, 700, 525);
    expect(List.of(), decodes(), "a little smaller, it keeps its bitmap");
    element.show(large, 300, 225);
    turn();
    expect(List.of("300x225"), decodes(), "at less than half, it takes one of fewer pixels");
    turn();
  }

  private void whatNothingWaitsForIsNotDone() {
    PeachImageLoader.Picture large = load("4000x3000");
    ImageDecoder.gate = new Semaphore(0);
    List<Element> elements = new ArrayList<>();
    for (int at = 1; at <= MANY; at++) elements.add(new Element(loader).show(large, 400 * at, 300 * at));
    elements.get(MANY - 1).end();
    ImageDecoder.gate.release(MANY);
    for (int at = 1; at < MANY; at++) turn();
    ImageDecoder.gate = null;
    List<String> made = decodes();
    expect(MANY - 1, made.size(), "a decode for each element that still waits");
    if (made.contains(400 * MANY + "x" + 300 * MANY)) throw new AssertionError("a decode nothing waits for is made");
    ImageDecoder.gate = new Semaphore(0);
    PeachImageLoader.Picture other = load("3000x3000");
    Element gone = new Element(loader).show(other, 500, 500);
    while (!ImageDecoder.gate.hasQueuedThreads()) Thread.onSpinWait();
    gone.end();
    ImageDecoder.gate.release();
    turn();
    ImageDecoder.gate = null;
    expect(List.of("null"), gone.shown, "one under way as its element goes shows nowhere");
    decodes();
    expect(List.of(), new Element(loader).show(other, 500, 500).shown, "and is not kept");
    turn();
    decodes();
    ImageDecoder.gate = new Semaphore(0);
    boolean[] given = new boolean[1];
    Runnable end = loader.load(address("400x300"), load -> given[0] = true);
    while (!ImageDecoder.gate.hasQueuedThreads()) Thread.onSpinWait();
    end.run();
    ImageDecoder.gate.release();
    turn();
    ImageDecoder.gate = null;
    expect(false, given[0], "a load that ended gives nothing");
    decodes();
  }

  private void anSvgIsLaidOutWhereItIsShown() {
    PeachImageLoader.Picture icon = load("svg 24x24");
    expect(List.of("72x72 of 24x24"), drawings(), "the load draws a small svg at the screen's density");
    expect(List.of("72x72"), new Element(loader).show(icon, 72, 72).shown, "and an element shows it at once");
    Element larger = new Element(loader).show(icon, 144, 144);
    turn();
    expect(List.of("144x144 of 48x48"), drawings(), "shown larger, it is drawn anew");
    expect(List.of("72x72", "144x144"), larger.shown, "with the small one meanwhile");
    PeachImageLoader.Picture drawing = load("svg 510x310");
    expect(List.of(), drawings(), "the load leaves a large svg undrawn");
    Element wide = new Element(loader).show(drawing, 960, 300);
    turn();
    expect(List.of("960x300 of 320x100"), drawings(), "it is laid out in its box, whatever its own shape");
    expect(List.of("960x300"), wide.shown, "and shown");
    expect(0L, PeachVector.held(), "each parse is released");
  }

  private void nothingHoldsWhatNoElementShows() {
    PeachImageLoader.Picture large = load("4000x3000");
    Element element = new Element(loader).show(large, 400, 300);
    turn();
    Bitmap bitmap = element.bitmap;
    Element beside = new Element(loader).show(large, 400, 300);
    element.end();
    expect(bitmap, beside.bitmap, "a bitmap stays with the other element that shows it");
    beside.end();
    element.show(large, 400, 300);
    expect(bitmap, element.bitmap, "and with one that comes in the same turn");
    turn();
    expect(false, bitmap.isRecycled(), "which holds it");
    element.end();
    turn();
    expect(true, bitmap.isRecycled(), "a bitmap no element shows is freed at once");
    element.show(large, 400, 300);
    turn();
    expect(List.of("400x300", "400x300"), decodes(), "one that comes back is decoded again");
  }

  private void oneThatGoesLeavesTheBitmapsOfOthers() {
    PeachImageLoader.Picture large = load("4000x3000");
    Element first = new Element(loader).show(large, 400, 300);
    turn();
    decodes();
    ImageDecoder.gate = new Semaphore(0);
    Element gone = new Element(loader).show(large, 1000, 750);
    while (!ImageDecoder.gate.hasQueuedThreads()) Thread.onSpinWait();
    gone.end();
    ImageDecoder.gate.release();
    turn();
    ImageDecoder.gate = null;
    Element wide = new Element(loader).show(large, 2000, 1500);
    turn();
    wide.end();
    turn();
    expect(List.of("1000x750", "2000x1500"), decodes(), "two larger ones come and go");
    expect(first.bitmap, new Element(loader).show(large, 400, 300).bitmap, "and one of the first's size takes its bitmap");
    expect(List.of(), decodes(), "with no decode");
  }

  private void anElementKeepsItsPictureUntilTheNext() {
    Element element = new Element(loader).show(load("4000x3000"), 400, 300);
    turn();
    Bitmap before = element.bitmap;
    element.picture.stop();
    element.show(load("3000x4000"), 300, 400);
    expect(before, element.bitmap, "an element whose picture changes draws the one before");
    expect(false, before.isRecycled(), "which is held meanwhile");
    turn();
    expect("300x400", element.bitmap.toString(), "until the next is decoded");
    turn();
    expect(true, before.isRecycled(), "and is freed then");
    decodes();
  }

  private void anAddressIsItsLetters() {
    String picture = "x".repeat(10000);
    expect(address(picture + "a"), address(picture + "a"), "the same letters are one address");
    expect(address(picture + "a").hashCode(), address(picture + "a").hashCode(), "of one hash");
    expect(false, address(picture + "a").equals(address(picture + "b")), "others are not");
  }

  public static void main(String[] arguments) {
    ShownPicturesCheck check = new ShownPicturesCheck();
    try {
      check.aSmallOneComesWithItsLoad();
      check.aLargeOneIsDecodedAsItIsShown();
      check.oneThatGrowsAsksForItsLastSize();
      check.whatNothingWaitsForIsNotDone();
      check.anSvgIsLaidOutWhereItIsShown();
      check.nothingHoldsWhatNoElementShows();
      check.oneThatGoesLeavesTheBitmapsOfOthers();
      check.anElementKeepsItsPictureUntilTheNext();
      check.anAddressIsItsLetters();
    } finally {
      check.loader.close();
    }
    System.out.println("a picture is decoded at the size it is shown, and held for as long as an element shows it");
  }
}
