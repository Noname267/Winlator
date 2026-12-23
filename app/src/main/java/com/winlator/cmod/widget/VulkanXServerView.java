package com.winlator.cmod.widget;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;

import com.winlator.cmod.renderer.GPUImage;
import com.winlator.cmod.renderer.MagnifierPan;
import com.winlator.cmod.renderer.ViewTransformation;
import com.winlator.cmod.xserver.Bitmask;
import com.winlator.cmod.xserver.Cursor;
import com.winlator.cmod.xserver.Drawable;
import com.winlator.cmod.xserver.Pixmap;
import com.winlator.cmod.xserver.Pointer;
import com.winlator.cmod.xserver.Property;
import com.winlator.cmod.xserver.Window;
import com.winlator.cmod.xserver.WindowAttributes;
import com.winlator.cmod.xserver.WindowManager;
import com.winlator.cmod.xserver.XServer;

import java.util.Locale;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import dalvik.annotation.optimization.FastNative;

@SuppressLint("ViewConstructor")
public class VulkanXServerView extends XServerRendererView implements SurfaceHolder.Callback,
        WindowManager.OnWindowModificationListener, Pointer.OnPointerMotionListener {

    private static volatile boolean nativeLibLoaded = false;

    private long nativeHandle = 0;
    private final Object lock = new Object();
    private final ExecutorService eventExecutor = Executors.newSingleThreadExecutor();
    private final Set<Integer> compositeRedirectedWindows = ConcurrentHashMap.newKeySet();
    private final ViewTransformation viewTransformation = new ViewTransformation();
    private final MagnifierPan magnifierPan = new MagnifierPan();

    private boolean fullscreen = false;
    private float magnifierZoom = 1.0f;
    private boolean screenOffsetYRelativeToCursor = false;
    private int surfaceWidth;
    private int surfaceHeight;
    private String unviewableWMClass = null;
    private boolean cursorVisible = false;
    private ExecutorService initExecutor = null;
    private Cursor lastCursor = null;

    private ByteBuffer rootCursorPixels;
    private int rootCursorWidth;
    private int rootCursorHeight;

    private int pendingPresentMode = 2;
    private int pendingFilterMode = 0;
    private int pendingPostFXMode = 0;
    private boolean pendingSwapRB = false;

    public static synchronized void loadNativeLibrary() {
        if (!nativeLibLoaded) {
            System.loadLibrary("vulkan_renderer");
            nativeLibLoaded = true;
        }
    }

    public VulkanXServerView(Context context, XServer xServer) {
        super(context, xServer);
        setLayoutParams(new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT));
        getHolder().addCallback(this);
        loadRootCursor();
        xServer.windowManager.addOnWindowModificationListener(this);
        xServer.pointer.addOnPointerMotionListener(this);
    }

    private void loadRootCursor() {
        try (InputStream stream = getContext().getAssets().open("cursor.png")) {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inScaled = false;
            Bitmap bitmap = BitmapFactory.decodeStream(stream, null, options);
            if (bitmap == null) return;
            int width = bitmap.getWidth();
            int height = bitmap.getHeight();
            int[] row = new int[width];
            ByteBuffer pixels = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder());
            for (int y = 0; y < height; y++) {
                bitmap.getPixels(row, 0, width, 0, y, width, 1);
                for (int x = 0; x < width; x++) {
                    int color = row[x];
                    int offset = (y * width + x) * 4;
                    pixels.put(offset, (byte) (color & 0xff));
                    pixels.put(offset + 1, (byte) ((color >> 8) & 0xff));
                    pixels.put(offset + 2, (byte) ((color >> 16) & 0xff));
                    pixels.put(offset + 3, (byte) ((color >>> 24) & 0xff));
                }
            }
            bitmap.recycle();
            rootCursorPixels = pixels;
            rootCursorWidth = width;
            rootCursorHeight = height;
        } catch (Exception ignored) {
        }
    }

    private native long nativeInit(Surface surface, int screenWidth, int screenHeight,
                                   String driverPath, String libraryName, String nativeLibDir,
                                   boolean validationEnabled);
    private native void nativeResize(long handle, int width, int height);
    private native void nativeDestroy(long handle);
    private native void nativeDetachSurface(long handle);
    private native boolean nativeReattachSurface(long handle, Surface surface);

    @FastNative private native void nativeUpdateWindowContentAHB(long handle, long id,
        long ahbPtr, short width, short height, int x, int y);
    @FastNative private native void nativeSetTransformAndScissor(long handle,
        float ox, float oy, float sx, float sy,
        boolean hasScissor, int scX, int scY, int scW, int scH);
    @FastNative private native void nativeSetPointerPos(long handle, short x, short y);
    @FastNative private native void nativeSetCursorVisible(long handle, boolean visible);
    @FastNative private native void nativeUpdateCursorImage(long handle,
        ByteBuffer pixels, short width, short height, short stride, short hotX, short hotY);
    @FastNative private native void nativeRemoveWindow(long handle, long id);

    private native void nativeSetFilterMode(long handle, int mode);
    private native void nativeSetPostFXMode(long handle, int mode);
    private native void nativeSetSwapRB(long handle, boolean enabled);
    private native void nativeSetPresentMode(long handle, int mode);

    private native void nativeInitRootWindow(long handle, long rootId, long contentId, int width, int height);
    private native void nativeCreateWindow(long handle, long id, long parentId, long contentId,
                                           int x, int y, int width, int height);
    private native void nativeDestroyWindow(long handle, long id);
    private native void nativeMapWindow(long handle, long id);
    private native void nativeUnmapWindow(long handle, long id);
    private native void nativeReparentWindow(long handle, long id, long newParentId);
    private native void nativeUpdateWindowGeometry(long handle, long id, long contentId,
                                                   int x, int y, int width, int height);
    private native void nativeSyncChildOrder(long handle, long parentId, long[] orderedChildIds, int count);
    private native void nativeSetWindowViewable(long handle, long id, boolean viewable);

    private static long did(Drawable drawable) {
        return drawable == null ? 0 : (long) System.identityHashCode(drawable);
    }

    private static long ahbOf(Drawable drawable) {
        if (drawable == null) return 0;
        GPUImage image = drawable.getGPUImage();
        return image != null ? image.getAHB() : 0;
    }

    private void applyRendererSettings() {
        nativeSetPresentMode(nativeHandle, pendingPresentMode);
        nativeSetFilterMode(nativeHandle, pendingFilterMode);
        nativeSetPostFXMode(nativeHandle, pendingPostFXMode);
        nativeSetSwapRB(nativeHandle, pendingSwapRB);
        updateTransform();
        nativeSetCursorVisible(nativeHandle, cursorVisible);
    }

    @Override
    public void surfaceCreated(@NonNull SurfaceHolder holder) {
        onSurfaceCreated(holder.getSurface());
    }

    @Override
    public void surfaceChanged(@NonNull SurfaceHolder holder, int format, int width, int height) {
        onSurfaceChanged(width, height);
    }

    @Override
    public void surfaceDestroyed(@NonNull SurfaceHolder holder) {
        onSurfaceDestroyed();
    }

    private void shutdownInitExecutor() {
        if (initExecutor != null) {
            initExecutor.shutdownNow();
            try {
                initExecutor.awaitTermination(3, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            initExecutor = null;
        }
    }

    private void onSurfaceCreated(Surface surface) {
        shutdownInitExecutor();
        initExecutor = Executors.newSingleThreadExecutor();
        final boolean isColdInit = (nativeHandle == 0);

        initExecutor.execute(() -> {
            synchronized (lock) {
                if (nativeHandle != 0) {
                    boolean ok = nativeReattachSurface(nativeHandle, surface);
                    if (ok) {
                        applyRendererSettings();
                        return;
                    }
                    nativeDestroy(nativeHandle);
                    nativeHandle = 0;
                }

                nativeHandle = nativeInit(surface,
                    xServer.screenInfo.width, xServer.screenInfo.height,
                    null, null, null, false);

                if (nativeHandle != 0) {
                    applyRendererSettings();
                    if (isColdInit) {
                        Window root = xServer.windowManager.rootWindow;
                        nativeInitRootWindow(nativeHandle, root.id, did(root.getContent()),
                            xServer.screenInfo.width, xServer.screenInfo.height);
                    }
                }
            }
        });
    }

    private void onSurfaceChanged(int width, int height) {
        surfaceWidth = width;
        surfaceHeight = height;
        viewTransformation.update(width, height, xServer.screenInfo.width, xServer.screenInfo.height);
        synchronized (lock) {
            if (nativeHandle != 0) {
                nativeResize(nativeHandle, width, height);
                updateTransform();
            }
        }
    }

    private void onSurfaceDestroyed() {
        shutdownInitExecutor();
        synchronized (lock) {
            if (nativeHandle != 0) nativeDetachSurface(nativeHandle);
        }
    }

    @Override
    public void onDestroy() {
        shutdownInitExecutor();
        compositeRedirectedWindows.clear();
        synchronized (lock) {
            if (nativeHandle != 0) {
                nativeDestroy(nativeHandle);
                nativeHandle = 0;
            }
        }
        eventExecutor.shutdown();
    }

    @Override
    public void onPause() {}

    @Override
    public void onResume() {}

    private void queueEvent(Runnable action) {
        eventExecutor.execute(action);
    }

    private void updateTransform() {
        if (nativeHandle == 0) return;
        final float zoom = magnifierZoom;
        final float ptrX = xServer.pointer.getX(), ptrY = xServer.pointer.getY();
        final int screenW = xServer.screenInfo.width, screenH = xServer.screenInfo.height;
        magnifierPan.update(ptrX, ptrY, screenW, screenH, zoom);

        final float baseScaleX = fullscreen ? 1f : viewTransformation.sceneScaleX;
        final float baseScaleY = fullscreen ? 1f : viewTransformation.sceneScaleY;
        final float baseX = fullscreen ? 0f : viewTransformation.sceneOffsetX;
        final float baseY = fullscreen ? 0f : viewTransformation.sceneOffsetY;
        float offsetY = baseY - magnifierPan.panY() * baseScaleY;
        if (screenOffsetYRelativeToCursor && zoom <= 1f && !fullscreen) {
            final float halfH = screenH * .5f;
            offsetY -= Math.max(0f, Math.min(ptrY - halfH * .5f, halfH));
        }
        nativeSetTransformAndScissor(nativeHandle,
            baseX - magnifierPan.panX() * baseScaleX, offsetY,
            baseScaleX * zoom, baseScaleY * zoom,
            !fullscreen,
            viewTransformation.viewOffsetX, viewTransformation.viewOffsetY,
            viewTransformation.viewWidth, viewTransformation.viewHeight);
    }

    private void sendCursorToNative(Cursor cursor) {
        if (nativeHandle == 0) return;
        boolean visible = cursorVisible;
        ByteBuffer pixels = null;
        int width = 0, height = 0;
        short hotX = 0, hotY = 0;

        if (cursor != null) {
            if (!cursor.isVisible()) visible = false;
            hotX = (short) cursor.hotSpotX;
            hotY = (short) cursor.hotSpotY;
            nativeSetCursorVisible(nativeHandle, visible);
            if (visible) {
                pixels = readCursorPixels(cursor.cursorImage);
                if (cursor.cursorImage != null) {
                    width = cursor.cursorImage.width;
                    height = cursor.cursorImage.height;
                }
            }
        } else {
            nativeSetCursorVisible(nativeHandle, visible);
            if (visible) {
                pixels = rootCursorPixels;
                width = rootCursorWidth;
                height = rootCursorHeight;
            }
        }

        if (visible && pixels != null && width > 0 && height > 0) {
            nativeUpdateCursorImage(nativeHandle, pixels, (short) width, (short) height,
                (short) width, hotX, hotY);
        }
    }

    private ByteBuffer readCursorPixels(Drawable image) {
        if (image == null) return null;
        GPUImage gpuImage = image.getGPUImage();
        if (gpuImage == null || gpuImage.getAHB() == 0) return null;

        synchronized (image.renderLock) {
            gpuImage.lock();
            ByteBuffer source = gpuImage.getVirtualData();
            if (source == null) return null;
            try {
                final int width = image.width, height = image.height;
                final int stride = gpuImage.getStride();
                final boolean swapRB = xServer.getSurfaceFormat() != Drawable.HAL_PIXEL_FORMAT_BGRA_8888;
                ByteBuffer pixels = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder());
                for (int y = 0; y < height; y++) {
                    int srcOffset = y * stride * 4;
                    int dstOffset = y * width * 4;
                    for (int x = 0; x < width; x++) {
                        int s = srcOffset + x * 4;
                        int d = dstOffset + x * 4;
                        byte c0 = source.get(s), c1 = source.get(s + 1);
                        byte c2 = source.get(s + 2), c3 = source.get(s + 3);
                        pixels.put(d, swapRB ? c2 : c0);
                        pixels.put(d + 1, c1);
                        pixels.put(d + 2, swapRB ? c0 : c2);
                        pixels.put(d + 3, c3);
                    }
                }
                return pixels;
            } finally {
                gpuImage.unlock();
            }
        }
    }

    private void checkViewable(Window window) {
        if (unviewableWMClass == null || window == xServer.windowManager.rootWindow) return;
        boolean viewable = true;
        String className = window.getClassName();
        if (className != null && className.contains(unviewableWMClass)) {
            if (window.attributes.isEnabled()) window.disableAllDescendants();
            viewable = false;
        }
        final long id = window.id;
        final boolean visible = viewable;
        queueEvent(() -> {
            synchronized (lock) {
                if (nativeHandle != 0) nativeSetWindowViewable(nativeHandle, id, visible);
            }
        });
    }

    @Override
    public void onCreateWindow(Window window, Window parent) {
        final long id = window.id;
        final long parentId = parent != null ? parent.id : 0;
        final long contentId = did(window.getContent());
        final int x = window.getX(), y = window.getY(), w = window.getWidth(), h = window.getHeight();
        queueEvent(() -> {
            synchronized (lock) {
                if (nativeHandle != 0) nativeCreateWindow(nativeHandle, id, parentId, contentId, x, y, w, h);
            }
        });
        checkViewable(window);
    }

    @Override
    public void onDestroyWindow(Window window) {
        final long id = window.id;
        compositeRedirectedWindows.remove(window.id);
        queueEvent(() -> {
            synchronized (lock) {
                if (nativeHandle != 0) nativeDestroyWindow(nativeHandle, id);
            }
        });
    }

    @Override
    public void onMapWindow(Window window) {
        final long id = window.id;
        queueEvent(() -> {
            synchronized (lock) {
                if (nativeHandle != 0) nativeMapWindow(nativeHandle, id);
            }
        });
        checkViewable(window);
    }

    @Override
    public void onUnmapWindow(Window window) {
        final long id = window.id;
        queueEvent(() -> {
            synchronized (lock) {
                if (nativeHandle != 0) nativeUnmapWindow(nativeHandle, id);
            }
        });
    }

    @Override
    public void onReparentWindow(Window window, Window newParent, short x, short y) {
        final long id = window.id;
        final long newParentId = newParent != null ? newParent.id : 0;
        final long contentId = did(window.getContent());
        final int width = window.getWidth(), height = window.getHeight();
        queueEvent(() -> {
            synchronized (lock) {
                if (nativeHandle != 0) {
                    nativeReparentWindow(nativeHandle, id, newParentId);
                    nativeUpdateWindowGeometry(nativeHandle, id, contentId, x, y, width, height);
                }
            }
        });
    }

    @Override
    public void onChangeWindowZOrder(Window.StackMode stackMode, Window window, Window sibling) {
        Window parent = window.getParent();
        if (parent == null) return;
        List<Window> children = parent.getChildren();
        final long parentId = parent.id;
        final long[] orderedIds = new long[children.size()];
        for (int i = 0; i < orderedIds.length; i++) orderedIds[i] = children.get(i).id;
        queueEvent(() -> {
            synchronized (lock) {
                if (nativeHandle != 0) nativeSyncChildOrder(nativeHandle, parentId, orderedIds, orderedIds.length);
            }
        });
    }

    @Override
    public void onUpdateWindowGeometry(Window window, boolean resized) {
        final long id = window.id;
        final long contentId = did(window.getContent());
        final int x = window.getX(), y = window.getY(), w = window.getWidth(), h = window.getHeight();
        queueEvent(() -> {
            synchronized (lock) {
                if (nativeHandle != 0) nativeUpdateWindowGeometry(nativeHandle, id, contentId, x, y, w, h);
            }
        });
    }

    @Override
    public void onModifyWindowProperty(Window window, Property property) {
        checkViewable(window);
    }

    @Override
    public void onUpdateWindowAttributes(Window window, Bitmask mask) {
        if (mask.isSet(WindowAttributes.FLAG_CURSOR)) {
            synchronized (lock) {
                Window pointWindow = xServer.inputDeviceManager.getPointWindow();
                if (pointWindow == window) {
                    lastCursor = window.attributes.getCursor();
                    sendCursorToNative(lastCursor);
                }
            }
        }
    }

    @Override
    public void onUpdateWindowContent(Window window) {
        synchronized (lock) {
            if (nativeHandle == 0) return;
            Drawable drawable = window.getContent();
            if (drawable == null || !window.attributes.isMapped()) return;
            final long ahb = ahbOf(drawable);
            if (ahb == 0) return;
            nativeUpdateWindowContentAHB(nativeHandle, did(drawable), ahb,
                drawable.width, drawable.height, window.getRootX(), window.getRootY());
        }
    }

    @Override
    public void onUpdateWindowContentDirect(Window window, Drawable drawable) {
        synchronized (lock) {
            if (nativeHandle == 0 || drawable == null) return;
            final long ahb = ahbOf(drawable);
            if (ahb == 0) return;
            nativeUpdateWindowContentAHB(nativeHandle, did(window.getContent()), ahb,
                drawable.width, drawable.height, window.getRootX(), window.getRootY());
        }
    }

    @Override
    public void nativeAddDirectContent(int windowId, Drawable drawable) {}

    @Override
    public void nativeRemoveDirectContent(int windowId, int pixmapId) {
        Pixmap pixmap = xServer.pixmapManager.getPixmap(pixmapId);
        if (pixmap == null || pixmap.drawable == null) return;
        final long contentId = did(pixmap.drawable);
        queueEvent(() -> {
            synchronized (lock) {
                if (nativeHandle != 0) nativeRemoveWindow(nativeHandle, contentId);
            }
        });
    }

    @Override
    public void nativeSetCompositeRedirected(int windowId, boolean redirected) {
        if (xServer.windowManager.getWindow(windowId) == null) return;
        if (redirected) compositeRedirectedWindows.add(windowId);
        else compositeRedirectedWindows.remove(windowId);
    }

    private static boolean hasAncestor(Window window, Window ancestor) {
        Window current = window;
        while (current != null) {
            if (current == ancestor) return true;
            current = current.getParent();
        }
        return false;
    }

    private static Window getWindowSibling(Window window, Window other) {
        Window current = window;
        while (current != null) {
            if (current.getParent() == other.getParent()) return current;
            current = current.getParent();
        }
        return null;
    }

    @Override
    public void compositeRedirect(int srcDrawableId, int dstDrawableId, short dstX, short dstY) {
        Window srcWindow = xServer.windowManager.getWindow(srcDrawableId);
        if (srcWindow == null) return;

        Window dstWindow = xServer.windowManager.getWindow(dstDrawableId);
        if (dstWindow == null) return;

        if (hasAncestor(srcWindow, dstWindow)) return;

        Window sibling = getWindowSibling(srcWindow, dstWindow);
        if (sibling == null) return;

        int posX = dstWindow.getX() + dstX;
        int posY = dstWindow.getY() + dstY;
        if (sibling.getX() != posX || sibling.getY() != posY) {
            sibling.setX((short) posX);
            sibling.setY((short) posY);
            onUpdateWindowGeometry(sibling, false);
        }

        Window parent = sibling.getParent();
        if (parent == null || parent != dstWindow.getParent()) return;

        List<Window> children = parent.getChildren();
        int siblingIndex = children.indexOf(sibling);
        int dstIndex = children.indexOf(dstWindow);
        if (siblingIndex < 0 || dstIndex < 0) return;

        if (siblingIndex <= dstIndex) {
            parent.moveChildAbove(sibling, dstWindow);
            onChangeWindowZOrder(Window.StackMode.ABOVE, sibling, dstWindow);
        }
    }

    @Override
    public void onPointerMove(short x, short y) {
        synchronized (lock) {
            if (nativeHandle == 0) return;
            nativeSetPointerPos(nativeHandle, x, y);
            Window pointWindow = xServer.inputDeviceManager.getPointWindow();
            Cursor cursor = pointWindow != null ? pointWindow.attributes.getCursor() : null;
            if (cursor != lastCursor) {
                lastCursor = cursor;
                sendCursorToNative(lastCursor);
            }
            if (screenOffsetYRelativeToCursor || magnifierZoom != 1.0f) updateTransform();
        }
    }

    @Override
    public void setCursorVisible(boolean visible) {
        cursorVisible = visible;
        synchronized (lock) {
            if (nativeHandle != 0) {
                nativeSetCursorVisible(nativeHandle, visible);
                if (visible) sendCursorToNative(lastCursor);
            }
        }
    }

    public void setFilterMode(int mode) {
        pendingFilterMode = mode;
        synchronized (lock) {
            if (nativeHandle != 0) nativeSetFilterMode(nativeHandle, mode);
        }
    }

    public void setScreenEffect(String effect) {
        int mode = 0;
        switch (effect.toLowerCase(Locale.ENGLISH)) {
            case "anime": mode = 22; break;
            case "crt": mode = 23; break;
            case "filmic": mode = 24; break;
            case "gameclarity": mode = 25; break;
            case "hdr": mode = 26; break;
            case "vivid": mode = 27; break;
        }

        synchronized (lock) {
            pendingPostFXMode = mode;
            if (nativeHandle != 0) nativeSetPostFXMode(nativeHandle, mode);
        }
    }

    public void setSwapRB(boolean enabled) {
        pendingSwapRB = enabled;
        synchronized (lock) {
            if (nativeHandle != 0) nativeSetSwapRB(nativeHandle, enabled);
        }
    }

    public void setPresentMode(int mode) {
        pendingPresentMode = mode;
        synchronized (lock) {
            if (nativeHandle != 0) nativeSetPresentMode(nativeHandle, mode);
        }
    }

    @Override
    public boolean isFullscreen() {
        return fullscreen;
    }

    @Override
    public void toggleFullscreen() {
        fullscreen = !fullscreen;
        synchronized (lock) {
            updateTransform();
        }
    }

    @Override
    public void setScreenOffsetYRelativeToCursor(boolean relative) {
        screenOffsetYRelativeToCursor = relative;
        synchronized (lock) {
            updateTransform();
        }
    }

    @Override
    public void setMagnifierZoom(float zoom) {
        synchronized (lock) {
            final float bounded = Math.max(1f, Math.min(3f, zoom));
            if (magnifierZoom != bounded) magnifierPan.reset();
            magnifierZoom = bounded;
            updateTransform();
        }
    }

    @Override
    public float getMagnifierZoom() {
        return magnifierZoom;
    }

    @Override
    public void setUnviewableWMClass(String unviewableWMName) {
        this.unviewableWMClass = unviewableWMName;
    }
}
