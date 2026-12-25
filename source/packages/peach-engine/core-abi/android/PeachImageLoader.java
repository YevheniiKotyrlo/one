package dev.peach.core;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.util.Base64;
import android.util.DisplayMetrics;
import android.util.LruCache;
import android.util.SparseArray;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.json.JSONException;
import org.json.JSONObject;

// fetches an app's images. a small one is decoded as it loads, and a larger one at the size it is shown
final class PeachImageLoader {
  private static final int KEPT_PREFETCHES = 16 * 1024 * 1024;
  // the most pixels a picture is decoded to. android refuses to draw one of a little more
  private static final double MOST = 4096 * 4096;
  // the pixels from which a picture is decoded at the size it is shown, and kept once nothing shows it. the load decodes
  // a smaller one whole, so it shows in the frame that lays it out
  private static final int LARGE = 512 * 512;
  // the pixels from which the load leaves an svg undrawn, since one's drawing can take longer than a bitmap's decode
  private static final int LARGE_SVG = 256 * 256;
  // an svg's parse takes about this many times its text
  private static final int SVG_PARSE_COST = 8;

  interface Listener {
    void finish(int request, int width, int height, String error);
  }

  private interface Decode<T> {
    T run(InputStream input) throws IOException;
  }

  // an image's address. a data: one holds the image, so a few of its letters make the hash and not all of them
  static final class Address {
    private static final int HASHED = 64;
    final byte[] letters;
    private final int hash;

    Address(byte[] letters) {
      this.letters = letters;
      int hash = letters.length;
      for (int at = 0, step = letters.length / HASHED + 1; at < letters.length; at += step)
        hash = 31 * hash + letters[at];
      this.hash = hash;
    }

    Address(String address) { this(address.getBytes(StandardCharsets.UTF_8)); }

    @Override public boolean equals(Object value) {
      return value instanceof Address && hash == ((Address) value).hash
          && Arrays.equals(letters, ((Address) value).letters);
    }

    @Override public int hashCode() { return hash; }
  }

  // an image as it was fetched, with the size of its own. a small one android decodes is its bitmap alone
  static final class Picture {
    private static final AtomicInteger made = new AtomicInteger();
    // names it among the decodes, which outlive it
    private final int id = made.incrementAndGet();
    final byte[] encoded;
    final int width, height;
    // one with frames, which each element plays on its own
    final boolean animated;
    // one the core parses and draws, since android cannot decode it
    final boolean svg;
    private boolean kept;
    // a small one's bitmap at its own size
    private Bitmap small;
    private Size smallSize;
    // the bitmap decoded last, which a new element shows until it has its own
    private WeakReference<Bitmap> latest = new WeakReference<>(null);
    private Size latestSize;

    Picture(byte[] encoded, int width, int height, boolean animated, boolean svg) {
      this.encoded = encoded;
      this.width = width;
      this.height = height;
      this.animated = animated;
      this.svg = svg;
    }

    private void small(Size size, Bitmap bitmap) {
      smallSize = size;
      small = bitmap;
    }

    private void decoded(Size size, Bitmap bitmap) {
      latestSize = size;
      latest = new WeakReference<>(bitmap);
    }
  }

  // an image fetched ahead of its element, with a bitmap to show at once
  private static final class Prefetched {
    final Picture picture;
    final byte[] encoded;
    final Bitmap bitmap;

    Prefetched(LoadedPicture loaded, byte[] encoded, Bitmap bitmap) {
      picture = loaded.dropParse();
      this.encoded = encoded;
      this.bitmap = bitmap;
    }

    int bytes() { return encoded.length + (bitmap == null ? 0 : bitmap.getAllocationByteCount()); }
  }

  // what a resource takes from its load. no picture when neither android nor the core can read the bytes
  static final class LoadedPicture {
    final Picture picture;
    final byte[] encoded;
    // an svg's parse, which the core owns once imageReady returns
    final long svg;
    // the memory the core holds for it, which lets it keep the picture once nothing shows it. none where the address
    // may name another image by then
    final long bytes;

