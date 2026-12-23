package android.view;

import android.content.Context;
import android.graphics.SurfaceTexture;

public class TextureView extends View {
  public interface SurfaceTextureListener {
    void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height);
    void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height);
    boolean onSurfaceTextureDestroyed(SurfaceTexture texture);
    void onSurfaceTextureUpdated(SurfaceTexture texture);
  }

  private SurfaceTexture surface;
  private SurfaceTextureListener listener;

  public TextureView(Context context) { super(context); }
  public void setOpaque(boolean opaque) {}
  public boolean isAvailable() { return surface != null; }
  public SurfaceTexture getSurfaceTexture() { return surface; }
  public SurfaceTextureListener getSurfaceTextureListener() { return listener; }
  public void setSurfaceTextureListener(SurfaceTextureListener listener) { this.listener = listener; }
  public void setSurfaceTexture(SurfaceTexture texture) {
    surface = texture;
    texture.setOnFrameAvailableListener(announced -> invalidate(), null);
  }
}
