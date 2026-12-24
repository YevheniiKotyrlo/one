package dev.peach.core;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Path;
import java.util.Arrays;
import java.util.Random;

final class BoxBackgroundCheck {
  private static final int FILL = 0xff202020;
  private static final int SOLID = 0;
  private static final float DENSITY = 2.625f;

  // a border as PeachBackground.read gives it: widths, colors and style
  private static double[] layers(double[] widths, int[] colors, int style) {
    double[] layers = new double[23];
    layers[0] = 2;
    layers[1] = 21;
    for (int side = 0; side < 4; side++) {
      layers[2 + side] = widths[side];
      for (int channel = 0; channel < 3; channel++)
        layers[6 + side * 4 + channel] = (colors[side] >> 16 - channel * 8 & 255) / 255.0;
      layers[9 + side * 4] = Color.alpha(colors[side]) / 255.0;
    }
    layers[22] = style;
    return layers;
  }

  private static PeachBackground box(int width, int height, double[] layers, float[] radii) {
    PeachBackground box = new PeachBackground();
    box.setLayers(layers, DENSITY, 1, image -> null, new PeachImageLoader());
    box.setColor(FILL);
    box.setRadii(radii, DENSITY);
    box.setBounds(0, 0, width, height);
    return box;
  }

  private static double[] drawn(PeachBackground box, double x, double y) {
    Canvas canvas = new Canvas(x, y);
    box.draw(canvas);
    return canvas.pixel;
  }

  // how far a point is inside a round rect, no more than the true distance near its edge
  private static double inside(double x, double y, double left, double top, double right, double bottom, double[][] radii) {
    double distance = Math.min(Math.min(x - left, right - x), Math.min(y - top, bottom - y));
    for (int corner = 0; corner < 4; corner++) {
      double across = radii[corner][0], down = radii[corner][1];
      if (across <= 0 || down <= 0) continue;
      double beyondX = (corner == 0 || corner == 3 ? left + across - x : x - right + across) / across;
      double beyondY = (corner < 2 ? top + down - y : y - bottom + down) / down;
      if (beyondX > 0 && beyondY > 0)
        distance = Math.min(distance, (1 - Math.hypot(beyondX, beyondY)) * Math.min(across, down));
    }
    return distance;
  }

  // what css paints at a point, or null within an eighth of a pixel of an edge
  private static double[] expected(int width, int height, double[] css, int[] colors, float[] round, double x, double y) {
    double[] widths = new double[4], radii = new double[4];
    for (int side = 0; side < 4; side++) widths[side] = css[side] * DENSITY;
    for (int corner = 0; corner < 4; corner++) radii[corner] = round == null ? 0 : round[corner] * DENSITY;
    double scale = 1;
    for (int corner = 0; corner < 4; corner++) {
      double sum = radii[corner] + radii[(corner + 1) % 4];
      if (sum > 0) scale = Math.min(scale, (corner % 2 == 0 ? width : height) / sum);
    }
    double[][] outer = new double[4][], inner = new double[4][];
    for (int corner = 0; corner < 4; corner++) {
      double radius = radii[corner] * scale;
      outer[corner] = new double[] {radius, radius};
      inner[corner] = new double[] {Math.max(0, radius - widths[corner == 0 || corner == 3 ? 3 : 1]),
          Math.max(0, radius - widths[corner < 2 ? 0 : 2])};
    }
    double box = inside(x, y, 0, 0, width, height, outer);
    double padding = inside(x, y, widths[3], widths[0], width - widths[1], height - widths[2], inner);
    if (Math.abs(box) < 0.125 || (box > 0 && Math.abs(padding) < 0.125)) return null;
    double[] pixel = new double[4];
    if (box < 0) return pixel;
    Color.over(pixel, FILL);
    if (padding > 0) return pixel;
    // the side the point is the least far through, as the lines from corner to corner part them
    double[] parts = {y / widths[0], (width - x) / widths[1], (height - y) / widths[2], x / widths[3]};
    int nearest = -1;
    for (int side = 0; side < 4; side++)
      if (widths[side] > 0 && (nearest < 0 || parts[side] < parts[nearest])) nearest = side;
    for (int side = 0; side < 4; side++)
      if (side != nearest && widths[side] > 0 && colors[side] != colors[nearest]
          && (parts[side] - parts[nearest]) * Math.min(widths[side], widths[nearest]) < 0.125) return null;
    Color.over(pixel, colors[nearest]);
    return pixel;
  }

  private static int points;

  private static void draws(double[] widths, int[] colors, float[] radii) {
    for (int[] size : new int[][] {{126, 126}, {200, 90}}) {
      PeachBackground box = box(size[0], size[1], layers(widths, colors, SOLID), radii == null ? null : radii.clone());
      // the same points on each run
      Random random = new Random(1);
      for (int at = 0; at < 4000; at++) {
        double x = random.nextDouble() * size[0], y = random.nextDouble() * size[1];
        double[] want = expected(size[0], size[1], widths, colors, radii, x, y);
        if (want == null) continue;
        double[] got = drawn(box, x, y);
        points++;
        for (int channel = 0; channel < 4; channel++)
          if (Math.abs(got[channel] - want[channel]) > 1e-6)
            throw new AssertionError("widths " + Arrays.toString(widths) + ", colors " + Integer.toHexString(colors[0])
                + " to " + Integer.toHexString(colors[3]) + ", radii " + Arrays.toString(radii) + ", " + size[0] + "x"
                + size[1] + ": at " + x + ", " + y + " expected " + Arrays.toString(want) + ", got " + Arrays.toString(got));
      }
    }
  }

