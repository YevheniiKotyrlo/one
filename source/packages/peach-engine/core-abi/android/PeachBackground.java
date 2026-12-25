package dev.peach.core;

import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.DashPathEffect;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.function.IntFunction;

final class PeachBackground extends LayerDrawable {
  private static final int DASHED = 1;
  private static final int DOTTED = 2;
  private static final int FILL = 1;
  private static final int BORDER = 2;
  private static final int DOUBLE = 3;
  private static final int BOX_SHADOW = 7;
  private static final int GRADIENT = 8;
  private static final int IMAGE = 15;
  private static final int TEXT = 18;
  private static final int BORDER_IMAGE = 24;
  private static final int BLENDED = 25;
  private static final int KIND = 0xff;
  private static final int TEXT_CLIP = 1 << 8;
  private static final int NEAREST = 1 << 10;
  private static native double[] read(long core, long node);
  private static native void raster(long core, long node, int item, Bitmap bitmap);
  private final Path shape = new Path();
  private float[] radii;
  // the layers that end inside the border box, or null
  private final Layer[] insetLayers;
  // the pictures the core draws of layers that blend and of a border image, or null
  private final Raster blended, borderImage;
  // it holds the text or a picture of the core's, which a drawn scroller's surface paints itself
  final boolean shared;
  private Paint outlinePaint;
  private float outlineWidth, outlineOffset;
  private int outlineStyle;
  private final double[] border;
  // box shadows: x, y, blur sigma, spread, rgba, inset
  private final ArrayList<double[]> shadows;
  // the padding box inside the border, where inset shadows draw
  private final RectF paddingBox = new RectF();
  private final float[] paddingCorners = new float[8];
  private final float density;
  private Path[] borderPaths;
  // a border of one color whose sides differ in width fills between the border box and the padding box.
  // as a path, android would draw it on the cpu into a texture the size of the box
  private Paint ringPaint;
  private final RectF borderBox = new RectF();
  private final float[] borderCorners = new float[8];
  // the padding box a border leaves, which clipped content stays inside
  Path contentClip;
  private Paint[] borderPaints;

  // a picture the previous background holds is kept while it would come out the same
  static PeachBackground create(PeachBackground previous, long core, long node, boolean painted, boolean drawn,
                                int width, int height, float density,
                                IntFunction<PeachImageLoader.Picture> images) {
    double[] layers = painted ? read(core, node) : null;
    double[] border = null;
    ArrayList<double[]> shadows = new ArrayList<>();
    ArrayList<Drawable> children = new ArrayList<>();
    children.add(new ColorDrawable());
    ArrayList<Layer> insetLayers = null;
    Path text = null;
    Raster blended = null, borderImage = null;
    boolean shared = false;
    for (int index = 0; layers != null && index < layers.length;) {
      int flags = (int) layers[index++];
      int length = (int) layers[index++];
      int offset = index;
      index += length;
      int kind = flags & KIND;
      if (kind == TEXT) {
        text = PeachEffects.path(layers, offset, index);
        shared = true;
        continue;
      }
      if (kind == BLENDED || kind == BORDER_IMAGE) {
        shared = true;
        if (drawn) continue;
        Raster kept = previous == null ? null : kind == BLENDED ? previous.blended : previous.borderImage;
        Raster raster = new Raster(kept, core, node, kind, layers, offset, width, height, density);
        if (kind == BLENDED) children.add(blended = raster);
        else borderImage = raster;
        continue;
      }
      Path glyphs = (flags & TEXT_CLIP) == 0 ? null : text;
      if (glyphs == null && (flags & TEXT_CLIP) != 0) continue;
      Layer layer = null;
      if (flags == BORDER && length == 21) {
        border = Arrays.copyOfRange(layers, offset, index);
        continue;
      }
      if (flags == BOX_SHADOW && length == 9) {
        shadows.add(Arrays.copyOfRange(layers, offset, index));
        continue;
      }
      if (kind == FILL) {
        children.set(0, layer = new Fill(layers, length == 8 ? offset + 4 : -1, glyphs));
      } else if (kind == IMAGE) {
        PeachImageLoader.Picture picture = images.apply((int) layers[offset]);
        if (picture != null && picture.bitmap != null)
          children.add(layer = new TileLayer(layers, offset + 1, length == 13 ? offset + 9 : -1, glyphs,
              picture.bitmap, (flags & NEAREST) == 0, null));
      } else if (kind == GRADIENT) {
        // past its points and stops, the length holds a shape, a tile and the edges it stays inside
        int extra = length - 5 - (int) layers[offset + 4] * 5;
        PeachGradient gradient = new PeachGradient(layers, offset, (extra & 1) != 0);
        children.add(layer = new TileLayer(layers, (extra & 8) != 0 ? gradient.end : -1,
            (extra & 4) != 0 ? index - 4 : -1, glyphs, null, false, gradient));
      }
      if (layer != null && layer.clip >= 0) {
        if (insetLayers == null) insetLayers = new ArrayList<>();
        insetLayers.add(layer);
      }
    }
    return new PeachBackground(children.toArray(new Drawable[0]),
        insetLayers == null ? null : insetLayers.toArray(new Layer[0]), blended, borderImage, shared,
        border, shadows, density);
  }

