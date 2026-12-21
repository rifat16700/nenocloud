package org.telegram.nanocloud;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ActivityInfo;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.TextureView;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.media3.common.Player;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.R;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.VideoPlayer;

import java.io.File;
import java.io.UnsupportedEncodingException;
import java.util.Locale;

/**
 * Production-grade gesture video player built on DrKLO/Telegram's VideoPlayer (Media3/ExoPlayer)
 * and VideoPlayer.VideoUri tg:// byte-range streaming. Styled with Ocean Cyan Liquid Glass chrome
 * and crisp vector drawables (zero emojis).
 *
 * Gestures:
 *   - Single tap: toggle floating glass controls (auto-hides after 3.5s while playing)
 *   - Double tap left/right: seek -10s / +10s with feedback pill
 *   - Vertical drag left/right: adjust window brightness / STREAM_MUSIC volume with glass HUD
 *   - Horizontal drag: smooth scrub-seek with live timestamp delta pill
 */
public class NanoCloudVideoPlayerView extends FrameLayout implements VideoPlayer.VideoPlayerDelegate {

    private static final float[] SPEED_STEPS = { 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f };
    private static final String[] ASPECT_LABELS = { "FIT", "FILL", "16:9" };
    private static final int ASPECT_FIT = 0;
    private static final int ASPECT_FILL = 1;
    private static final int ASPECT_16_9 = 2;
    private static final long AUTO_HIDE_MS = 3500L;
    private static final long SEEK_STEP_MS = 10_000L;

    private static final int OCEAN_CYAN = 0xFF22D3EE;
    private static final int GLASS_FILL = 0xB8071721;
    private static final int GLASS_RIM = 0x4467E8F9;

    private final TextureView textureView;
    private final ProgressBar bufferingSpinner;
    private final TextView statusLabel;

    // Floating gesture HUD pills
    private final LinearLayout centerFeedbackPill;
    private final ImageView centerFeedbackIcon;
    private final TextView centerFeedbackText;

    private final LinearLayout verticalHudBox;
    private final ImageView verticalHudIcon;
    private final View verticalHudFill;
    private final TextView verticalHudText;

    // Auto-hiding Liquid Glass controls chrome
    private final LinearLayout topControlsBar;
    private final TextView titleView;
    private final ImageView lockBtn;
    private final LinearLayout bottomControlsBar;
    private final ImageView playPauseBtn;
    private final ImageView rewindBtn;
    private final ImageView forwardBtn;
    private final TextView elapsedLabel;
    private final SeekBar seekBar;
    private final TextView durationLabel;
    private final TextView aspectBtn;
    private final TextView speedBtn;
    private final ImageView muteBtn;
    private final ImageView rotateBtn;

    // Floating unlock pill visible only when controls are locked
    private final LinearLayout unlockPill;

    private final AudioManager audioManager;
    private final GestureDetector gestureDetector;

    private VideoPlayer videoPlayer;
    private boolean userSeeking = false;
    private boolean muted = false;
    private boolean controlsVisible = true;
    private boolean controlsLocked = false;
    private boolean landscapeMode = false;
    private int speedIndex = 2; // 1.0x default
    private int aspectMode = ASPECT_FIT;
    private int videoWidth = 0;
    private int videoHeight = 0;
    private float videoRatio = 1.0f;
    private boolean destroyed = false;

    // Active drag gesture tracking
    private int dragMode = 0; // 0=none, 1=brightness, 2=volume, 3=seek
    private float dragStartX = 0f;
    private float dragStartY = 0f;
    private float dragStartBrightness = 0.5f;
    private int dragStartVolume = 0;
    private long dragStartPosMs = 0L;
    private long dragTargetPosMs = 0L;

    private final Runnable progressTicker = new Runnable() {
        @Override
        public void run() {
            if (destroyed || videoPlayer == null) {
                return;
            }
            updateProgressUi();
            AndroidUtilities.runOnUIThread(this, 250L);
        }
    };

    private final Runnable autoHideRunnable = () -> {
        if (!destroyed && !userSeeking && !controlsLocked
                && videoPlayer != null && videoPlayer.isPlaying()) {
            setControlsVisible(false);
        }
    };

