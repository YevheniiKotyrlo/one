package android.graphics;

import android.os.Handler;

// the queue between the GPU and the window. a frame queued over a waiting one replaces it
// unannounced, unless the queue keeps its frames, as Android 17 can build it
public class SurfaceTexture {
  public interface OnFrameAvailableListener { void onFrameAvailable(SurfaceTexture texture); }

  public static boolean keepsFrames;
  private OnFrameAvailableListener listener;
  private int queued, shown;

  public SurfaceTexture(boolean singleBufferMode) {}
  public void setDefaultBufferSize(int width, int height) {}
  public void setOnFrameAvailableListener(OnFrameAvailableListener next) {
    setOnFrameAvailableListener(next, null);
  }
  public void setOnFrameAvailableListener(OnFrameAvailableListener next, Handler handler) {
    listener = next;
  }

  public void queueFrame() {
    OnFrameAvailableListener announced = keepsFrames || shown == queued ? listener : null;
    queued++;
    if (announced != null) Handler.messages.add(() -> announced.onFrameAvailable(this));
  }

  // a draw takes the newest frame whatever the queue kept. false before the first one
  public boolean takeFrame() {
    shown = queued;
    return shown > 0;
  }

  // how many frames the GPU queued after the one the window shows
  public int behind() { return queued - shown; }
}