  // a picture of what the core's painter draws of the box, for what has no drawing here
  private static final class Raster extends Drawable {
    // how far it reaches past the box's top, right, bottom and left
    private final int[] past = new int[4];
    private final int width, height;
    private final double key;
    private final Bitmap bitmap;
    private final Rect place = new Rect();
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);

    Raster(Raster previous, long core, long node, int item, double[] values, int offset,
           int boxWidth, int boxHeight, float density) {
      for (int side = 0; side < 4; side++) past[side] = Math.round((float) values[offset + side] * density);
      width = Math.max(1, boxWidth + past[1] + past[3]);
      height = Math.max(1, boxHeight + past[0] + past[2]);
      key = values[offset + 4];
      if (previous != null && previous.key == key && previous.width == width && previous.height == height) {
        bitmap = previous.bitmap;
      } else {
        bitmap = PeachEffects.bitmap(width, height);
        raster(core, node, item, bitmap);
      }
    }

    @Override protected void onBoundsChange(Rect bounds) {
      place.set(bounds.left - past[3], bounds.top - past[0], bounds.right + past[1], bounds.bottom + past[2]);
    }

    @Override public void draw(Canvas canvas) { canvas.drawBitmap(bitmap, null, place, paint); }
    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
  }

  // one layer of the background, in the part of the box background-clip leaves it
  private abstract static class Layer extends Drawable {
    final double[] values;
    // where the edges it stays inside begin among the values, or -1
    final int clip;
    // the box's text, which background-clip: text draws it in, or null
    final Path glyphs;
    final Paint paint = new Paint();
    final RectF clipped = new RectF();
    // what clips it where the box is rounded
    Path rounded;

    Layer(double[] values, int clip, Path glyphs) {
      this.values = values;
      this.clip = clip;
      this.glyphs = glyphs;
      if (glyphs != null) paint.setAntiAlias(true);
    }

    @Override protected void onBoundsChange(Rect bounds) {
      clipped.set(bounds);
      if (clip < 0) return;
      clipped.top += bounds.height() * values[clip];
      clipped.right -= bounds.width() * values[clip + 1];
      clipped.bottom -= bounds.height() * values[clip + 2];
      clipped.left += bounds.width() * values[clip + 3];
    }

    // the edges take their part of the box's corners, as the border does of the padding box's
    void round(Rect bounds, float[] corners) {
      rounded = null;
      float[] inner = new float[8];
      insetCorners(corners, clipped.top - bounds.top, bounds.right - clipped.right,
          bounds.bottom - clipped.bottom, clipped.left - bounds.left, inner);
      boolean square = true;
      for (float corner : inner) square &= corner == 0;
      if (square) return;
      rounded = new Path();
      if (!clipped.isEmpty()) rounded.addRoundRect(clipped, inner, Path.Direction.CW);
    }

    void clip(Canvas canvas) {
      if (rounded != null) canvas.clipPath(rounded);
      else canvas.clipRect(clipped);
    }

    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
  }

  // the background color where it does not fill the box
  private static final class Fill extends Layer {
    Fill(double[] values, int clip, Path glyphs) { super(values, clip, glyphs); }

    void setColor(int color) {
      if (paint.getColor() == color) return;
      paint.setColor(color);
      invalidateSelf();
    }

    @Override public void draw(Canvas canvas) {
      int restore = canvas.save();
      clip(canvas);
      if (glyphs != null) canvas.drawPath(glyphs, paint);
      else canvas.drawRect(clipped, paint);
      canvas.restoreToCount(restore);
    }
  }

  private static final class TileLayer extends Layer {
    private final int tile;
    private final Bitmap bitmap;
    private final PeachGradient gradient;
    private final RectF destination = new RectF();
    // the text in the one gradient tile that covers the box, or null
    private Path inTile;
    private float firstX, firstY, tileWidth, tileHeight, stepX, stepY;
    private int columns, rows;

    TileLayer(double[] values, int tile, int clip, Path glyphs, Bitmap bitmap, boolean filter,
              PeachGradient gradient) {
      super(values, clip, glyphs);
      this.tile = tile;
      this.bitmap = bitmap;
      this.gradient = gradient;
      paint.setFilterBitmap(filter);
    }

    @Override protected void onBoundsChange(Rect bounds) {
      super.onBoundsChange(bounds);
      float width = bounds.width();
      float height = bounds.height();
      if (tile < 0) {
        firstX = bounds.left;
        firstY = bounds.top;
        tileWidth = width;
        tileHeight = height;
        columns = rows = 1;
      } else {
        firstX = bounds.left + width * (float) values[tile];
        firstY = bounds.top + height * (float) values[tile + 1];
        tileWidth = width * (float) values[tile + 2];
        tileHeight = height * (float) values[tile + 3];
        columns = (int) values[tile + 4];
        rows = (int) values[tile + 5];
        stepX = width * (float) values[tile + 6];
        stepY = height * (float) values[tile + 7];
      }
      inTile = null;
      if (gradient == null) return;
      if (glyphs != null && rows == 1 && columns == 1 && firstX <= bounds.left && firstY <= bounds.top
          && firstX + tileWidth >= bounds.right && firstY + tileHeight >= bounds.bottom) {
        inTile = new Path();
        glyphs.offset(-firstX, -firstY, inTile);
      }
      Shader shader = gradient.shader(0, 0, tileWidth, tileHeight);
      paint.setColor(shader == null ? gradient.color() : Color.BLACK);
      paint.setShader(shader);
    }

    @Override public void draw(Canvas canvas) {
      int restore = canvas.save();
      clip(canvas);
      if (inTile != null) {
        canvas.translate(firstX, firstY);
        canvas.drawPath(inTile, paint);
        canvas.restoreToCount(restore);
        return;
      }
      if (glyphs != null) canvas.clipPath(glyphs);
      for (int row = 0; row < rows; row++) {
        float y = firstY + row * stepY;
        for (int column = 0; column < columns; column++) {
          float x = firstX + column * stepX;
          if (bitmap != null) {
            destination.set(x, y, x + tileWidth, y + tileHeight);
            canvas.drawBitmap(bitmap, null, destination, paint);
          } else {
            int saved = canvas.save();
            canvas.translate(x, y);
            canvas.drawRect(0, 0, tileWidth, tileHeight, paint);
            canvas.restoreToCount(saved);
          }
        }
      }
      canvas.restoreToCount(restore);
    }
  }

  private PeachBackground(Drawable[] layers, Layer[] insetLayers, Raster blended, Raster borderImage, boolean shared,
                          double[] border, ArrayList<double[]> shadows, float density) {
    super(layers);
    this.insetLayers = insetLayers;
    this.blended = blended;
    this.borderImage = borderImage;
    this.shared = shared;
    this.border = border;
    this.shadows = shadows;
    this.density = density;
  }

  void setColor(int color) {
    // the picture of blended layers holds the color
    if (blended != null) return;
    Drawable fill = getDrawable(0);
    if (fill instanceof Fill) ((Fill) fill).setColor(color);
    else ((ColorDrawable) fill).setColor(color);
  }

  void setRadii(float[] next, float density) {
    if (next != null) for (int i = 0; i < 4; i++) next[i] *= density;
    if (Arrays.equals(radii, next)) return;
    radii = next;
    updateShape(getBounds());
    invalidateSelf();
  }

  void setOutline(float width, float offset, int color, int style) {
    if (width <= 0 || Color.alpha(color) == 0) {
      if (outlinePaint != null) {
        outlinePaint = null;
        invalidateSelf();
      }
      return;
    }
    if (outlinePaint != null && outlineWidth == width && outlineOffset == offset
        && outlinePaint.getColor() == color && outlineStyle == style) return;
    if (outlinePaint == null) outlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    outlineWidth = width;
    outlineOffset = offset;
    outlineStyle = style;
    outlinePaint.setStyle(Paint.Style.STROKE);
    outlinePaint.setColor(color);
    strokeStyle(outlinePaint, style, style == DOUBLE && width >= 3 ? Math.round(width / 3) : width);
    invalidateSelf();
  }

  @Override protected void onBoundsChange(Rect bounds) {
    super.onBoundsChange(bounds);
    if (borderImage != null) borderImage.setBounds(bounds);
    updateShape(bounds);
  }

  private void updateShape(Rect bounds) {
    shape.rewind();
    if (radii != null) shape.addRoundRect(new RectF(bounds), new float[] {
        radii[0], radii[0], radii[1], radii[1], radii[2], radii[2], radii[3], radii[3]
    }, Path.Direction.CW);
    updateBorder(bounds);
    if (insetLayers != null && !bounds.isEmpty()) for (Layer layer : insetLayers) layer.round(bounds, borderCorners);
  }

  // the corners of a box inside another, each less the two edges that meet at it
  private static void insetCorners(float[] outer, float top, float right, float bottom, float left, float[] inner) {
    for (int corner = 0; corner < 4; corner++) {
      inner[corner * 2] = Math.max(0, outer[corner * 2] - (corner == 0 || corner == 3 ? left : right));
      inner[corner * 2 + 1] = Math.max(0, outer[corner * 2 + 1] - (corner < 2 ? top : bottom));
    }
  }

  private void updateBorder(Rect bounds) {
    borderPaths = null;
    borderPaints = null;
    ringPaint = null;
    contentClip = null;
    paddingBox.setEmpty();
    if (bounds.isEmpty()) return;
    float[] widths = new float[4];
    if (border != null) for (int side = 0; side < 4; side++) widths[side] = (float) border[side] * density;
    RectF outer = borderBox;
    outer.set(bounds);
    float[] corners = borderCorners;
    Arrays.fill(corners, 0);
    if (radii != null) {
      // overlapping radii shrink by one factor, as css and Skia round rects do
      float scale = Math.min(1, Math.min(
          Math.min(outer.width() / (radii[0] + radii[1]), outer.width() / (radii[3] + radii[2])),
          Math.min(outer.height() / (radii[0] + radii[3]), outer.height() / (radii[1] + radii[2]))));
      for (int corner = 0; corner < 4; corner++) corners[corner * 2] = corners[corner * 2 + 1] = radii[corner] * scale;
    }
    RectF inner = paddingBox;
    inner.set(outer.left + widths[3], outer.top + widths[0], outer.right - widths[1], outer.bottom - widths[2]);
    float[] innerCorners = paddingCorners;
    insetCorners(corners, widths[0], widths[1], widths[2], widths[3], innerCorners);
    if (border == null) return;
    contentClip = new Path();
    if (inner.width() > 0 && inner.height() > 0)
      contentClip.addRoundRect(inner, innerCorners, Path.Direction.CW);
    boolean sameWidths = widths[0] == widths[1] && widths[0] == widths[2] && widths[0] == widths[3];
    // a side without width shows no color
    int shown = 0;
    while (shown < 3 && widths[shown] <= 0) shown++;
    boolean sameColors = true;
    for (int side = shown + 1; side < 4; side++)
      sameColors &= widths[side] <= 0 || sideColor(side) == sideColor(shown);
    int style = (int) border[20];
    if (style != 0 && sameWidths && sameColors) {
      float width = widths[0];
      int lines = style == DOUBLE && width >= 3 ? 2 : 1;
      float stroke = lines == 2 ? Math.round(width / 3) : width;
      borderPaths = new Path[lines];
      borderPaints = new Paint[lines];
      for (int line = 0; line < lines; line++) {
        float inset = line == 0 ? stroke / 2 : width - stroke / 2;
        RectF centerline = new RectF(outer);
        centerline.inset(inset, inset);
        float[] curve = new float[8];
        for (int index = 0; index < 8; index++) curve[index] = Math.max(0, corners[index] - inset);
        borderPaths[line] = new Path();
        borderPaths[line].addRoundRect(centerline, curve, Path.Direction.CW);
        borderPaints[line] = new Paint(Paint.ANTI_ALIAS_FLAG);
        borderPaints[line].setStyle(Paint.Style.STROKE);
        borderPaints[line].setColor(sideColor(shown));
        strokeStyle(borderPaints[line], style, stroke);
      }
      return;
    }
    if (sameColors) {
      ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
      ringPaint.setColor(sideColor(shown));
      return;
    }
    Path ring = new Path();
    ring.addRoundRect(outer, corners, Path.Direction.CW);
    ring.op(contentClip, Path.Op.DIFFERENCE);
    float[] outside = {outer.left, outer.top, outer.right, outer.top, outer.right, outer.bottom, outer.left, outer.bottom};
    // two sides meet on the line through the corners of the border and padding boxes, which a
    // rounded corner follows past the padding box
    float reach = Math.min(outer.width() / 2 / Math.max(widths[1], widths[3]),
        outer.height() / 2 / Math.max(widths[0], widths[2]));
    float left = outer.left + widths[3] * reach, top = outer.top + widths[0] * reach;
    float right = outer.right - widths[1] * reach, bottom = outer.bottom - widths[2] * reach;
    float[] inside = {left, top, right, top, right, bottom, left, bottom};
    ArrayList<Path> paths = new ArrayList<>();
    ArrayList<Paint> paints = new ArrayList<>();
    for (int side = 0; side < 4; side++) {
      if (widths[side] <= 0) continue;
      int next = (side + 1) % 4;
      Path face = new Path();
      face.moveTo(outside[side * 2], outside[side * 2 + 1]);
      face.lineTo(outside[next * 2], outside[next * 2 + 1]);
      face.lineTo(inside[next * 2], inside[next * 2 + 1]);
      face.lineTo(inside[side * 2], inside[side * 2 + 1]);
      face.close();
      face.op(ring, Path.Op.INTERSECT);
      Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
      paint.setColor(sideColor(side));
      paths.add(face);
      paints.add(paint);
    }
    borderPaths = paths.toArray(new Path[0]);
    borderPaints = paints.toArray(new Paint[0]);
  }

  private int sideColor(int side) {
    int at = 4 + side * 4;
    return Color.argb((float) border[at + 3], (float) border[at], (float) border[at + 1], (float) border[at + 2]);
  }

  private static void strokeStyle(Paint paint, int style, float width) {
    paint.setStrokeWidth(width);
    paint.setStrokeCap(style == DOTTED ? Paint.Cap.ROUND : Paint.Cap.BUTT);
    paint.setPathEffect(style == DASHED ? new DashPathEffect(new float[] {3 * width, 3 * width}, 0)
        : style == DOTTED ? new DashPathEffect(new float[] {0, 2 * width}, 0) : null);
  }

  // a box shadow draws outside its box only, as css clips it there
  private void drawShadows(Canvas canvas) {
    Rect bounds = getBounds();
    int restore = canvas.save();
    if (radii == null) canvas.clipOutRect(bounds);
    else canvas.clipOutPath(shape);
    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    for (double[] shadow : shadows) {
      if (shadow[8] != 0) continue;
      float spread = (float) shadow[3] * density;
      float sigma = (float) shadow[2] * density;
      RectF box = new RectF(bounds);
      box.offset((float) shadow[0] * density, (float) shadow[1] * density);
      box.inset(-spread, -spread);
      paint.setColor(Color.argb((float) shadow[7], (float) shadow[4], (float) shadow[5], (float) shadow[6]));
      // skia turns a mask filter's radius into the sigma 0.57735 * radius + 0.5
      paint.setMaskFilter(sigma > 0.5f ? new BlurMaskFilter((sigma - 0.5f) / 0.57735f, BlurMaskFilter.Blur.NORMAL) : null);
      float[] corners = new float[8];
      if (radii != null) for (int corner = 0; corner < 4; corner++)
        corners[corner * 2] = corners[corner * 2 + 1] = radii[corner] == 0 ? 0 : Math.max(0, radii[corner] + spread);
      Path path = new Path();
      path.addRoundRect(box, corners, Path.Direction.CW);
      canvas.drawPath(path, paint);
    }
    canvas.restoreToCount(restore);
  }

  // an inset shadow draws inside the padding box, around its box moved by the offset and
  // shrunk by the spread, over the background and under the border
  private void drawInsetShadows(Canvas canvas) {
    if (paddingBox.isEmpty()) return;
    Path padding = new Path();
    padding.addRoundRect(paddingBox, paddingCorners, Path.Direction.CW);
    int restore = canvas.save();
    canvas.clipPath(padding);
    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    for (double[] shadow : shadows) {
      if (shadow[8] == 0) continue;
      float x = (float) shadow[0] * density, y = (float) shadow[1] * density;
      float spread = (float) shadow[3] * density;
      float sigma = (float) shadow[2] * density;
      RectF hole = new RectF(paddingBox);
      hole.offset(x, y);
      hole.inset(spread, spread);
      float[] corners = new float[8];
      for (int index = 0; index < 8; index++)
        corners[index] = paddingCorners[index] == 0 ? 0 : Math.max(0, paddingCorners[index] - spread);
      // the ring reaches past the padding box by the offset, spread and blur, so its edge never shows
      RectF reach = new RectF(paddingBox);
      float past = Math.abs(x) + Math.abs(y) + Math.abs(spread) + 3 * sigma + 1;
      reach.inset(-past, -past);
      Path ring = new Path();
      ring.setFillType(Path.FillType.EVEN_ODD);
      ring.addRect(reach, Path.Direction.CW);
      if (hole.width() > 0 && hole.height() > 0) ring.addRoundRect(hole, corners, Path.Direction.CW);
      paint.setColor(Color.argb((float) shadow[7], (float) shadow[4], (float) shadow[5], (float) shadow[6]));
      paint.setMaskFilter(sigma > 0.5f ? new BlurMaskFilter((sigma - 0.5f) / 0.57735f, BlurMaskFilter.Blur.NORMAL) : null);
      canvas.drawPath(ring, paint);
    }
    canvas.restoreToCount(restore);
  }

  @Override public void draw(Canvas canvas) {
    if (!shadows.isEmpty()) drawShadows(canvas);
    if (radii == null) {
      super.draw(canvas);
    } else {
      int restore = canvas.save();
      canvas.clipPath(shape);
      super.draw(canvas);
      canvas.restoreToCount(restore);
    }
    if (!shadows.isEmpty()) drawInsetShadows(canvas);
    if (borderPaths != null)
      for (int index = 0; index < borderPaths.length; index++) canvas.drawPath(borderPaths[index], borderPaints[index]);
    if (ringPaint != null) drawRing(canvas);
    if (borderImage != null) borderImage.draw(canvas);
    if (outlinePaint == null) return;
    float halfStroke = outlinePaint.getStrokeWidth() / 2;
    drawOutline(canvas, outlineOffset + halfStroke);
    if (outlinePaint.getStrokeWidth() < outlineWidth)
      drawOutline(canvas, outlineOffset + outlineWidth - halfStroke);
  }

  private void drawRing(Canvas canvas) {
    RectF outer = borderBox, inner = paddingBox;
    if (inner.width() <= 0 || inner.height() <= 0) {
      // the sides meet, and the shape is the border box itself
      if (radii == null) canvas.drawRect(outer, ringPaint);
      else canvas.drawPath(shape, ringPaint);
    } else if (radii != null) {
      int saved = canvas.save();
      boolean top = inner.top > outer.top, left = inner.left > outer.left;
      boolean right = inner.right < outer.right, bottom = inner.bottom < outer.bottom;
      // both curves cover the edge of a corner without a border by part, which would leave a faint line
      float[] corners = borderCorners;
      if (!top && !left) canvas.clipOutRect(outer.left, outer.top, outer.left + corners[0], outer.top + corners[0]);
      if (!top && !right) canvas.clipOutRect(outer.right - corners[2], outer.top, outer.right, outer.top + corners[2]);
      if (!bottom && !right) canvas.clipOutRect(outer.right - corners[4], outer.bottom - corners[4], outer.right, outer.bottom);
      if (!bottom && !left) canvas.clipOutRect(outer.left, outer.bottom - corners[6], outer.left + corners[6], outer.bottom);
      canvas.drawDoubleRoundRect(outer, corners, inner, paddingCorners, ringPaint);
      canvas.restoreToCount(saved);
    } else {
      if (inner.top > outer.top) canvas.drawRect(outer.left, outer.top, outer.right, inner.top, ringPaint);
      if (inner.left > outer.left) canvas.drawRect(outer.left, inner.top, inner.left, inner.bottom, ringPaint);
      if (inner.right < outer.right) canvas.drawRect(inner.right, inner.top, outer.right, inner.bottom, ringPaint);
      if (inner.bottom < outer.bottom) canvas.drawRect(outer.left, inner.bottom, outer.right, outer.bottom, ringPaint);
    }
  }

  private void drawOutline(Canvas canvas, float outset) {
    RectF contour = new RectF(getBounds());
    contour.inset(-outset, -outset);
    if (contour.isEmpty()) return;
    if (radii == null) {
      canvas.drawRect(contour, outlinePaint);
      return;
    }
    float[] corners = new float[8];
    for (int corner = 0; corner < 4; corner++) {
      float radius = radii[corner] == 0 ? 0 : Math.max(0, radii[corner] + outset);
      corners[corner * 2] = corners[corner * 2 + 1] = radius;
    }
    Path outline = new Path();
    outline.addRoundRect(contour, corners, Path.Direction.CW);
    canvas.drawPath(outline, outlinePaint);
  }

  @Override public void getOutline(Outline outline) {
    if (radii == null) outline.setRect(getBounds());
    else if (radii[0] == radii[1] && radii[0] == radii[2] && radii[0] == radii[3])
      outline.setRoundRect(getBounds(), radii[0]);
    else outline.setConvexPath(shape);
  }
}
