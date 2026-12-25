package dev.peach.core;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ComposeShader;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.view.View;
import java.nio.DoubleBuffer;
import java.util.Arrays;
import java.util.function.Consumer;

// what css does to a view once it is drawn: it blurs it, clips it to its clip-path, then masks it
final class PeachEffects {
  // a view of one's own, which draws itself through its clip and its mask. a platform's control takes
  // them as a picture behind it
  interface SelfDrawn { void setEffects(PeachEffects effects); }

  private static final int CUTS = 2;
  private static final int GRADIENT_MASK = 12;
  // how a mask meets those below it, as mask-composite says
  private static final BlendMode[] COMPOSITES = {BlendMode.SRC_OVER, BlendMode.SRC_OUT, BlendMode.SRC_IN, BlendMode.XOR};
  private static final int MOVE = 0;
  private static final int LINE = 1;
  private static final int QUAD = 2;
  private static final int CUBIC = 3;
  private static final int ROUND = 5;
  private static final float LONGEST = 4096;
  private static final Rect NOWHERE = new Rect();
  // the clip-path leaves nothing of the view
  private static final PeachEffects NOTHING = new PeachEffects(new double[CUTS], 0, 0, false);

  // the blur's standard deviation, then a number for a mask that takes a picture, 0 without one, then
  // each path that clips and each gradient that masks; null without any
  private static native double[] read(long core, long node, boolean pictured);
  private static native void mask(long core, long node, Bitmap bitmap);

  private final double[] values;
  private final int width, height;
  private final boolean drawn;
  private Path clip;
  private Paint mask;
  private boolean drawing;
  // what shows of the view, as the alpha of a picture as large as it, and whether the clip is in it
  private Bitmap cover;
  private boolean coverClips;

  private PeachEffects(double[] values, int width, int height, boolean drawn) {
    this.values = values;
    this.width = width;
    this.height = height;
    this.drawn = drawn;
  }

  // a clip-path or a mask, which a drawn scroller's surface applies itself
  boolean cuts() { return this == NOTHING || values[1] != 0 || values.length > CUTS; }

  // gives the view its effects and returns them, null without any
  static PeachEffects apply(PeachEffects previous, View view, long core, long node, boolean affected,
                            boolean clippedAway, boolean drawn, int width, int height, float density) {
    SelfDrawn self = view instanceof SelfDrawn ? (SelfDrawn) view : null;
    PeachEffects next = null;
    if (clippedAway) next = NOTHING;
    else if (affected) {
      double[] values = read(core, node, self == null);
      if (values != null && previous != null && previous.drawn == drawn && previous.width == width
          && previous.height == height && Arrays.equals(previous.values, values)) return previous;
      if (values != null) next = new PeachEffects(values, width, height, drawn);
    }
    if (next == previous) return previous;
    RenderEffect effect = next == null ? null : next.prepare(previous, core, node, self != null, density);
    if (self != null) self.setEffects(next == NOTHING || next != null && (next.clip != null || next.mask != null) ? next : null);
    else if ((next == NOTHING) != (previous == NOTHING)) view.setClipBounds(next == NOTHING ? NOWHERE : null);
    if (effect != null || previous != null) view.setRenderEffect(effect);
    return next;
  }

  // draws the view's content through the clip and the mask. a view that draws its children by themselves
  // comes here again from within
  void draw(Canvas canvas, View view, Consumer<Canvas> content) {
    if (this == NOTHING) return;
    if (drawing) {
      content.accept(canvas);
      return;
    }
    // the canvas has moved with the view's scroll, and the box has not
    int x = view.getScrollX(), y = view.getScrollY();
    int saved = canvas.save();
    canvas.translate(x, y);
    if (clip != null) canvas.clipPath(clip);
    if (mask != null) {
      canvas.clipRect(0, 0, width, height);
      canvas.saveLayer(0, 0, width, height, null);
    }
    canvas.translate(-x, -y);
    drawing = true;
    content.accept(canvas);
    drawing = false;
    if (mask != null) {
      canvas.translate(x, y);
      canvas.drawRect(0, 0, width, height, mask);
    }
    canvas.restoreToCount(saved);
  }