  private static void bordersAreCss() {
    double[][] widths = {{1, 1, 1, 1}, {4, 4, 4, 4}, {0, 0, 1, 0}, {0, 1, 1, 0}, {2, 0, 2, 0}, {1, 6, 3, 2}};
    // one color, one seen through, a color a side, and one side seen through
    int[][] colors = {{0xffff0000, 0xffff0000, 0xffff0000, 0xffff0000}, {0x80ff0000, 0x80ff0000, 0x80ff0000, 0x80ff0000},
        {0xffff0000, 0xff00ff00, 0xff0000ff, 0xffffff00}, {0xffff0000, 0x00000000, 0xffff0000, 0xffff0000}};
    float[][] radii = {null, {8, 8, 8, 8}, {2, 2, 2, 2}, {100, 100, 100, 100}, {12, 12, 0, 0}, {0, 3, 20, 8}};
    for (double[] width : widths)
      for (int[] color : colors)
        for (float[] radius : radii) draws(width, color, radius);
  }

  // each frame of a transition gives the box its border again beside its next color
  private static void colorAloneKeepsTheShapes() {
    double[] widths = {1, 1, 1, 1};
    int[] colors = {0xffff0000, 0xffff0000, 0xffff0000, 0xffff0000};
    PeachBackground box = box(126, 126, layers(widths, colors, SOLID), new float[] {24, 24, 24, 24});
    drawn(box, 1, 1);
    int shaped = Path.shaped, invalidated = box.invalidated;
    for (int frame = 1; frame <= 18; frame++) {
      box.setLayers(layers(widths, colors, SOLID), DENSITY, 1, image -> null, new PeachImageLoader());
      box.setColor(0xff000000 | frame);
      box.setRadii(new float[] {24, 24, 24, 24}, DENSITY);
      box.setBounds(0, 0, 126, 126);
      drawn(box, 1, 1);
    }
    if (Path.shaped != shaped) throw new AssertionError("a color made the box " + (Path.shaped - shaped) + " shapes");
    if (box.invalidated != invalidated + 18)
      throw new AssertionError("18 colors drew the box " + (box.invalidated - invalidated) + " times");
  }

  // the border's own change shows, and so does its end
  private static void bordersChange() {
    int[] red = {0xffff0000, 0xffff0000, 0xffff0000, 0xffff0000}, blue = {0xff0000ff, 0xff0000ff, 0xff0000ff, 0xff0000ff};
    PeachBackground box = box(126, 126, layers(new double[] {1, 1, 1, 1}, red, SOLID), null);
    box.setLayers(layers(new double[] {4, 4, 4, 4}, blue, SOLID), DENSITY, 1, image -> null, new PeachImageLoader());
    if (drawn(box, 8, 63)[2] != 1 || box.contentClip() == null) throw new AssertionError("the wider border does not show");
    box.setLayers(null, DENSITY, 1, image -> null, new PeachImageLoader());
    if (drawn(box, 1, 63)[2] == 1 || box.contentClip() != null) throw new AssertionError("a border that went still shows");
  }

  // a picture 50 pixels wide in a box of this size, as PeachBackground.read gives it
  private static double[] picture(int image, double size) {
    return new double[] {15, 9, image, 0, 0, 50 / size, 50 / size, 1, 1, 50 / size, 50 / size};
  }

  // each frame of a box that grows asks the picture it shows for the size it has by then
  private static void aBoxThatGrowsKeepsItsPicture() {
    PeachImageLoader loader = new PeachImageLoader();
    PeachImageLoader.Picture[] pictures = {new PeachImageLoader.Picture(), new PeachImageLoader.Picture()};
    PeachBackground box = new PeachBackground();
    for (int size = 100; size <= 200; size += 10) {
      box.setBounds(0, 0, size, size);
      box.setLayers(picture(0, size), DENSITY, 2, image -> pictures[image], loader);
    }
    if (loader.shown.size() != 1) throw new AssertionError("a box that grew asked for " + loader.shown.size() + " pictures");
    if (Math.round(loader.shown.get(0).asked.width) != 100)
      throw new AssertionError("a picture 50 pixels wide, drawn twice as large, asked for " + loader.shown.get(0).asked.width);
    box.setLayers(picture(1, 200), DENSITY, 2, image -> pictures[image], loader);
    if (loader.shown.size() != 2 || !loader.shown.get(0).ended || loader.shown.get(1).ended)
      throw new AssertionError("another picture did not take the place of the first");
    box.end();
    if (!loader.shown.get(1).ended) throw new AssertionError("a box that went still waits for its picture");
  }

  public static void main(String[] arguments) {
    bordersAreCss();
    colorAloneKeepsTheShapes();
    bordersChange();
    aBoxThatGrowsKeepsItsPicture();
    System.out.println("Android box background check: borders drawn as css does at " + points
        + " points, a color change draws the box again without a new shape, and a box that grows keeps its picture");
  }
}
