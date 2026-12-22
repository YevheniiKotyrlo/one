package dev.peach.core;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.os.Handler;
import android.view.TextureView;
import android.view.View;

public class TextureFrameCheck {
  private static final int VSYNCS = 12;
  private static final String EVERY = "TTTTTTTTTTTT", NONE = "............", FROM_SECOND = ".TTTTTTTTTTT";

  public static void main(String[] args) {
    // the stubs lose every other frame of a view nothing tells, as a device does
    expect("frames only the SurfaceTexture announces", ".T.T.T.T.T.T", vsyncs(laidOut(true), false));

    PeachTextureView view = laidOut(false);
    expect("frames told as they are queued", EVERY, vsyncs(view, true));
    if (view.isDirty()) throw new AssertionError("a frame the traversal drew is drawn again");
    view.setVisibility(View.INVISIBLE);
    view.traverse();
    expect("frames of a hidden view", NONE, vsyncs(view, true));
    view.setVisibility(View.VISIBLE);
    expect("frames of the view shown again", EVERY, vsyncs(view, true));

    expect("shader frames only a late message announces", "..T.T.T.T.T.", shaderVsyncs(laidOut(true), false));
    expect("shader frames told in the next vsync", FROM_SECOND, shaderVsyncs(laidOut(true), true));

    new PeachTextureView(new Context(), false).frameQueued();
    System.out.println("Android draws every frame a PeachTextureView is given");
  }

  private static PeachTextureView laidOut(boolean shader) {
    PeachTextureView view = new PeachTextureView(new Context(), shader);
    boolean[] available = {false};
    view.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
      @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
        available[0] = texture == view.getSurfaceTexture() && width == 300 && height == 200;
      }
      @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {}
      @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) { return true; }
      @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) {}
    });
    view.layout(0, 0, 300, 200);
    if (!available[0]) throw new AssertionError("a laid out view gives the GPU no SurfaceTexture");
    view.traverse();
    return view;
  }

  // a vsync runs One's frame callback, the window's traversal, then the messages posted meanwhile
  private static String vsyncs(PeachTextureView view, boolean told) {
    StringBuilder drawn = new StringBuilder();
    for (int vsync = 0; vsync < VSYNCS; vsync++) {
      view.getSurfaceTexture().queueFrame();
      if (told) view.frameQueued();
      drawn.append(view.traverse() ? 'T' : '.');
      Handler.runMessages();
    }
    return drawn.toString();
  }

  // a shader's worker queues once the window has drawn, and while the main thread is busy the message
  // that announces its frame waits until after the next traversal
  private static String shaderVsyncs(PeachTextureView view, boolean told) {
    StringBuilder drawn = new StringBuilder();
    for (int vsync = 0; vsync < VSYNCS; vsync++) {
      if (told) view.frameQueued();
      drawn.append(view.traverse() ? 'T' : '.');
      Handler.runMessages();
      view.getSurfaceTexture().queueFrame();
    }
    return drawn.toString();
  }

  private static void expect(String what, String expected, String drawn) {
    if (!expected.equals(drawn))
      throw new AssertionError(what + ": the traversals drew " + drawn + ", expected " + expected);
  }
}
