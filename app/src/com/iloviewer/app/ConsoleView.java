package com.iloviewer.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.Arrays;

/**
 * 远程控制台画面视图：
 *  - 渲染解码后的帧缓冲，支持双指捏合缩放与平移
 *  - 指针模式（默认，类似 Microsoft 远程桌面的鼠标模式）：单指滑动相对移动指针，轻点=左键，长按/双指轻点=右键，
 *    双击后不抬起拖动=按住左键拖动
 *  - 触摸模式：点哪点哪（绝对坐标），拖动=左键拖动，长按/双指轻点=右键
 */
public final class ConsoleView extends View {

    public static final int MODE_POINTER = 0;
    public static final int MODE_TOUCH = 1;

    public interface MouseListener {
        /**
         * nx、ny 为归一化屏幕坐标 [0,1]；dx、dy 为本次相对位移（远程像素，-127..127）；
         * buttons：bit0 左键、bit1 右键、bit2 中键
         */
        void onMouse(float nx, float ny, int dx, int dy, int buttons);
    }

    private final Object lock = new Object();
    private Bitmap bitmap;
    private int[] pixels;
    private int screenW, screenH;
    private boolean hasScreen;
    private int dirtyL, dirtyT, dirtyR, dirtyB; // 右、下为开区间；dirtyR<=dirtyL 表示无脏区

    // 画面变换
    private float zoom = 1f;
    private float panX, panY;
    private int topInset;
    private final RectF dst = new RectF();

    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint msgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint msgBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private String message = "正在连接远程控制台...";
    private boolean showMessage = true;

    private MouseListener mouseListener;
    private final int touchSlop;

    // 输入模式与虚拟指针
    private int inputMode = MODE_POINTER;
    private float pointerNx = 0.5f, pointerNy = 0.5f;
    private float lastSentNx = 0.5f, lastSentNy = 0.5f;

    // 单指手势状态
    private boolean pointerDown, moved, longPressed, dragStarted, holdDrag, secondTapDown;
    private float downX, downY, lastX, lastY;
    private long lastTapUpTime;
    private float lastTapX, lastTapY;

    // 多指手势状态
    private boolean multiGesture, multiMoved, scaledDuringGesture;
    private float multiDownX, multiDownY;
    private long multiDownTime;

    private final ScaleGestureDetector scaleDetector;
    private float prevFocusX, prevFocusY;

    private final Runnable longPressRunnable = new Runnable() {
        @Override
        public void run() {
            if (!pointerDown || moved || longPressed || holdDrag) return;
            longPressed = true;
            sendMouse(2); // 右键按下
            sendMouse(0); // 右键抬起
        }
    };

