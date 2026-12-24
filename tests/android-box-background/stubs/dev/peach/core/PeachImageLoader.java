package dev.peach.core;

import android.graphics.Bitmap;
import java.util.ArrayList;
import java.util.function.Consumer;

// notes what each box asks for, and decodes nothing
final class PeachImageLoader {
  static final class Picture {}

  static final class Size {
    final float width;

    Size(float width) { this.width = width; }
  }

  final class ShownPicture {
    Size asked;
    boolean ended;

    ShownPicture(Consumer<Bitmap> changed) { shown.add(this); }
    void show(Size size) { asked = size; }
    void end() { ended = true; }
  }

  final ArrayList<ShownPicture> shown = new ArrayList<>();

  Size size(Picture picture, float width, float height, float zoom) { return new Size(width * zoom); }
  Size ownSize(Picture picture) { return new Size(1); }
}