    LoadedPicture(Picture picture, byte[] encoded, long svg, long bytes) {
      this.picture = picture;
      this.svg = svg;
      this.bytes = bytes;
      this.encoded = picture != null && picture.animated ? null : encoded;
    }

    // for a caller with no use for the parse
    Picture dropParse() {
      if (svg != 0) PeachVector.releaseSvg(svg);
      return picture;
    }
  }

  // the pixels a picture is decoded to, and the css pixels an svg lays itself out in
  static final class Size {
    private final int picture;
    private final int width, height;
    private final float layoutWidth, layoutHeight;

    private Size(Picture picture, float width, float height, float layoutWidth, float layoutHeight) {
      double scale = Math.min(1, Math.sqrt(MOST / (width * height)));
      this.picture = picture.id;
      this.width = (int) Math.max(1, Math.round(width * scale));
      this.height = (int) Math.max(1, Math.round(height * scale));
      this.layoutWidth = layoutWidth;
      this.layoutHeight = layoutHeight;
    }

    // no fewer pixels than the size asked for, and no more than twice as many each way
    private boolean serves(Size asked) {
      return layoutWidth == asked.layoutWidth && layoutHeight == asked.layoutHeight
          && width >= asked.width && width <= 2 * asked.width
          && height >= asked.height && height <= 2 * asked.height;
    }

    private long pixels() { return (long) width * height; }

    private boolean fits(Bitmap bitmap) {
      return shapedAs(bitmap) && width <= bitmap.getWidth() && height <= bitmap.getHeight();
    }

    // whether a bitmap of the picture can stand in while this size is decoded. an svg laid out in another shape is
    // another drawing
    private boolean shapedAs(Bitmap bitmap) {
      float shape = (float) width / height, other = (float) bitmap.getWidth() / bitmap.getHeight();
      return Math.abs(shape - other) < .02f * shape;
    }

    @Override public boolean equals(Object value) {
      if (!(value instanceof Size)) return false;
      Size other = (Size) value;
      return width == other.width && height == other.height && layoutWidth == other.layoutWidth
          && layoutHeight == other.layoutHeight && picture == other.picture;
    }

    @Override public int hashCode() { return Objects.hash(picture, width, height, layoutWidth, layoutHeight); }
  }

  // one decode, for every element that waits for it
  private static final class Waiting {
    final ArrayList<Consumer<Bitmap>> elements = new ArrayList<>();
    Future<?> task;
  }

  // a picture in one element, decoded again once the size it is shown at asks for more pixels, or for half as many.
  // one decode at a time, so an element that grows asks for its last size and not for each on the way
  final class ShownPicture {
    private final Consumer<Bitmap> changed;
    private Picture picture;
    private Size drawn, asked;
    private Runnable decoding;

    ShownPicture(Consumer<Bitmap> changed) { this.changed = changed; }

    void show(Picture picture, Size size) {
      this.picture = picture;
      asked = size;
      if (decoding != null || (drawn != null && drawn.serves(size))) return;
      Bitmap latest = picture.latest.get(), small = picture.small;
      if (small != null && picture.smallSize.serves(size)) {
        take(picture.smallSize, small);
        return;
      }
      if (latest != null && picture.latestSize.serves(size)) {
        take(picture.latestSize, latest);
        return;
      }
      Bitmap kept = decoded.get(size);
      if (kept != null) {
        take(size, kept);
        return;
      }
      Bitmap meanwhile = latest != null ? latest : small;
      if (drawn == null && meanwhile != null && size.shapedAs(meanwhile)) changed.accept(meanwhile);
      decoding = decode(picture, size, bitmap -> {
        decoding = null;
        // one that fails leaves the bitmap of another size
        if (bitmap != null || drawn == null) changed.accept(bitmap);
        drawn = size;
        show(this.picture, asked);
      });
    }

