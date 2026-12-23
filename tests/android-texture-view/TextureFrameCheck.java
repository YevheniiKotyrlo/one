package dev.peach.core;

import android.content.Context;
import android.graphics.SurfaceTexture;
import android.os.Build;
import android.os.Handler;
import android.view.TextureView;
import android.view.View;

public class TextureFrameCheck {
  private static final int VSYNCS = 12;
  // what the window shows after each vsync's draw: 0 the frame queued last, . the picture it had
  private static final String EVERY = "000000000000", NONE = "............";

  public static void main(String[] args) {
    // a view can ask for a frame rate from 35 on
    for (int sdk : new int[] {34, 35}) {
      Build.VERSION.SDK_INT = sdk;
      for (boolean keepsFrames : new boolean[] {false, true}) {
        SurfaceTexture.keepsFrames = keepsFrames;
        androidAlone(keepsFrames);
        steady();
        hidden();
        resized();
        movedInTheTree();
        attachedAndLaidOut();
        windowOfItsOwn();
      }
      frameRate(sdk >= 35);
    }
    System.out.println("Android draws every frame a PeachTextureView is told of");
  }

  // the stubs lose the frames Android's own TextureView loses on a device
  private static void androidAlone(boolean keepsFrames) {
    expect("frames only Android announces",
        keepsFrames ? ".00000000000" : ".0.0.0.0.0.0", frames(new Gpu(new TextureView(new Context())).start()));
    expect("shader frames only Android announces, late",
        keepsFrames ? "..0000000000" : "..0.0.0.0.0.", shaderFrames(new Gpu(new TextureView(new Context())).start()));
  }

  private static void steady() {
    expect("frames", EVERY, frames(new Gpu(new PeachTextureView(new Context())).start()));
    // a shader's first frame is there from the second vsync on
    expect("shader frames", ".00000000000", shaderFrames(new Gpu(new PeachTextureView(new Context())).start()));
  }

  private static void hidden() {
    Gpu gpu = new Gpu(new PeachTextureView(new Context())).start();
    gpu.view.setVisibility(View.INVISIBLE);
    expect("frames of a hidden view", NONE, frames(gpu));
    gpu.view.setVisibility(View.VISIBLE);
    gpu.view.traverse();
    if (gpu.view.getSurfaceTexture().behind() != 0)
      throw new AssertionError("a view shown again keeps an old picture until its next frame");
    expect("frames of a view shown again", EVERY, frames(gpu));
  }

  private static void resized() {
    Gpu gpu = new Gpu(new PeachTextureView(new Context())).start();
    gpu.view.layout(0, 0, 200, 300);
    expect("frames of a resized view", EVERY, frames(gpu));
    expect("what the GPU heard", "available 300x200, resized 200x300", gpu.heard);
  }

  // Android lays out only the view that was put back, not those inside it
  private static void movedInTheTree() {
    Gpu gpu = new Gpu(new PeachTextureView(new Context())).start();
    SurfaceTexture first = gpu.view.getSurfaceTexture();
    gpu.view.detach();
    gpu.told(true);
    gpu.view.attach();
    if (gpu.view.getSurfaceTexture() == first) throw new AssertionError("a destroyed SurfaceTexture is used again");
    expect("frames of a view attached again", EVERY, frames(gpu));
    expect("what the GPU heard", "available 300x200, destroyed, available 300x200", gpu.heard);
  }

  private static void attachedAndLaidOut() {
    Gpu before = new Gpu(new PeachTextureView(new Context()));
    before.told(true);
    before.view.layout(0, 0, 0, 0);
    before.view.attach();
    expect("what the GPU heard of an empty view", "", before.heard);
    before.view.layout(0, 0, 300, 200);
    before.view.layout(0, 0, 300, 200);
    expect("what the GPU heard once it had a size", "available 300x200", before.heard);
    // the window's first draw takes a frame queued before it
    expect("frames from the first draw on", EVERY, frames(before));
  }

  // a dialog left for the home screen, whose views draw nothing new before it shows again
  private static void windowOfItsOwn() {
    if (shownAgain(new TextureView(new Context())))
      throw new AssertionError("Android's own TextureView keeps its picture, which it loses on a device");
    if (!shownAgain(new PeachTextureView(new Context())))
      throw new AssertionError("a still view is blank once its window shows again");
  }

  private static boolean shownAgain(TextureView view) {
    Gpu gpu = new Gpu(view).start();
    frames(gpu);
    view.traverse();
    if (!view.hasPicture()) throw new AssertionError("a view shows no picture before its window stops");
    view.stop();
    view.show();
    view.traverse();
    return view.hasPicture();
  }

  private static void frameRate(boolean asked) {
    Gpu gpu = new Gpu(new PeachTextureView(new Context())).start();
    gpu.told(true);
    if (asked != (gpu.view.getRequestedFrameRate() == View.REQUESTED_FRAME_RATE_CATEGORY_HIGH))
      throw new AssertionError("content that moves asks for no high frame rate");
    gpu.told(false);
    if (!Float.isNaN(gpu.view.getRequestedFrameRate()))
      throw new AssertionError("a lone frame asks for a frame rate");
  }

  // one view and what draws into it
  private static final class Gpu implements TextureView.SurfaceTextureListener {
    final TextureView view;
    String heard = "";

    Gpu(TextureView view) {
      this.view = view;
      view.setSurfaceTextureListener(this);
    }

    Gpu start() {
      view.attach();
      view.layout(0, 0, 300, 200);
      view.traverse();
      return this;
    }

    void told(boolean moving) {
      if (view instanceof PeachTextureView) ((PeachTextureView) view).frameQueued(moving);
    }

    private void hear(String event) { heard += heard.isEmpty() ? event : ", " + event; }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture texture, int width, int height) {
      if (texture != view.getSurfaceTexture()) throw new AssertionError("the GPU was given another SurfaceTexture");
      hear("available " + width + "x" + height);
    }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture texture, int width, int height) {
      hear("resized " + width + "x" + height);
    }
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture texture) {
      hear("destroyed");
      return true;
    }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture texture) {}
  }

  // the GPU queues in One's frame callback
  private static String frames(Gpu gpu) {
    StringBuilder shown = new StringBuilder();
    for (int vsync = 0; vsync < VSYNCS; vsync++) {
      gpu.view.getSurfaceTexture().queueFrame();
      gpu.told(true);
      draw(gpu, shown);
    }
    return shown.toString();
  }

  // a shader's worker queues once the window has drawn, and while the main thread is busy the message
  // that announces its frame waits until after the next traversal
  private static String shaderFrames(Gpu gpu) {
    StringBuilder shown = new StringBuilder();
    for (int vsync = 0; vsync < VSYNCS; vsync++) {
      if (vsync > 0) gpu.told(true);
      draw(gpu, shown);
      gpu.view.getSurfaceTexture().queueFrame();
    }
    return shown.toString();
  }

  // the window's traversal follows the frame callback, and the messages posted meanwhile follow both
  private static void draw(Gpu gpu, StringBuilder shown) {
    SurfaceTexture texture = gpu.view.getSurfaceTexture();
    boolean waited = texture.behind() > 0;
    gpu.view.traverse();
    shown.append(waited && texture.behind() == 0 ? '0' : '.');
    Handler.runMessages();
    if (gpu.view instanceof PeachTextureView && gpu.view.isDirty())
      throw new AssertionError("the window draws a frame a second time");
  }

  private static void expect(String what, String expected, String actual) {
    if (!expected.equals(actual)) throw new AssertionError(what + ": " + actual + ", expected " + expected);
  }
}