  // what the view's own canvas does not do: a blur, which spreads past the box and so past a clip of the
  // canvas, and all that css does to a platform's control
  private RenderEffect prepare(PeachEffects previous, long core, long node, boolean self, float density) {
    // hwui turns a blur effect's radius into the sigma 0.57735 * radius + 0.5
    float sigma = (float) values[0] * density;
    RenderEffect effect = sigma > 0.5f ? RenderEffect.createBlurEffect((sigma - 0.5f) / 0.57735f,
        (sigma - 0.5f) / 0.57735f, Shader.TileMode.DECAL) : null;
    if (drawn) return effect;
    boolean pictured = values[1] != 0;
    Path path = null;
    Shader gradients = null;
    for (int index = CUTS; index < values.length;) {
      int kind = (int) values[index];
      int end = index + 2 + (int) values[index + 1];
      if (kind == GRADIENT_MASK) gradients = maskOver(gradients, index + 2, end);
      else {
        Path next = path(values, index + 2, end);
        if (path == null) path = next;
        else path.op(next, Path.Op.INTERSECT);
      }
      index = end;
    }
    if (self && effect == null) {
      clip = path;
      if (pictured) {
        cover(previous, core, node, null);
        gradients = new BitmapShader(cover, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        Matrix matrix = new Matrix();
        matrix.setScale(width / (float) cover.getWidth(), height / (float) cover.getHeight());
        gradients.setLocalMatrix(matrix);
      }
      if (gradients != null) {
        mask = new Paint(Paint.FILTER_BITMAP_FLAG);
        mask.setShader(gradients);
        mask.setBlendMode(BlendMode.DST_IN);
      }
      return null;
    }
    if ((!pictured && path == null) || width <= 0 || height <= 0) return effect;
    cover(previous, core, node, path);
    RenderEffect covers = RenderEffect.createBitmapEffect(cover,
        new Rect(0, 0, cover.getWidth(), cover.getHeight()), new Rect(0, 0, width, height));
    return RenderEffect.createBlendModeEffect(
        effect == null ? RenderEffect.createOffsetEffect(0, 0) : effect, covers, BlendMode.DST_IN);
  }

  // one more gradient over the masks below it: how it meets them, four numbers of the box, the gradient,
  // then the tile it fills, which covers the box
  private Shader maskOver(Shader below, int index, int end) {
    int tile = end - 8;
    int stops = (int) values[index + 9];
    PeachGradient gradient = new PeachGradient(values, index + 5, tile - index - 10 - stops * 5 == 1);
    Shader shader = gradient.shader(width * (float) values[tile], height * (float) values[tile + 1],
        width * (float) values[tile + 2], height * (float) values[tile + 3]);
    if (shader == null)
      shader = new LinearGradient(0, 0, 1, 0, gradient.color(), gradient.color(), Shader.TileMode.CLAMP);
    return below == null ? shader : new ComposeShader(below, shader, COMPOSITES[(int) values[index]]);
  }

  private void cover(PeachEffects previous, long core, long node, Path path) {
    coverClips = path != null;
    cover = previous != null && previous.covers(this) ? previous.cover : draw(core, node, path);
  }

  private boolean covers(PeachEffects next) {
    return cover != null && width == next.width && height == next.height && values[1] == next.values[1]
        && coverClips == next.coverClips && (!coverClips || cutWords().equals(next.cutWords()));
  }

  private DoubleBuffer cutWords() { return DoubleBuffer.wrap(values, CUTS, values.length - CUTS); }

  private Bitmap draw(long core, long node, Path path) {
    Bitmap bitmap = bitmap(width, height);
    if (values[1] != 0) mask(core, node, bitmap);
    else bitmap.eraseColor(Color.WHITE);
    if (path != null) {
      Canvas canvas = new Canvas(bitmap);
      canvas.scale(bitmap.getWidth() / (float) width, bitmap.getHeight() / (float) height);
      Paint outside = new Paint(Paint.ANTI_ALIAS_FLAG);
      outside.setBlendMode(BlendMode.CLEAR);
      path.toggleInverseFillType();
      canvas.drawPath(path, outside);
    }
    return bitmap;
  }

  // a picture of a box, no larger than a texture can be
  static Bitmap bitmap(int width, int height) {
    float scale = Math.min(1, LONGEST / Math.max(width, height));
    Bitmap bitmap = Bitmap.createBitmap(side(width, scale), side(height, scale), Bitmap.Config.ARGB_8888);
    bitmap.setDensity(Bitmap.DENSITY_NONE);
    return bitmap;
  }

  private static int side(int length, float scale) { return Math.max(1, Math.round(length * scale)); }

  // a path of the core's: whether it fills even-odd, then its verbs with their points in pixels, or a round
  // rectangle's edges and corners
  static Path path(double[] values, int index, int end) {
    Path path = new Path();
    if (values[index++] != 0) path.setFillType(Path.FillType.EVEN_ODD);
    if (index < end && values[index] == ROUND) {
      float[] corners = new float[8];
      for (int corner = 0; corner < 8; corner++) corners[corner] = (float) values[index + 5 + corner];
      path.addRoundRect((float) values[index + 1], (float) values[index + 2], (float) values[index + 3],
          (float) values[index + 4], corners, Path.Direction.CW);
      return path;
    }
    while (index < end) {
      int verb = (int) values[index++];
      if (verb == MOVE) path.moveTo((float) values[index], (float) values[index + 1]);
      else if (verb == LINE) path.lineTo((float) values[index], (float) values[index + 1]);
      else if (verb == QUAD) path.quadTo((float) values[index], (float) values[index + 1],
          (float) values[index + 2], (float) values[index + 3]);
      else if (verb == CUBIC) path.cubicTo((float) values[index], (float) values[index + 1],
          (float) values[index + 2], (float) values[index + 3], (float) values[index + 4], (float) values[index + 5]);
      else path.close();
      index += verb <= LINE ? 2 : verb == QUAD ? 4 : verb == CUBIC ? 6 : 0;
    }
    return path;
  }
}
