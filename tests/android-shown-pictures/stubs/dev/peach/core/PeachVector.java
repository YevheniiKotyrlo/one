package dev.peach.core;

import android.graphics.Bitmap;
import android.os.Looper;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The core's drawings, each written as `svg 24x24`. */
final class PeachVector {
  /** The pixels and the css pixels of each drawing, in the order they ended. */
  static final List<String> drawn = Collections.synchronizedList(new ArrayList<>());
  private static final List<int[]> parses = Collections.synchronizedList(new ArrayList<>());

  private PeachVector() {}

  static long decodeSvg(byte[] encoded, byte[] address) {
    String text = new String(encoded, StandardCharsets.UTF_8);
    if (!text.matches("svg \\d+x\\d+")) return 0;
    String[] parts = text.split("[x ]");
    parses.add(new int[] {Integer.parseInt(parts[1]), Integer.parseInt(parts[2])});
    return parses.size();
  }

  static void releaseSvg(long svg) {
    if (parses.set((int) svg - 1, null) == null) throw new AssertionError("an svg's parse is released twice");
  }

  /** How many parses nobody released yet. */
  static long held() { return new ArrayList<>(parses).stream().filter(parse -> parse != null).count(); }

  static int[] svgSize(long svg) { return parses.get((int) svg - 1); }

  static boolean drawSvg(long svg, float width, float height, Bitmap bitmap) {
    if (Looper.isMain()) throw new AssertionError("an svg is drawn on the main thread");
    drawn.add(bitmap + " of " + Math.round(width) + "x" + Math.round(height));
    return true;
  }
}
