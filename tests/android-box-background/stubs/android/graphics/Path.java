package android.graphics;

import java.util.ArrayList;

// the shapes a box is made of, and whether a point is in them. it has no op, which cuts curves on the main thread
public final class Path {
  public enum Direction { CW }
  public enum FillType { WINDING, EVEN_ODD }

  // times any path took a shape
  public static int shaped;

  private interface Contour {
    // whether the point is in the contour grown by outset, a negative one shrinks it
    boolean contains(double x, double y, double outset);
  }

  private final ArrayList<Contour> contours = new ArrayList<>();
  private FillType fill = FillType.WINDING;

  public void rewind() { contours.clear(); }
  public void setFillType(FillType fill) { this.fill = fill; }
  public void addPath(Path path) { contours.addAll(path.contours); }
  public void addRect(RectF rect, Direction direction) { addRoundRect(rect, new float[8], direction); }

  public void addRoundRect(RectF rect, float[] radii, Direction direction) {
    shaped++;
    RectF box = new RectF(rect);
    float[] corners = radii.clone();
    // radii that overlap on a side shrink by one factor, as Skia has them
    float scale = Math.min(1, Math.min(
        Math.min(box.width() / (corners[0] + corners[2]), box.width() / (corners[4] + corners[6])),
        Math.min(box.height() / (corners[3] + corners[5]), box.height() / (corners[1] + corners[7]))));
    for (int at = 0; at < corners.length; at++) corners[at] *= scale;
    contours.add((x, y, outset) -> {
      double left = box.left - outset, top = box.top - outset, right = box.right + outset, bottom = box.bottom + outset;
      if (x <= left || x >= right || y <= top || y >= bottom) return false;
      for (int corner = 0; corner < 4; corner++) {
        // a stroke keeps a square corner square and curves around a round one
        double across = corners[corner * 2] == 0 ? 0 : Math.max(0, corners[corner * 2] + outset);
        double down = corners[corner * 2 + 1] == 0 ? 0 : Math.max(0, corners[corner * 2 + 1] + outset);
        if (across == 0 || down == 0) continue;
        double beyondX = (corner == 0 || corner == 3 ? left + across - x : x - (right - across)) / across;
        double beyondY = (corner < 2 ? top + down - y : y - (bottom - down)) / down;
        if (beyondX > 0 && beyondY > 0 && Math.hypot(beyondX, beyondY) >= 1) return false;
      }
      return true;
    });
  }

  private ArrayList<double[]> points;

  public void moveTo(float x, float y) {
    shaped++;
    points = new ArrayList<>();
    points.add(new double[] {x, y});
  }

  public void lineTo(float x, float y) { points.add(new double[] {x, y}); }

  public void close() {
    double[][] polygon = points.toArray(new double[0][]);
    contours.add((x, y, outset) -> {
      boolean inside = false;
      for (int at = 0, last = polygon.length - 1; at < polygon.length; last = at++) {
        double[] a = polygon[at], b = polygon[last];
        if (a[1] > y != b[1] > y && x < (b[0] - a[0]) * (y - a[1]) / (b[1] - a[1]) + a[0]) inside = !inside;
      }
      return inside;
    });
  }

  boolean contains(double x, double y, Paint paint) {
    int inside = 0;
    for (Contour contour : contours) {
      double half = paint == null ? 0 : paint.strokeWidth / 2;
      if (paint != null && paint.style == Paint.Style.STROKE) {
        if (contour.contains(x, y, half) && !contour.contains(x, y, -half)) return true;
      } else if (contour.contains(x, y, 0)) inside++;
    }
    return fill == FillType.EVEN_ODD ? inside % 2 == 1 : inside > 0;
  }
}