    private void take(Size size, Bitmap bitmap) {
      drawn = size;
      changed.accept(bitmap);
    }

    // the element shows another picture, or none
    void end() {
      if (decoding != null) decoding.run();
      decoding = null;
      picture = null;
      drawn = asked = null;
    }
  }

  private final Context context;
  private final String builtIn;
  private final Listener listener;
  private final DisplayMetrics metrics;
  private final Handler main = new Handler(Looper.getMainLooper());
  // as many as a browser opens to one host
  private final ExecutorService fetching = threads(6, Process.THREAD_PRIORITY_DEFAULT);
  // two cores stay with the threads that draw, and these are below them, though above android's background group,
  // which gets only the small cores
  private final ExecutorService decoders =
      threads(Math.max(2, Math.min(6, Runtime.getRuntime().availableProcessors() - 2)),
          Process.THREAD_PRIORITY_BACKGROUND + Process.THREAD_PRIORITY_MORE_FAVORABLE);
  private final SparseArray<Future<?>> pending = new SparseArray<>();
  private final HashMap<Size, Waiting> waiting = new HashMap<>();
  private boolean closed;
  private final LruCache<Address, Prefetched> prefetched = new LruCache<Address, Prefetched>(KEPT_PREFETCHES) {
    @Override protected int sizeOf(Address address, Prefetched image) { return address.letters.length + image.bytes(); }
  };
  // the bitmaps of kept pictures shown last, a screen of them, for the rows a scroller brings back
  private final LruCache<Size, Bitmap> decoded;

  PeachImageLoader(Context context, Listener listener) {
    this.context = context.getApplicationContext();
    builtIn = Uri.fromFile(PeachActivity.builtInAssets(context)) + "/";
    this.listener = listener;
    metrics = context.getResources().getDisplayMetrics();
    decoded = new LruCache<Size, Bitmap>(4 * metrics.widthPixels * metrics.heightPixels) {
      @Override protected int sizeOf(Size size, Bitmap bitmap) { return bitmap.getAllocationByteCount(); }
    };
  }

  private static ExecutorService threads(int count, int priority) {
    return Executors.newFixedThreadPool(count, work -> new Thread(() -> {
      Process.setThreadPriority(priority);
      work.run();
    }, "peach-image"));
  }

  boolean isCached(String source) { return prefetched.get(new Address(source)) != null; }

  // fetches an image: null when it is at hand and loaded has it, else what ends the load
  Runnable load(Address address, Consumer<LoadedPicture> loaded) {
    Prefetched ahead = prefetched.get(address);
    if (ahead != null && !ahead.picture.svg) {
      loaded.accept(loaded(address, ahead.picture, ahead.encoded, 0));
      return null;
    }
    boolean[] ended = new boolean[1];
    Future<?> task = fetching.submit(() -> {
      LoadedPicture image;
      try {
        image = read(address, ahead != null ? ahead.encoded : fetch(address, new JSONObject()));
      } catch (IOException | IllegalArgumentException | SecurityException error) {
        image = null;
      }
      LoadedPicture result = image;
      main.post(() -> {
        if (closed || ended[0]) {
          if (result != null) result.dropParse();
          return;
        }
        loaded.accept(result);
      });
    });
    return () -> {
      ended[0] = true;
      task.cancel(true);
    };
  }

  void prefetch(String source) {
    if (closed || source == null || source.isEmpty()) return;
    Address address = new Address(source);
    if (prefetched.get(address) != null) return;
    fetching.execute(() -> {
      if (closed || prefetched.get(address) != null) return;
      try {
        Prefetched image = ahead(address, new JSONObject());
        if (image != null && !closed && !Thread.currentThread().isInterrupted()) prefetched.put(address, image);
      } catch (IOException | IllegalArgumentException | SecurityException ignored) {}
    });
  }

