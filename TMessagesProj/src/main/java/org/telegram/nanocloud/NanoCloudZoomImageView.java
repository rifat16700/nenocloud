package org.telegram.nanocloud;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;

import org.telegram.messenger.MessageObject;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.LayoutHelper;

/**
 * Pinch-to-zoom, double-tap zoom, pan, and horizontal swipe-to-step image container.
 * Wraps Telegram's BackupImageView (for 3-tier cloud documents) alongside a standard
 * ImageView (for local MediaStore bitmaps) so both paths share identical gestures.
 */
public class NanoCloudZoomImageView extends FrameLayout {

    public interface SwipeListener {
        void onSwipeLeft();
        void onSwipeRight();
    }

    private static final float MIN_SCALE = 1.0f;
    private static final float MAX_SCALE = 4.0f;
    private static final float DOUBLE_TAP_SCALE = 2.5f;
    private static final float SWIPE_VELOCITY_THRESHOLD = 450f;
    private static final float SWIPE_DISTANCE_THRESHOLD = 110f;

    private final BackupImageView cloudImageView;
    private final ImageView localImageView;
    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;

    private float currentScale = 1.0f;
    private float transX = 0f;
    private float transY = 0f;
    private SwipeListener swipeListener;

    public NanoCloudZoomImageView(Context context) {
        super(context);
        setClipChildren(true);

        cloudImageView = new BackupImageView(context);
        cloudImageView.setAspectFit(true);
        cloudImageView.setVisibility(View.GONE);
        addView(cloudImageView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        localImageView = new ImageView(context);
        localImageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        localImageView.setVisibility(View.GONE);
        addView(localImageView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                float next = currentScale * detector.getScaleFactor();
                currentScale = Math.max(MIN_SCALE, Math.min(next, MAX_SCALE));
                if (currentScale <= MIN_SCALE + 0.01f) {
                    currentScale = MIN_SCALE;
                    transX = 0f;
                    transY = 0f;
                }
                applyTransform();
                return true;
            }
        });

        gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (currentScale > 1.2f) {
                    resetZoom();
                } else {
                    currentScale = DOUBLE_TAP_SCALE;
                    transX = 0f;
                    transY = 0f;
                    applyTransform();
                }
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2, float distanceX, float distanceY) {
                if (currentScale > 1.02f) {
                    transX -= distanceX;
                    transY -= distanceY;
                    clampTranslation();
                    applyTransform();
                    return true;
                }
                return false;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
                if (swipeListener == null || currentScale > 1.05f || e1 == null || e2 == null) {
                    return false;
                }
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                if (Math.abs(dx) > Math.abs(dy)
                        && Math.abs(dx) > SWIPE_DISTANCE_THRESHOLD
                        && Math.abs(velocityX) > SWIPE_VELOCITY_THRESHOLD) {
                    if (dx < 0) {
                        swipeListener.onSwipeLeft();
                    } else {
                        swipeListener.onSwipeRight();
                    }
                    return true;
                }
                return false;
            }
        });
    }

    public void setSwipeListener(SwipeListener listener) {
        this.swipeListener = listener;
    }

    public void setLocalBitmap(Bitmap bmp) {
        cloudImageView.setVisibility(View.GONE);
        localImageView.setImageBitmap(bmp);
        localImageView.setVisibility(View.VISIBLE);
        resetZoom();
    }

    public boolean setCloudMessage(MessageObject mo) {
        localImageView.setImageBitmap(null);
        localImageView.setVisibility(View.GONE);
        boolean ok = NanoCloudMediaCache.bindCloudThumbnail(cloudImageView, mo, true);
        cloudImageView.setVisibility(ok ? View.VISIBLE : View.GONE);
        resetZoom();
        return ok;
    }

    public void resetZoom() {
        currentScale = MIN_SCALE;
        transX = 0f;
        transY = 0f;
        applyTransform();
    }

    private void clampTranslation() {
        float maxX = Math.max(0f, (getWidth() * (currentScale - 1f)) * 0.5f);
        float maxY = Math.max(0f, (getHeight() * (currentScale - 1f)) * 0.5f);
        transX = Math.max(-maxX, Math.min(maxX, transX));
        transY = Math.max(-maxY, Math.min(maxY, transY));
    }

    private void applyTransform() {
        View active = localImageView.getVisibility() == View.VISIBLE ? localImageView : cloudImageView;
        active.setScaleX(currentScale);
        active.setScaleY(currentScale);
        active.setTranslationX(transX);
        active.setTranslationY(transY);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        boolean handledScale = scaleDetector.onTouchEvent(event);
        boolean handledGesture = gestureDetector.onTouchEvent(event);
        return handledScale || handledGesture || super.onTouchEvent(event);
    }
}