    public ConsoleView(Context context, AttributeSet attrs) {
        super(context, attrs);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        float density = getResources().getDisplayMetrics().density;
        msgPaint.setColor(0xFFE8EEF4);
        msgPaint.setTextSize(16 * density);
        msgPaint.setTextAlign(Paint.Align.CENTER);
        msgBgPaint.setColor(0xB0000000);
        hintPaint.setColor(0x88FFFFFF);
        hintPaint.setTextSize(10.5f * density);
        hintPaint.setTextAlign(Paint.Align.CENTER);
        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScaleBegin(ScaleGestureDetector detector) {
                scaledDuringGesture = true;
                multiMoved = true;
                prevFocusX = detector.getFocusX();
                prevFocusY = detector.getFocusY();
                return true;
            }

            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                float fx = detector.getFocusX();
                float fy = detector.getFocusY();
                int vw = getWidth();
                int vh = getHeight();
                synchronized (lock) {
                    if (!hasScreen || screenW == 0 || screenH == 0 || vw == 0 || vh == 0) return true;
                    int availH = Math.max(1, vh - topInset);
                    float base = Math.min((float) vw / screenW, (float) availH / screenH);
                    float cx = dst.width() > 0 ? (fx - dst.left) / dst.width() : 0.5f;
                    float cy = dst.height() > 0 ? (fy - dst.top) / dst.height() : 0.5f;
                    float newZoom = Math.max(1f, Math.min(5f, zoom * detector.getScaleFactor()));
                    float scale = base * newZoom;
                    float w = screenW * scale;
                    float h = screenH * scale;
                    float left = fx - cx * w + (fx - prevFocusX);
                    float top = fy - cy * h + (fy - prevFocusY);
                    zoom = newZoom;
                    panX = left - (vw - w) / 2f;
                    panY = top - (topInset + (availH - h) / 2f);
                    updateDstLocked(vw, vh);
                }
                prevFocusX = fx;
                prevFocusY = fy;
                postInvalidate();
                return true;
            }
        });
    }

    public void setMouseListener(MouseListener listener) {
        this.mouseListener = listener;
    }

    public int getInputMode() {
        return inputMode;
    }

    /** 切换输入模式；切换后指针位置保留（触摸模式下为最后一次触点位置） */
    public void setInputMode(int mode) {
        if (mode != MODE_POINTER && mode != MODE_TOUCH) return;
        inputMode = mode;
        pointerDown = false;
        moved = false;
        longPressed = false;
        dragStarted = false;
        holdDrag = false;
        secondTapDown = false;
        removeCallbacks(longPressRunnable);
        postInvalidate();
    }

    /** 设置顶部工具栏占用高度（像素），画面适配时避开该区域 */
    public void setTopInset(int px) {
        synchronized (lock) {
            if (topInset == px) return;
            topInset = px;
            updateDstLocked(getWidth(), getHeight());
        }
        postInvalidate();
    }

    public void resetZoom() {
        synchronized (lock) {
            zoom = 1f;
            panX = 0f;
            panY = 0f;
            updateDstLocked(getWidth(), getHeight());
        }
        postInvalidate();
    }

    /** 在 UI 线程调用：视频尺寸变化时重建帧缓冲 */
    public void setScreenSize(int w, int h) {
        if (w <= 0 || h <= 0) return;
        synchronized (lock) {
            screenW = w;
            screenH = h;
            pixels = new int[w * h];
            Arrays.fill(pixels, 0xFF000000);
            bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            hasScreen = true;
            dirtyL = 0;
            dirtyT = 0;
            dirtyR = w;
            dirtyB = h;
            showMessage = false;
            zoom = 1f;
            panX = 0f;
            panY = 0f;
            pointerNx = 0.5f;
            pointerNy = 0.5f;
            lastSentNx = 0.5f;
            lastSentNy = 0.5f;
            updateDstLocked(getWidth(), getHeight());
        }
        postInvalidate();
    }

    /** 网络线程调用：写入一个解码块并请求重绘 */
    public void submitBlock(int[] block, int x, int y, int w, int h) {
        synchronized (lock) {
            if (!hasScreen || pixels == null) return;
            int x0 = Math.max(0, x);
            int y0 = Math.max(0, y);
            int x1 = Math.min(screenW, x + w);
            int y1 = Math.min(screenH, y + h);
            if (x1 <= x0 || y1 <= y0) return;
            for (int row = y0; row < y1; row++) {
                int srcRow = (row - y) * w;
                int dstRow = row * screenW;
                for (int col = x0; col < x1; col++) {
                    pixels[dstRow + col] = 0xFF000000 | (block[srcRow + (col - x)] & 0xFFFFFF);
                }
            }
            markDirty(x0, y0, x1, y1);
        }
        postInvalidate();
    }

    public void clearScreen() {
        synchronized (lock) {
            if (!hasScreen || pixels == null) return;
            Arrays.fill(pixels, 0xFF000000);
            markDirty(0, 0, screenW, screenH);
        }
        postInvalidate();
    }

    /** 在 UI 线程调用：显示/隐藏居中的提示文字（连接中、无信号等） */
    public void showMessage(String msg) {
        synchronized (lock) {
            message = msg;
            showMessage = msg != null;
        }
        postInvalidate();
    }

    /** 工具栏「右键」按钮：在当前指针位置单击右键 */
    public void rightClick() {
        sendMouse(2);
        sendMouse(0);
    }

    private void markDirty(int l, int t, int r, int b) {
        if (dirtyR <= dirtyL) {
            dirtyL = l;
            dirtyT = t;
            dirtyR = r;
            dirtyB = b;
        } else {
            dirtyL = Math.min(dirtyL, l);
            dirtyT = Math.min(dirtyT, t);
            dirtyR = Math.max(dirtyR, r);
            dirtyB = Math.max(dirtyB, b);
        }
    }

    private void resetDirty() {
        dirtyL = dirtyT = dirtyR = dirtyB = 0;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateDst();
    }

    private void updateDst() {
        synchronized (lock) {
            updateDstLocked(getWidth(), getHeight());
        }
    }

    /** 调用方需持有 lock */
    private void updateDstLocked(int vw, int vh) {
        if (!hasScreen || screenW == 0 || screenH == 0 || vw == 0 || vh == 0) {
            dst.set(0, 0, vw, vh);
            return;
        }
        int availH = Math.max(1, vh - topInset);
        float base = Math.min((float) vw / screenW, (float) availH / screenH);
        float scale = base * zoom;
        float w = screenW * scale;
        float h = screenH * scale;
        float maxPanX = Math.max(0f, (w - vw) / 2f);
        float maxPanY = Math.max(0f, (h - availH) / 2f);
        if (panX > maxPanX) panX = maxPanX;
        else if (panX < -maxPanX) panX = -maxPanX;
        if (panY > maxPanY) panY = maxPanY;
        else if (panY < -maxPanY) panY = -maxPanY;
        if (maxPanX == 0f) panX = 0f;
        if (maxPanY == 0f) panY = 0f;
        float l = (vw - w) / 2f + panX;
        float t = topInset + (availH - h) / 2f + panY;
        dst.set(l, t, l + w, t + h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.drawColor(Color.BLACK);
        synchronized (lock) {
            if (hasScreen && bitmap != null) {
                if (dirtyR > dirtyL && dirtyB > dirtyT) {
                    int dw = dirtyR - dirtyL;
                    int dh = dirtyB - dirtyT;
                    try {
                        bitmap.setPixels(pixels, dirtyT * screenW + dirtyL, screenW, dirtyL, dirtyT, dw, dh);
                    } catch (IllegalArgumentException ignored) {
                    }
                    resetDirty();
                }
                canvas.drawBitmap(bitmap, null, dst, bitmapPaint);
            }
            float density = getResources().getDisplayMetrics().density;
            if (showMessage && message != null) {
                float cx = getWidth() / 2f;
                float cy = topInset + (getHeight() - topInset) / 2f;
                float tw = msgPaint.measureText(message);
                float padH = msgPaint.getTextSize() * 0.7f;
                float padV = msgPaint.getTextSize() * 0.5f;
                RectF box = new RectF(cx - tw / 2f - padH, cy - msgPaint.getTextSize() / 2f - padV,
                        cx + tw / 2f + padH, cy + msgPaint.getTextSize() / 2f + padV);
                canvas.drawRoundRect(box, 10, 10, msgBgPaint);
                canvas.drawText(message, cx, cy + msgPaint.getTextSize() * 0.35f, msgPaint);
            }
            if (hasScreen && !showMessage) {
                String hint = inputMode == MODE_POINTER
                        ? "滑动=移动指针 · 轻点=左键 · 长按/双指轻点=右键 · 双击后拖动=拖拽 · 双指捏合=缩放"
                        : "点哪点哪 · 拖动=左键拖拽 · 长按/双指轻点=右键 · 双指捏合=缩放";
                canvas.drawText(hint, getWidth() / 2f, getHeight() - 10 * density, hintPaint);
            }
        }
    }

    private void dispatchMouse(float nx, float ny, int dx, int dy, int buttons) {
        MouseListener l = mouseListener;
        if (l != null) l.onMouse(nx, ny, dx, dy, buttons);
    }

    /** 发送鼠标报告：绝对位置取当前虚拟指针，相对位移按与上次发送位置的差值计算 */
    private void sendMouse(int buttons) {
        MouseListener l = mouseListener;
        if (l == null) return;
        int sw, sh;
        synchronized (lock) {
            if (!hasScreen) return;
            sw = screenW;
            sh = screenH;
        }
        int rdx = Math.round((pointerNx - lastSentNx) * sw);
        int rdy = Math.round((pointerNy - lastSentNy) * sh);
        rdx = Math.max(-127, Math.min(127, rdx));
        rdy = Math.max(-127, Math.min(127, rdy));
        lastSentNx = pointerNx;
        lastSentNy = pointerNy;
        l.onMouse(pointerNx, pointerNy, rdx, rdy, buttons);
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    private void movePointerBy(float dxView, float dyView) {
        float w, h;
        synchronized (lock) {
            if (!hasScreen || dst.width() <= 0 || dst.height() <= 0) return;
            w = dst.width();
            h = dst.height();
        }
        pointerNx = clamp01(pointerNx + dxView / w);
        pointerNy = clamp01(pointerNy + dyView / h);
    }

    private boolean toNormalized(float x, float y, float[] out) {
        synchronized (lock) {
            if (!hasScreen || dst.width() <= 0 || dst.height() <= 0) return false;
            float nx = (x - dst.left) / dst.width();
            float ny = (y - dst.top) / dst.height();
            out[0] = clamp01(nx);
            out[1] = clamp01(ny);
            return true;
        }
    }

    private final float[] tmp = new float[2];

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        int action = event.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                handleDown(event);
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                handlePointerDown(event);
                break;
            case MotionEvent.ACTION_MOVE:
                handleMove(event);
                break;
            case MotionEvent.ACTION_POINTER_UP:
                // 保持多指手势状态，直到最后一指抬起
                break;
            case MotionEvent.ACTION_UP:
                handleUp(event);
                break;
            case MotionEvent.ACTION_CANCEL:
                cancelGesture();
                break;
            default:
                break;
        }
        return true;
    }

    private void handleDown(MotionEvent event) {
        if (!toNormalized(event.getX(), event.getY(), tmp)) return;
        pointerDown = true;
        multiGesture = false;
        multiMoved = false;
        scaledDuringGesture = false;
        moved = false;
        longPressed = false;
        dragStarted = false;
        holdDrag = false;
        downX = lastX = event.getX();
        downY = lastY = event.getY();
        long now = SystemClock.uptimeMillis();
        secondTapDown = inputMode == MODE_POINTER && (now - lastTapUpTime) < 320
                && Math.hypot(downX - lastTapX, downY - lastTapY) < touchSlop * 2;
        if (inputMode == MODE_TOUCH) {
            pointerNx = tmp[0];
            pointerNy = tmp[1];
            sendMouse(0);
        }
        removeCallbacks(longPressRunnable);
        postDelayed(longPressRunnable, 500);
    }

    private void handlePointerDown(MotionEvent event) {
        multiGesture = true;
        multiMoved = false;
        scaledDuringGesture = false;
        removeCallbacks(longPressRunnable);
        if (holdDrag || dragStarted) {
            holdDrag = false;
            dragStarted = false;
            sendMouse(0); // 释放已按下的左键
        }
        if (event.getPointerCount() >= 2) {
            multiDownX = (event.getX(0) + event.getX(1)) / 2f;
            multiDownY = (event.getY(0) + event.getY(1)) / 2f;
        }
        multiDownTime = SystemClock.uptimeMillis();
    }

    private void handleMove(MotionEvent event) {
        if (multiGesture || event.getPointerCount() >= 2) {
            multiGesture = true;
            if (!multiMoved && event.getPointerCount() >= 2) {
                float mx = (event.getX(0) + event.getX(1)) / 2f;
                float my = (event.getY(0) + event.getY(1)) / 2f;
                if (Math.hypot(mx - multiDownX, my - multiDownY) > touchSlop * 2) multiMoved = true;
            }
            return; // 缩放/平移由 ScaleGestureDetector 处理
        }
        if (!pointerDown) return;
        float x = event.getX();
        float y = event.getY();
        if (!toNormalized(x, y, tmp)) return;
        if (inputMode == MODE_TOUCH) {
            if (!moved) {
                float dx = x - downX;
                float dy = y - downY;
                if (dx * dx + dy * dy > (float) touchSlop * touchSlop) {
                    moved = true;
                    removeCallbacks(longPressRunnable);
                    dragStarted = true;
                    pointerNx = tmp[0];
                    pointerNy = tmp[1];
                    sendMouse(1);
                } else if (!longPressed) {
                    pointerNx = tmp[0];
                    pointerNy = tmp[1];
                    sendMouse(0);
                }
            } else if (dragStarted) {
                pointerNx = tmp[0];
                pointerNy = tmp[1];
                sendMouse(1);
            }
        } else {
            float dx = x - lastX;
            float dy = y - lastY;
            if (!moved) {
                if (Math.hypot(x - downX, y - downY) > touchSlop) {
                    moved = true;
                    removeCallbacks(longPressRunnable);
                    if (secondTapDown && !longPressed) holdDrag = true;
                }
            }
            if (moved && !longPressed) {
                movePointerBy(dx, dy);
                sendMouse(holdDrag ? 1 : 0);
            }
        }
        lastX = x;
        lastY = y;
    }

    private void handleUp(MotionEvent event) {
        removeCallbacks(longPressRunnable);
        if (multiGesture) {
            if (!multiMoved && !scaledDuringGesture
                    && SystemClock.uptimeMillis() - multiDownTime < 400) {
                // 双指轻点 = 右键
                if (inputMode == MODE_TOUCH && toNormalized(multiDownX, multiDownY, tmp)) {
                    pointerNx = tmp[0];
                    pointerNy = tmp[1];
                }
                sendMouse(2);
                sendMouse(0);
            }
            multiGesture = false;
            pointerDown = false;
            dragStarted = false;
            holdDrag = false;
            return;
        }
        if (!pointerDown) return;
        pointerDown = false;
        if (inputMode == MODE_TOUCH) {
            if (toNormalized(event.getX(), event.getY(), tmp)) {
                pointerNx = tmp[0];
                pointerNy = tmp[1];
            }
            if (dragStarted) {
                sendMouse(0);
                dragStarted = false;
            } else if (!longPressed) {
                sendMouse(1);
                sendMouse(0);
            }
        } else {
            if (holdDrag) {
                holdDrag = false;
                sendMouse(0);
            } else if (!longPressed && !moved) {
                // 轻点 = 左键单击
                sendMouse(1);
                sendMouse(0);
                lastTapUpTime = SystemClock.uptimeMillis();
                lastTapX = downX;
                lastTapY = downY;
            }
        }
    }

    private void cancelGesture() {
        removeCallbacks(longPressRunnable);
        if (dragStarted || holdDrag) {
            dragStarted = false;
            holdDrag = false;
            sendMouse(0);
        }
        pointerDown = false;
        multiGesture = false;
        moved = false;
        longPressed = false;
    }
}