  // null when nothing can read it. nobody knows yet how large it is shown, and few are wider than the screen
  private Prefetched ahead(Address address, JSONObject headers) throws IOException {
    byte[] encoded = fetch(address, headers);
    LoadedPicture loaded = read(address, encoded);
    Picture picture = loaded.picture;
    if (picture == null) return null;
    Bitmap bitmap = picture.small;
    if (bitmap == null && !picture.animated && !picture.svg) {
      Size size = size(picture, metrics.widthPixels, 0, 1);
      if (4 * size.pixels() <= KEPT_PREFETCHES / 2) bitmap = bitmap(picture, size);
      if (bitmap != null) picture.decoded(size, bitmap);
    }
    return new Prefetched(loaded, encoded, bitmap);
  }

  // the size that covers an area of this many pixels, drawn this many times larger. a picture has no more than its
  // own pixels, an svg as many as it is asked for, and a small one is drawn anew only for more
  Size size(Picture picture, float width, float height, float zoom) {
    if (picture.svg) {
      Size asked = new Size(picture, width * zoom, height * zoom, width / metrics.density, height / metrics.density);
      return picture.small != null && asked.fits(picture.small) ? picture.smallSize : asked;
    }
    if (picture.small != null) return picture.smallSize;
    float scale = Math.min(1, zoom * Math.max(width / picture.width, height / picture.height));
    return new Size(picture, picture.width * scale, picture.height * scale, 0, 0);
  }

  // the size of a picture's own, which one drawn pixel by pixel takes
  Size ownSize(Picture picture) {
    return picture.svg ? size(picture, picture.width * metrics.density, picture.height * metrics.density, 1)
        : new Size(picture, picture.width, picture.height, 0, 0);
  }

  // gives the picture at a size, or null once it cannot be decoded. ends with the runnable it returns
  private Runnable decode(Picture picture, Size size, Consumer<Bitmap> display) {
    Waiting decode = waiting.computeIfAbsent(size, missing -> new Waiting());
    decode.elements.add(display);
    if (decode.task == null) decode.task = decoders.submit(() -> {
      Bitmap bitmap = bitmap(picture, size);
      main.post(() -> {
        if (closed) return;
        waiting.remove(size, decode);
        if (bitmap != null) {
          if (picture.kept) decoded.put(size, bitmap);
          picture.decoded(size, bitmap);
        }
        for (Consumer<Bitmap> element : decode.elements) element.accept(bitmap);
      });
    });
    return () -> {
      if (!decode.elements.remove(display) || !decode.elements.isEmpty()) return;
      waiting.remove(size, decode);
      decode.task.cancel(false);
    };
  }

  // gives an animated picture's frames to one element, or null where they cannot be decoded. ends with the runnable
  // it returns
  Runnable play(Picture picture, Consumer<Drawable> display) {
    Size size = ownSize(picture);
    boolean[] ended = new boolean[1];
    Future<?> task = decoders.submit(() -> {
      Drawable decoded;
      try {
        decoded = ImageDecoder.decodeDrawable(source(picture.encoded),
            (decoder, info, from) -> decoder.setTargetSize(size.width, size.height));
      } catch (IOException error) {
        decoded = null;
      }
      Drawable frames = decoded;
      main.post(() -> {
        if (!closed && !ended[0]) display.accept(frames);
      });
    });
    return () -> {
      ended[0] = true;
      task.cancel(false);
    };
  }

  // the elements on screen keep what they show
  void trim() { decoded.evictAll(); }

