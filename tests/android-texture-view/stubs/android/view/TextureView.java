package android.view;

import android.content.Context;
import android.graphics.SurfaceTexture;

// Android's own steps around a frame: a draw takes one only once the update listener heard of it
public class TextureView extends View {
  public interface SurfaceTextureListener {
    void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height);
    void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height);
    boolean onSurfaceTextureDestroyed(SurfaceTexture texture);
    void onSurfaceTextureUpdated(SurfaceTexture texture);
  }

  private final SurfaceTexture.OnFrameAvailableListener updateListener = texture -> {
    updateLayer = true;
    invalidate();
  };
  private SurfaceTexture surface;
  private SurfaceTextureListener listener;
  private boolean layer, updateLayer, updateSurface, picture;

  public TextureView(Context context) { super(context); }
  public void setOpaque(boolean opaque) {}
  public boolean isAvailable() { return surface != null; }
  public SurfaceTexture getSurfaceTexture() { return surface; }
  public SurfaceTextureListener getSurfaceTextureListener() { return listener; }
  public void setSurfaceTextureListener(SurfaceTextureListener next) { listener = next; }

  public void setSurfaceTexture(SurfaceTexture next) {
    surface = next;
    updateSurface = true;
  }

  // whether the window's last draw had a frame of this view's to show
  public boolean hasPicture() { return picture; }

  @Override protected void destroyHardwareResources() { layer = false; }

  @Override protected void draw() {
    if (!layer) {
      layer = true;
      picture = false;
      boolean created = surface == null;
      if (created) surface = new SurfaceTexture(false);
      surface.setOnFrameAvailableListener(updateListener, null);
      if (created) listener.onSurfaceTextureAvailable(surface, getWidth(), getHeight());
    }
    if (updateSurface) {
      updateSurface = false;
      updateLayer = true;
    }
    if (!updateLayer) return;
    updateLayer = false;
    surface.takeFrame();
    picture = true;
    listener.onSurfaceTextureUpdated(surface);
  }

  @Override protected void onVisibilityChanged(View changed, int visibility) {
    if (surface == null) return;
    if (visibility == VISIBLE) {
      if (layer) surface.setOnFrameAvailableListener(updateListener, null);
      updateLayer = true;
      invalidate();
    } else surface.setOnFrameAvailableListener(null);
  }

  @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
    if (surface == null) return;
    updateLayer = true;
    listener.onSurfaceTextureSizeChanged(surface, width, height);
  }

  @Override protected void onDetachedFromWindow() {
    layer = false;
    if (surface == null) return;
    listener.onSurfaceTextureDestroyed(surface);
    surface = null;
  }
}
