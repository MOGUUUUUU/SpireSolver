package sts1solver.drive;

import com.badlogic.gdx.Graphics;
import com.badlogic.gdx.graphics.Cursor;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.GL30;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.glutils.GLVersion;

/**
 * Same contract as the reflection proxy, but the game's most frequent
 * query (delta time) remains a primitive float all the way to the caller.
 * Only install for a compatible Graphics API; keep the general proxy for
 * newer versions with additional methods.
 */
final class SandboxGraphics implements Graphics {
    private final Graphics real;

    SandboxGraphics(Graphics real) { this.real = real; }

    static boolean compatible() {
        for (java.lang.reflect.Method m : Graphics.class.getMethods()) {
            try {
                if (SandboxGraphics.class.getDeclaredMethod(m.getName(),m.getParameterTypes())
                        .getReturnType()!=m.getReturnType()) return false;
            } catch (ReflectiveOperationException missing) {
                return false;
            }
        }
        return true;
    }

    @Override public float getDeltaTime() { return Driver.frameDelta(); }
    @Override public boolean isGL30Available() { return real.isGL30Available(); }
    @Override public GL20 getGL20() { return real.getGL20(); }
    @Override public GL30 getGL30() { return real.getGL30(); }
    @Override public int getWidth() { return real.getWidth(); }
    @Override public int getHeight() { return real.getHeight(); }
    @Override public int getBackBufferWidth() { return real.getBackBufferWidth(); }
    @Override public int getBackBufferHeight() { return real.getBackBufferHeight(); }
    @Override public long getFrameId() { return real.getFrameId(); }
    @Override public float getRawDeltaTime() { return real.getRawDeltaTime(); }
    @Override public int getFramesPerSecond() { return real.getFramesPerSecond(); }
    @Override public GraphicsType getType() { return real.getType(); }
    @Override public GLVersion getGLVersion() { return real.getGLVersion(); }
    @Override public float getPpiX() { return real.getPpiX(); }
    @Override public float getPpiY() { return real.getPpiY(); }
    @Override public float getPpcX() { return real.getPpcX(); }
    @Override public float getPpcY() { return real.getPpcY(); }
    @Override public float getDensity() { return real.getDensity(); }
    @Override public boolean supportsDisplayModeChange() { return real.supportsDisplayModeChange(); }
    @Override public Monitor getPrimaryMonitor() { return real.getPrimaryMonitor(); }
    @Override public Monitor getMonitor() { return real.getMonitor(); }
    @Override public Monitor[] getMonitors() { return real.getMonitors(); }
    @Override public DisplayMode[] getDisplayModes() { return real.getDisplayModes(); }
    @Override public DisplayMode[] getDisplayModes(Monitor m) { return real.getDisplayModes(m); }
    @Override public DisplayMode getDisplayMode() { return real.getDisplayMode(); }
    @Override public DisplayMode getDisplayMode(Monitor m) { return real.getDisplayMode(m); }
    @Override public boolean setFullscreenMode(DisplayMode m) { return real.setFullscreenMode(m); }
    @Override public boolean setWindowedMode(int w,int h) { return real.setWindowedMode(w,h); }
    @Override public void setTitle(String title) { real.setTitle(title); }
    @Override public void setUndecorated(boolean value) { real.setUndecorated(value); }
    @Override public void setResizable(boolean value) { real.setResizable(value); }
    @Override public void setVSync(boolean value) { real.setVSync(value); }
    @Override public BufferFormat getBufferFormat() { return real.getBufferFormat(); }
    @Override public boolean supportsExtension(String ext) { return real.supportsExtension(ext); }
    @Override public void setContinuousRendering(boolean value) { real.setContinuousRendering(value); }
    @Override public boolean isContinuousRendering() { return real.isContinuousRendering(); }
    @Override public void requestRendering() { real.requestRendering(); }
    @Override public boolean isFullscreen() { return real.isFullscreen(); }
    @Override public Cursor newCursor(Pixmap pixmap,int x,int y) { return real.newCursor(pixmap,x,y); }
    @Override public void setCursor(Cursor cursor) { real.setCursor(cursor); }
    @Override public void setSystemCursor(Cursor.SystemCursor cursor) { real.setSystemCursor(cursor); }

    // Preserve the previous proxy's delegation of Object methods.
    @Override public boolean equals(Object o) { return real.equals(o); }
    @Override public int hashCode() { return real.hashCode(); }
    @Override public String toString() { return real.toString(); }
}