  void request(int id, String source, String serializedHeaders, boolean prefetch) {
    if (closed) throw new IllegalStateException("Android image loader is closed");
    JSONObject headers;
    try {
      headers = new JSONObject(serializedHeaders);
    } catch (JSONException error) {
      throw new IllegalArgumentException("Invalid Android image request headers", error);
    }
    Address address = new Address(source);
    pending.put(id, fetching.submit(() -> {
      Prefetched cached = headers.length() == 0 ? prefetched.get(address) : null;
      if (cached != null) {
        complete(id, cached.picture.width, cached.picture.height, null);
        return;
      }
      try {
        if (prefetch) {
          Prefetched image = ahead(address, headers);
          if (image == null) throw new IOException("Android could not decode the image");
          if (!Thread.currentThread().isInterrupted()) prefetched.put(address, image);
          complete(id, image.picture.width, image.picture.height, null);
        } else {
          BitmapFactory.Options options = new BitmapFactory.Options();
          options.inJustDecodeBounds = true;
          decode(address, headers, input -> BitmapFactory.decodeStream(input, null, options));
          if (options.outWidth <= 0 || options.outHeight <= 0)
            throw new IOException("Android could not decode the image");
          complete(id, options.outWidth, options.outHeight, null);
        }
      } catch (IOException | IllegalArgumentException | SecurityException error) {
        complete(id, 0, 0, "Android could not load the image");
      }
    }));
  }

  void abort(int request) {
    Future<?> task = pending.get(request);
    if (task == null) return;
    pending.remove(request);
    task.cancel(true);
  }

  void close() {
    closed = true;
    int[] cancelled = new int[pending.size()];
    for (int i = 0; i < cancelled.length; i++) {
      cancelled[i] = pending.keyAt(i);
      pending.valueAt(i).cancel(true);
    }
    pending.clear();
    fetching.shutdownNow();
    decoders.shutdownNow();
    waiting.clear();
    prefetched.evictAll();
    decoded.evictAll();
    for (int id : cancelled) listener.finish(id, 0, 0, "Android image request was cancelled");
  }

  private void complete(int request, int width, int height, String error) {
    main.post(() -> {
      if (pending.get(request) == null) return;
      pending.remove(request);
      listener.finish(request, width, height, error);
    });
  }

  private byte[] fetch(Address address, JSONObject headers) throws IOException {
    byte[] data = dataBytes(address.letters);
    return data != null ? data : decode(address, headers, PeachImageLoader::readAll);
  }

  private <T> T decode(Address address, JSONObject headers, Decode<T> decoder) throws IOException {
    byte[] data = dataBytes(address.letters);
    if (data != null) return decoder.run(new ByteArrayInputStream(data));
    String source = new String(address.letters, StandardCharsets.UTF_8);
    Uri uri = source.startsWith("/") ? Uri.fromFile(new File(source)) : Uri.parse(source);
    String scheme = uri.getScheme();
    if ("http".equals(scheme) || "https".equals(scheme)) {
      HttpURLConnection connection = (HttpURLConnection) new URL(source).openConnection();
      try {
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(15000);
        for (Iterator<String> keys = headers.keys(); keys.hasNext();) {
          String name = keys.next();
          connection.setRequestProperty(name, headers.optString(name));
        }
        try (InputStream input = connection.getInputStream()) {
          return decoder.run(input);
        }
      } finally {
        connection.disconnect();
      }
    }
    if ("file".equals(scheme) || "content".equals(scheme) || "android.resource".equals(scheme)) {
      try (InputStream input = context.getContentResolver().openInputStream(uri)) {
        if (input == null) throw new IOException("Android could not open the image");
        return decoder.run(input);
      }
    }
    throw new IOException("Unsupported Android image source");
  }

  // what a decode knows before it reads a pixel, which android tells only from inside it
  private static final class Header extends RuntimeException {
    final int width, height;
    final boolean animated;

    Header(ImageDecoder.ImageInfo info) {
      super(null, null, false, false);
      width = info.getSize().getWidth();
      height = info.getSize().getHeight();
      animated = info.isAnimated();
    }
  }

  private static ImageDecoder.Source source(byte[] encoded) {
    return ImageDecoder.createSource(ByteBuffer.wrap(encoded));
  }

  private Picture picture(byte[] encoded) throws IOException {
    try {
      Bitmap small = unscaled(ImageDecoder.decodeBitmap(source(encoded), (decoder, info, from) -> {
        if (info.isAnimated() || (long) info.getSize().getWidth() * info.getSize().getHeight() >= LARGE)
          throw new Header(info);
      }));
      Picture picture = new Picture(null, small.getWidth(), small.getHeight(), false, false);
      picture.small(ownSize(picture), small);
      return picture;
    } catch (Header header) {
      return new Picture(encoded, header.width, header.height, header.animated, false);
    }
  }