    private final Runnable hideFeedbackRunnable = new Runnable() {
        @Override
        public void run() {
            if (!destroyed) {
                centerFeedbackPill.animate().alpha(0f).setDuration(180)
                        .withEndAction(() -> centerFeedbackPill.setVisibility(View.GONE)).start();
                verticalHudBox.animate().alpha(0f).setDuration(180)
                        .withEndAction(() -> verticalHudBox.setVisibility(View.GONE)).start();
            }
        }
    };

    public NanoCloudVideoPlayerView(Context context) {
        super(context);
        setBackgroundColor(Color.BLACK);
        audioManager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);

        textureView = new TextureView(context);
        addView(textureView, LayoutHelper.createFrame(
                LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER));

        bufferingSpinner = new ProgressBar(context);
        bufferingSpinner.setVisibility(View.GONE);
        addView(bufferingSpinner, LayoutHelper.createFrame(48, 48, Gravity.CENTER));

        statusLabel = new TextView(context);
        statusLabel.setTextColor(0xFFF0FBFD);
        statusLabel.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        statusLabel.setGravity(Gravity.CENTER);
        statusLabel.setPadding(AndroidUtilities.dp(18), AndroidUtilities.dp(10), AndroidUtilities.dp(18), AndroidUtilities.dp(10));
        statusLabel.setBackground(makeGlassBg(GLASS_FILL, GLASS_RIM, 14));
        statusLabel.setVisibility(View.GONE);
        addView(statusLabel, LayoutHelper.createFrame(
                LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER, 24, 0, 24, 0));

        // Center seek / action feedback glass pill
        centerFeedbackPill = new LinearLayout(context);
        centerFeedbackPill.setOrientation(LinearLayout.HORIZONTAL);
        centerFeedbackPill.setGravity(Gravity.CENTER_VERTICAL);
        centerFeedbackPill.setPadding(AndroidUtilities.dp(16), AndroidUtilities.dp(10), AndroidUtilities.dp(16), AndroidUtilities.dp(10));
        centerFeedbackPill.setBackground(makeGlassBg(GLASS_FILL, GLASS_RIM, 24));
        centerFeedbackPill.setVisibility(View.GONE);
        centerFeedbackIcon = makeIcon(context, R.drawable.nc_ic_forward_10, OCEAN_CYAN, 20);
        centerFeedbackPill.addView(centerFeedbackIcon, LayoutHelper.createLinear(20, 20));
        centerFeedbackText = new TextView(context);
        centerFeedbackText.setTextColor(0xFFFFFFFF);
        centerFeedbackText.setTypeface(Typeface.DEFAULT_BOLD);
        centerFeedbackText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        centerFeedbackText.setPadding(AndroidUtilities.dp(8), 0, 0, 0);
        centerFeedbackPill.addView(centerFeedbackText);
        addView(centerFeedbackPill, LayoutHelper.createFrame(
                LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER));

        // Vertical brightness / volume glass HUD
        verticalHudBox = new LinearLayout(context);
        verticalHudBox.setOrientation(LinearLayout.VERTICAL);
        verticalHudBox.setGravity(Gravity.CENTER_HORIZONTAL);
        verticalHudBox.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(12), AndroidUtilities.dp(12), AndroidUtilities.dp(12));
        verticalHudBox.setBackground(makeGlassBg(GLASS_FILL, GLASS_RIM, 18));
        verticalHudBox.setVisibility(View.GONE);
        verticalHudIcon = makeIcon(context, R.drawable.nc_ic_brightness, OCEAN_CYAN, 20);
        verticalHudBox.addView(verticalHudIcon, LayoutHelper.createLinear(20, 20));

        FrameLayout track = new FrameLayout(context);
        GradientDrawable trackBg = new GradientDrawable();
        trackBg.setCornerRadius(AndroidUtilities.dp(4));
        trackBg.setColor(0x44FFFFFF);
        track.setBackground(trackBg);
        verticalHudFill = new View(context);
        GradientDrawable fillBg = new GradientDrawable();
        fillBg.setCornerRadius(AndroidUtilities.dp(4));
        fillBg.setColor(OCEAN_CYAN);
        verticalHudFill.setBackground(fillBg);
        track.addView(verticalHudFill, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 40, Gravity.BOTTOM));
        LinearLayout.LayoutParams trLp = LayoutHelper.createLinear(6, 96);
        trLp.topMargin = AndroidUtilities.dp(10);
        trLp.bottomMargin = AndroidUtilities.dp(10);
        verticalHudBox.addView(track, trLp);

        verticalHudText = new TextView(context);
        verticalHudText.setTextColor(0xFFFFFFFF);
        verticalHudText.setTypeface(Typeface.DEFAULT_BOLD);
        verticalHudText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
        verticalHudBox.addView(verticalHudText);
        addView(verticalHudBox, LayoutHelper.createFrame(
                LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER));

        // Top floating Liquid Glass bar
        topControlsBar = new LinearLayout(context);
        topControlsBar.setOrientation(LinearLayout.HORIZONTAL);
        topControlsBar.setGravity(Gravity.CENTER_VERTICAL);
        topControlsBar.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(8), AndroidUtilities.dp(12), AndroidUtilities.dp(8));
        topControlsBar.setBackground(makeGlassBg(GLASS_FILL, GLASS_RIM, 18));

        titleView = new TextView(context);
        titleView.setText("NanoCloud Player");
        titleView.setTextColor(0xFFF0FBFD);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        titleView.setSingleLine(true);
        topControlsBar.addView(titleView, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f));

        lockBtn = makeCircleIconBtn(context, R.drawable.nc_ic_unlock, 0xFFF0FBFD, v -> toggleControlsLock());
        topControlsBar.addView(lockBtn, LayoutHelper.createLinear(34, 34));
        addView(topControlsBar, LayoutHelper.createFrame(
                LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP, 12, 10, 12, 0));

        // Floating unlock pill shown when locked
        unlockPill = new LinearLayout(context);
        unlockPill.setOrientation(LinearLayout.HORIZONTAL);
        unlockPill.setGravity(Gravity.CENTER_VERTICAL);
        unlockPill.setPadding(AndroidUtilities.dp(14), AndroidUtilities.dp(8), AndroidUtilities.dp(14), AndroidUtilities.dp(8));
        unlockPill.setBackground(makeGlassBg(GLASS_FILL, GLASS_RIM, 24));
        unlockPill.setVisibility(View.GONE);
        unlockPill.addView(makeIcon(context, R.drawable.nc_ic_lock, OCEAN_CYAN, 18), LayoutHelper.createLinear(18, 18));
        TextView unlockText = new TextView(context);
        unlockText.setText("Unlock");
        unlockText.setTextColor(0xFFFFFFFF);
        unlockText.setTypeface(Typeface.DEFAULT_BOLD);
        unlockText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        unlockText.setPadding(AndroidUtilities.dp(6), 0, 0, 0);
        unlockPill.addView(unlockText);
        unlockPill.setOnClickListener(v -> toggleControlsLock());
        addView(unlockPill, LayoutHelper.createFrame(
                LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP | Gravity.LEFT, 16, 16, 0, 0));

        // Bottom floating Liquid Glass transport bar
        bottomControlsBar = new LinearLayout(context);
        bottomControlsBar.setOrientation(LinearLayout.VERTICAL);
        bottomControlsBar.setPadding(AndroidUtilities.dp(14), AndroidUtilities.dp(10), AndroidUtilities.dp(14), AndroidUtilities.dp(10));
        bottomControlsBar.setBackground(makeGlassBg(GLASS_FILL, GLASS_RIM, 22));

        LinearLayout seekRow = new LinearLayout(context);
        seekRow.setOrientation(LinearLayout.HORIZONTAL);
        seekRow.setGravity(Gravity.CENTER_VERTICAL);

        elapsedLabel = makeTimeLabel(context, "0:00");
        seekRow.addView(elapsedLabel);

        seekBar = new SeekBar(context);
        seekBar.setMax(1000);
        seekBar.getProgressDrawable().setColorFilter(OCEAN_CYAN, PorterDuff.Mode.SRC_IN);
        seekBar.getThumb().setColorFilter(0xFFFFFFFF, PorterDuff.Mode.SRC_IN);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser && videoPlayer != null) {
                    long dur = videoPlayer.getDuration();
                    if (dur > 0) {
                        elapsedLabel.setText(formatMs((dur * progress) / 1000L));
                    }
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                userSeeking = true;
                AndroidUtilities.cancelRunOnUIThread(autoHideRunnable);
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                userSeeking = false;
                if (videoPlayer != null) {
                    long dur = videoPlayer.getDuration();
                    if (dur > 0) {
                        videoPlayer.seekTo((dur * bar.getProgress()) / 1000L);
                    }
                }
                scheduleAutoHide();
            }
        });
        LinearLayout.LayoutParams sLp = LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f);
        sLp.leftMargin = AndroidUtilities.dp(8);
        sLp.rightMargin = AndroidUtilities.dp(8);
        seekRow.addView(seekBar, sLp);

        durationLabel = makeTimeLabel(context, "0:00");
        seekRow.addView(durationLabel);
        bottomControlsBar.addView(seekRow);

        LinearLayout btnRow = new LinearLayout(context);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER_VERTICAL);
        btnRow.setPadding(0, AndroidUtilities.dp(8), 0, 0);

        rewindBtn = makeCircleIconBtn(context, R.drawable.nc_ic_rewind_10, 0xFFF0FBFD, v -> seekRelative(-SEEK_STEP_MS));
        btnRow.addView(rewindBtn, LayoutHelper.createLinear(36, 36));

        playPauseBtn = makeIcon(context, R.drawable.nc_ic_pause, 0xFF07131A, 22);
        FrameLayout playPill = new FrameLayout(context);
        GradientDrawable ppBg = new GradientDrawable();
        ppBg.setShape(GradientDrawable.OVAL);
        ppBg.setColor(OCEAN_CYAN);
        playPill.setBackground(ppBg);
        playPill.addView(playPauseBtn, LayoutHelper.createFrame(22, 22, Gravity.CENTER));
        playPill.setOnClickListener(v -> togglePlayPause());
        LinearLayout.LayoutParams ppLp = LayoutHelper.createLinear(42, 42);
        ppLp.leftMargin = AndroidUtilities.dp(6);
        ppLp.rightMargin = AndroidUtilities.dp(6);
        btnRow.addView(playPill, ppLp);

        forwardBtn = makeCircleIconBtn(context, R.drawable.nc_ic_forward_10, 0xFFF0FBFD, v -> seekRelative(SEEK_STEP_MS));
        btnRow.addView(forwardBtn, LayoutHelper.createLinear(36, 36));

        btnRow.addView(new View(context), LayoutHelper.createLinear(0, 1, 1.0f));

        aspectBtn = makeTextPill(context, ASPECT_LABELS[aspectMode], v -> cycleAspectRatio());
        LinearLayout.LayoutParams aLp = LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 32);
        aLp.rightMargin = AndroidUtilities.dp(6);
        btnRow.addView(aspectBtn, aLp);

        speedBtn = makeTextPill(context, "1x", v -> cycleSpeed());
        LinearLayout.LayoutParams spLp = LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 32);
        spLp.rightMargin = AndroidUtilities.dp(6);
        btnRow.addView(speedBtn, spLp);

        muteBtn = makeCircleIconBtn(context, R.drawable.nc_ic_volume_on, 0xFFF0FBFD, v -> toggleMute());
        LinearLayout.LayoutParams mLp = LayoutHelper.createLinear(34, 34);
        mLp.rightMargin = AndroidUtilities.dp(4);
        btnRow.addView(muteBtn, mLp);

        rotateBtn = makeCircleIconBtn(context, R.drawable.nc_ic_fullscreen, 0xFFF0FBFD, v -> toggleOrientation());
        btnRow.addView(rotateBtn, LayoutHelper.createLinear(34, 34));

        bottomControlsBar.addView(btnRow);
        addView(bottomControlsBar, LayoutHelper.createFrame(
                LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM, 12, 0, 12, 12));

        gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                if (controlsLocked) {
                    unlockPill.setVisibility(unlockPill.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
                } else {
                    setControlsVisible(!controlsVisible);
                    if (controlsVisible) scheduleAutoHide();
                }
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (controlsLocked || videoPlayer == null) {
                    return true;
                }
                float w = getWidth();
                if (e.getX() < w * 0.35f) {
                    seekRelative(-SEEK_STEP_MS);
                } else if (e.getX() > w * 0.65f) {
                    seekRelative(SEEK_STEP_MS);
                } else {
                    togglePlayPause();
                }
                return true;
            }
        });
    }

    public void setTitle(String title) {
        if (title != null && !title.isEmpty()) {
            titleView.setText(title);
        }
    }

    public void playLocalUri(Uri uri) {
        if (uri == null || destroyed) {
            showError("Invalid local video URI.");
            return;
        }
        startWithUri(uri);
    }

    public void playCloudMessage(int account, MessageObject mo) {
        if (mo == null || mo.getDocument() == null || destroyed) {
            showError("Could not resolve cloud video stream.");
            return;
        }
        FileLoader loader = FileLoader.getInstance(account);
        File existing = loader.getPathToMessage(mo.messageOwner);
        if (existing != null && existing.exists() && existing.length() > 0) {
            startWithUri(Uri.fromFile(existing));
            return;
        }
        try {
            // Register MessageObject as parent so FileStreamLoadOperation refreshes file_reference automatically.
            int rid = loader.getFileReference(mo);
            Uri streamUri = VideoPlayer.VideoUri.getUri(account, mo.getDocument(), rid);
            startWithUri(streamUri);
        } catch (UnsupportedEncodingException e) {
            showError("Stream URL encoding error: " + e.getMessage());
        }
    }

    public void showStatusMessage(String message) {
        bufferingSpinner.setVisibility(View.GONE);
        statusLabel.setText(message);
        statusLabel.setVisibility(View.VISIBLE);
    }

    private void startWithUri(Uri uri) {
        releaseInternal();
        statusLabel.setVisibility(View.GONE);
        bufferingSpinner.setVisibility(View.VISIBLE);

        videoPlayer = new VideoPlayer();
        videoPlayer.setDelegate(this);
        videoPlayer.setTextureView(textureView);
        videoPlayer.setMute(muted);
        videoPlayer.setPlaybackSpeed(SPEED_STEPS[speedIndex]);
        videoPlayer.preparePlayer(uri, "other");
        videoPlayer.play();

        setControlsVisible(true);
        scheduleAutoHide();
        AndroidUtilities.cancelRunOnUIThread(progressTicker);
        AndroidUtilities.runOnUIThread(progressTicker, 250L);
    }

    private void setControlsVisible(boolean visible) {
        controlsVisible = visible;
        topControlsBar.animate().alpha(visible ? 1f : 0f).setDuration(180)
                .withStartAction(() -> { if (visible) topControlsBar.setVisibility(View.VISIBLE); })
                .withEndAction(() -> { if (!visible) topControlsBar.setVisibility(View.GONE); })
                .start();
        bottomControlsBar.animate().alpha(visible ? 1f : 0f).setDuration(180)
                .withStartAction(() -> { if (visible) bottomControlsBar.setVisibility(View.VISIBLE); })
                .withEndAction(() -> { if (!visible) bottomControlsBar.setVisibility(View.GONE); })
                .start();
    }

    private void scheduleAutoHide() {
        AndroidUtilities.cancelRunOnUIThread(autoHideRunnable);
        if (!controlsLocked && videoPlayer != null && videoPlayer.isPlaying()) {
            AndroidUtilities.runOnUIThread(autoHideRunnable, AUTO_HIDE_MS);
        }
    }

    private void toggleControlsLock() {
        controlsLocked = !controlsLocked;
        lockBtn.setImageResource(controlsLocked ? R.drawable.nc_ic_lock : R.drawable.nc_ic_unlock);
        if (controlsLocked) {
            setControlsVisible(false);
            unlockPill.setVisibility(View.VISIBLE);
        } else {
            unlockPill.setVisibility(View.GONE);
            setControlsVisible(true);
            scheduleAutoHide();
        }
    }

    private void togglePlayPause() {
        if (videoPlayer == null) {
            return;
        }
        if (videoPlayer.isPlaying()) {
            videoPlayer.pause();
            playPauseBtn.setImageResource(R.drawable.nc_ic_play);
            AndroidUtilities.cancelRunOnUIThread(autoHideRunnable);
        } else {
            videoPlayer.play();
            playPauseBtn.setImageResource(R.drawable.nc_ic_pause);
            scheduleAutoHide();
        }
    }

    private void seekRelative(long deltaMs) {
        if (videoPlayer == null) {
            return;
        }
        long dur = Math.max(0L, videoPlayer.getDuration());
        long cur = Math.max(0L, videoPlayer.getCurrentPosition());
        long target = Math.max(0L, dur > 0 ? Math.min(dur, cur + deltaMs) : cur + deltaMs);
        videoPlayer.seekTo(target);
        elapsedLabel.setText(formatMs(target));
        showCenterFeedback(
                deltaMs < 0 ? R.drawable.nc_ic_rewind_10 : R.drawable.nc_ic_forward_10,
                (deltaMs < 0 ? "-10s  " : "+10s  ") + formatMs(target));
        scheduleAutoHide();
    }

    private void cycleSpeed() {
        speedIndex = (speedIndex + 1) % SPEED_STEPS.length;
        float speed = SPEED_STEPS[speedIndex];
        speedBtn.setText(speed == (int) speed ? ((int) speed + "x") : (speed + "x"));
        if (videoPlayer != null) {
            videoPlayer.setPlaybackSpeed(speed);
        }
        scheduleAutoHide();
    }

    private void cycleAspectRatio() {
        aspectMode = (aspectMode + 1) % ASPECT_LABELS.length;
        aspectBtn.setText(ASPECT_LABELS[aspectMode]);
        updateTextureAspect();
        showCenterFeedback(R.drawable.nc_ic_aspect, "Aspect: " + ASPECT_LABELS[aspectMode]);
        scheduleAutoHide();
    }

    private void toggleMute() {
        muted = !muted;
        muteBtn.setImageResource(muted ? R.drawable.nc_ic_volume_off : R.drawable.nc_ic_volume_on);
        if (videoPlayer != null) {
            videoPlayer.setMute(muted);
        }
        scheduleAutoHide();
    }

    private void toggleOrientation() {
        Activity act = unwrapActivity(getContext());
        if (act == null) {
            return;
        }
        landscapeMode = !landscapeMode;
        act.setRequestedOrientation(landscapeMode
                ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        scheduleAutoHide();
    }

    private void showCenterFeedback(int iconRes, String text) {
        AndroidUtilities.cancelRunOnUIThread(hideFeedbackRunnable);
        verticalHudBox.setVisibility(View.GONE);
        centerFeedbackIcon.setImageResource(iconRes);
        centerFeedbackText.setText(text);
        centerFeedbackPill.setAlpha(1f);
        centerFeedbackPill.setVisibility(View.VISIBLE);
        AndroidUtilities.runOnUIThread(hideFeedbackRunnable, 900L);
    }

    private void showVerticalHud(int iconRes, float fraction, String label) {
        AndroidUtilities.cancelRunOnUIThread(hideFeedbackRunnable);
        centerFeedbackPill.setVisibility(View.GONE);
        verticalHudIcon.setImageResource(iconRes);
        verticalHudText.setText(label);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) verticalHudFill.getLayoutParams();
        lp.height = Math.max(AndroidUtilities.dp(4), Math.round(AndroidUtilities.dp(96) * Math.max(0f, Math.min(1f, fraction))));
        verticalHudFill.setLayoutParams(lp);
        verticalHudBox.setAlpha(1f);
        verticalHudBox.setVisibility(View.VISIBLE);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (controlsLocked) {
            return gestureDetector.onTouchEvent(event);
        }
        gestureDetector.onTouchEvent(event);

        int action = event.getActionMasked();
        float x = event.getX();
        float y = event.getY();

        if (action == MotionEvent.ACTION_DOWN) {
            dragMode = 0;
            dragStartX = x;
            dragStartY = y;
            Activity act = unwrapActivity(getContext());
            if (act != null && act.getWindow() != null) {
                float b = act.getWindow().getAttributes().screenBrightness;
                dragStartBrightness = (b >= 0f && b <= 1f) ? b : 0.5f;
            }
            if (audioManager != null) {
                dragStartVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
            }
            if (videoPlayer != null) {
                dragStartPosMs = Math.max(0L, videoPlayer.getCurrentPosition());
                dragTargetPosMs = dragStartPosMs;
            }
            return true;
        }

        if (action == MotionEvent.ACTION_MOVE) {
            float dx = x - dragStartX;
            float dy = dragStartY - y; // positive = drag up
            float slop = AndroidUtilities.dp(20);

            if (dragMode == 0) {
                if (Math.abs(dy) > slop && Math.abs(dy) > Math.abs(dx) * 1.2f) {
                    dragMode = (dragStartX < getWidth() * 0.5f) ? 1 : 2;
                } else if (Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy) * 1.2f && videoPlayer != null) {
                    dragMode = 3;
                }
            }

            if (dragMode == 1) {
                float delta = dy / Math.max(1f, getHeight() * 0.55f);
                float next = Math.max(0.05f, Math.min(1f, dragStartBrightness + delta));
                Activity act = unwrapActivity(getContext());
                if (act != null && act.getWindow() != null) {
                    Window w = act.getWindow();
                    WindowManager.LayoutParams lp = w.getAttributes();
                    lp.screenBrightness = next;
                    w.setAttributes(lp);
                }
                showVerticalHud(R.drawable.nc_ic_brightness, next, Math.round(next * 100f) + "%");
                return true;
            } else if (dragMode == 2 && audioManager != null) {
                int maxVol = Math.max(1, audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
                float delta = (dy / Math.max(1f, getHeight() * 0.55f)) * maxVol;
                int nextVol = Math.max(0, Math.min(maxVol, Math.round(dragStartVolume + delta)));
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextVol, 0);
                float frac = (float) nextVol / (float) maxVol;
                showVerticalHud(nextVol == 0 ? R.drawable.nc_ic_volume_off : R.drawable.nc_ic_volume_on,
                        frac, Math.round(frac * 100f) + "%");
                return true;
            } else if (dragMode == 3 && videoPlayer != null) {
                long dur = Math.max(0L, videoPlayer.getDuration());
                long deltaMs = Math.round((dx / Math.max(1f, getWidth())) * 90_000f);
                dragTargetPosMs = Math.max(0L, dur > 0 ? Math.min(dur, dragStartPosMs + deltaMs) : dragStartPosMs + deltaMs);
                long diffSec = (dragTargetPosMs - dragStartPosMs) / 1000L;
                String sign = diffSec >= 0 ? "+" : "";
                showCenterFeedback(
                        diffSec >= 0 ? R.drawable.nc_ic_forward_10 : R.drawable.nc_ic_rewind_10,
                        formatMs(dragTargetPosMs) + "  (" + sign + diffSec + "s)");
                return true;
            }
        }

        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (dragMode == 3 && videoPlayer != null) {
                videoPlayer.seekTo(dragTargetPosMs);
                elapsedLabel.setText(formatMs(dragTargetPosMs));
            }
            if (dragMode != 0) {
                AndroidUtilities.runOnUIThread(hideFeedbackRunnable, 650L);
                dragMode = 0;
            }
            return true;
        }
        return true;
    }

    private void updateProgressUi() {
        if (videoPlayer == null || userSeeking) {
            return;
        }
        long pos = Math.max(0L, videoPlayer.getCurrentPosition());
        long dur = Math.max(0L, videoPlayer.getDuration());
        elapsedLabel.setText(formatMs(pos));
        if (dur > 0) {
            durationLabel.setText(formatMs(dur));
            seekBar.setProgress((int) Math.min(1000L, (pos * 1000L) / dur));
        }
        playPauseBtn.setImageResource(videoPlayer.isPlaying() ? R.drawable.nc_ic_pause : R.drawable.nc_ic_play);
    }

    private void showError(String msg) {
        bufferingSpinner.setVisibility(View.GONE);
        statusLabel.setText(msg);
        statusLabel.setVisibility(View.VISIBLE);
    }

    private void updateTextureAspect() {
        if (getWidth() <= 0 || getHeight() <= 0) {
            return;
        }
        float containerW = getWidth();
        float containerH = getHeight();
        float viewAspect = containerW / containerH;
        float targetAspect;
        if (aspectMode == ASPECT_16_9) {
            targetAspect = 16f / 9f;
        } else if (videoWidth > 0 && videoHeight > 0) {
            targetAspect = (videoWidth * videoRatio) / videoHeight;
        } else {
            return;
        }

        int targetW;
        int targetH;
        if (aspectMode == ASPECT_FILL) {
            if (targetAspect > viewAspect) {
                targetH = (int) containerH;
                targetW = (int) (containerH * targetAspect);
            } else {
                targetW = (int) containerW;
                targetH = (int) (containerW / targetAspect);
            }
        } else {
            if (targetAspect > viewAspect) {
                targetW = (int) containerW;
                targetH = (int) (containerW / targetAspect);
            } else {
                targetH = (int) containerH;
                targetW = (int) (containerH * targetAspect);
            }
        }
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) textureView.getLayoutParams();
        lp.width = targetW;
        lp.height = targetH;
        lp.gravity = Gravity.CENTER;
        textureView.setLayoutParams(lp);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateTextureAspect();
    }

    @Override
    public void onStateChanged(boolean playWhenReady, int playbackState) {
        AndroidUtilities.runOnUIThread(() -> {
            if (destroyed) return;
            bufferingSpinner.setVisibility(playbackState == Player.STATE_BUFFERING ? View.VISIBLE : View.GONE);
            if (playbackState == Player.STATE_ENDED) {
                playPauseBtn.setImageResource(R.drawable.nc_ic_play);
                setControlsVisible(true);
            } else if (playbackState == Player.STATE_READY) {
                playPauseBtn.setImageResource(playWhenReady ? R.drawable.nc_ic_pause : R.drawable.nc_ic_play);
                updateProgressUi();
                if (playWhenReady) scheduleAutoHide();
            }
        });
    }

    @Override
    public void onError(VideoPlayer player, Exception e) {
        AndroidUtilities.runOnUIThread(() -> {
            if (!destroyed) {
                showError("Streaming error: " + (e != null ? e.getMessage() : "unknown"));
            }
        });
    }

    @Override
    public void onVideoSizeChanged(int width, int height, int unappliedRotationDegrees, float pixelWidthHeightRatio) {
        AndroidUtilities.runOnUIThread(() -> {
            if (destroyed) return;
            if (unappliedRotationDegrees == 90 || unappliedRotationDegrees == 270) {
                videoWidth = height;
                videoHeight = width;
            } else {
                videoWidth = width;
                videoHeight = height;
            }
            videoRatio = pixelWidthHeightRatio > 0 ? pixelWidthHeightRatio : 1.0f;
            updateTextureAspect();
        });
    }

    @Override
    public void onRenderedFirstFrame() {
        AndroidUtilities.runOnUIThread(() -> {
            if (!destroyed) {
                bufferingSpinner.setVisibility(View.GONE);
                statusLabel.setVisibility(View.GONE);
            }
        });
    }

    private void releaseInternal() {
        AndroidUtilities.cancelRunOnUIThread(progressTicker);
        AndroidUtilities.cancelRunOnUIThread(autoHideRunnable);
        AndroidUtilities.cancelRunOnUIThread(hideFeedbackRunnable);
        if (videoPlayer != null) {
            try {
                videoPlayer.pause();
                videoPlayer.releasePlayer(true);
            } catch (Exception ignored) {
            }
            videoPlayer = null;
        }
    }

    public void release() {
        destroyed = true;
        releaseInternal();
        if (landscapeMode) {
            Activity act = unwrapActivity(getContext());
            if (act != null) {
                act.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
            }
            landscapeMode = false;
        }
    }

    private static Activity unwrapActivity(Context ctx) {
        while (ctx instanceof ContextWrapper) {
            if (ctx instanceof Activity) return (Activity) ctx;
            ctx = ((ContextWrapper) ctx).getBaseContext();
        }
        return null;
    }

    private static GradientDrawable makeGlassBg(int fill, int rim, float radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(AndroidUtilities.dp(radiusDp));
        gd.setColor(fill);
        gd.setStroke(AndroidUtilities.dp(1), rim);
        return gd;
    }

    private static ImageView makeIcon(Context context, int resId, int tint, int sizeDp) {
        ImageView iv = new ImageView(context);
        iv.setImageResource(resId);
        iv.setColorFilter(tint, PorterDuff.Mode.SRC_IN);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return iv;
    }

    private static ImageView makeCircleIconBtn(Context context, int resId, int tint, View.OnClickListener onClick) {
        ImageView iv = makeIcon(context, resId, tint, 20);
        int pad = AndroidUtilities.dp(7);
        iv.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0x28FFFFFF);
        iv.setBackground(bg);
        iv.setOnClickListener(onClick);
        return iv;
    }

    private static TextView makeTimeLabel(Context context, String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextColor(0xFFE0F7FA);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
        tv.setTypeface(Typeface.MONOSPACE);
        return tv;
    }

    private static TextView makeTextPill(Context context, String label, View.OnClickListener onClick) {
        TextView tv = new TextView(context);
        tv.setText(label);
        tv.setTextColor(0xFFF0FBFD);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(AndroidUtilities.dp(11), AndroidUtilities.dp(4), AndroidUtilities.dp(11), AndroidUtilities.dp(4));
        tv.setBackground(makeGlassBg(0x30FFFFFF, 0x4467E8F9, 16));
        tv.setOnClickListener(onClick);
        return tv;
    }

    private static String formatMs(long ms) {
        long totalSec = Math.max(0L, ms / 1000L);
        long hours = totalSec / 3600L;
        long mins = (totalSec % 3600L) / 60L;
        long secs = totalSec % 60L;
        if (hours > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs);
        }
        return String.format(Locale.US, "%d:%02d", mins, secs);
    }
}