  // the core parses and draws what android cannot decode, an svg
  private LoadedPicture read(Address address, byte[] encoded) throws IOException {
    try {
      return loaded(address, picture(encoded), encoded, 0);
    } catch (ImageDecoder.DecodeException undecodable) {
      long svg = PeachVector.decodeSvg(encoded, address.letters);
      if (svg == 0) return loaded(address, null, encoded, 0);
      int[] size = PeachVector.svgSize(svg);
      Picture picture = new Picture(encoded, size[0], size[1], false, true);
      Size own = ownSize(picture);
      if (own.pixels() < LARGE_SVG) picture.small(own, drawn(svg, own));
      return loaded(address, picture, encoded, svg);
    }
  }

  private LoadedPicture loaded(Address address, Picture picture, byte[] encoded, long svg) {
    long bytes = 0;
    if (picture != null && ownSize(picture).pixels() >= LARGE && lasts(address)) {
      picture.kept = true;
      bytes = address.letters.length + (picture.svg ? 1L + SVG_PARSE_COST : 1L) * encoded.length;
    }
    return new LoadedPicture(picture, encoded, svg, bytes);
  }

  // whether the address keeps its image. a file of the app's own can be written again under its name, and one of the
  // build's is named by its digest
  private boolean lasts(Address address) {
    return starts(address.letters, "data:") || starts(address.letters, "http:") || starts(address.letters, "https:")
        || starts(address.letters, builtIn);
  }

  private static Bitmap bitmap(Picture picture, Size size) {
    if (picture.svg) {
      // the core's own parse is the main thread's
      long svg = PeachVector.decodeSvg(picture.encoded, null);
      if (svg == 0) return null;
      try {
        return drawn(svg, size);
      } finally {
        PeachVector.releaseSvg(svg);
      }
    }
    try {
      return unscaled(ImageDecoder.decodeBitmap(source(picture.encoded),
          (decoder, info, from) -> decoder.setTargetSize(size.width, size.height)));
    } catch (IOException error) {
      return null;
    }
  }

  private static Bitmap drawn(long svg, Size size) {
    Bitmap bitmap = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888);
    if (!PeachVector.drawSvg(svg, size.layoutWidth, size.layoutHeight, bitmap)) return null;
    bitmap.prepareToDraw();
    return unscaled(bitmap);
  }

  // its pixels are the screen's, so nothing scales them by a density
  private static Bitmap unscaled(Bitmap bitmap) {
    bitmap.setDensity(Bitmap.DENSITY_NONE);
    return bitmap;
  }

  private static byte[] readAll(InputStream input) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    byte[] buffer = new byte[16384];
    int count;
    while ((count = input.read(buffer)) != -1) bytes.write(buffer, 0, count);
    return bytes.toByteArray();
  }

  // the image a data: address holds, null for any other address
  private static byte[] dataBytes(byte[] address) {
    if (!starts(address, "data:")) return null;
    int comma = 5;
    while (comma < address.length && address[comma] != ',') comma++;
    if (comma == address.length) throw new IllegalArgumentException("Invalid Android image data URL");
    int from = comma + 1, length = address.length - from;
    return comma >= 7 && holds(address, comma - 7, ";base64") ? Base64.decode(address, from, length, Base64.DEFAULT)
        : Uri.decode(new String(address, from, length, StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8);
  }

  private static boolean starts(byte[] letters, String text) { return holds(letters, 0, text); }

  private static boolean holds(byte[] letters, int from, String text) {
    if (from + text.length() > letters.length) return false;
    for (int at = 0; at < text.length(); at++) if (letters[from + at] != text.charAt(at)) return false;
    return true;
  }
}
