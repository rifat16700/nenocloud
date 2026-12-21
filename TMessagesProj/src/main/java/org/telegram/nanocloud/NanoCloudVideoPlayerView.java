package org.telegram.nanocloud;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.media3.common.Player;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.MessageObject;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.VideoPlayer;

import java.io.File;
import java.io.UnsupportedEncodingException;
import java.util.Locale;

/**
 * Native streaming video player powered by DrKLO/Telegram's VideoPlayer (Media3/ExoPlayer)
 * and tg:// FileStreamLoadOperation byte-range streaming. Plays cloud videos directly from
 * Saved Messages with smooth seeking and zero full-file pre-download.
 */
public class NanoCloudVideoPlayerView extends FrameLayout implements VideoPlayer.VideoPlayerDelegate {

    private static final float[] SPEED_STEPS = { 1.0f, 1.5f, 2.0f, 0.75f };

    private final TextureView textureView;
    private final ProgressBar bufferingSpinner;
    private final TextView statusLabel;
    private final TextView playPauseBtn;
    private final TextView elapsedLabel;
    private final SeekBar seekBar;
    private final TextView durationLabel;
    private final TextView speedBtn;
    private final TextView muteBtn;

    private VideoPlayer videoPlayer;
    private boolean userSeeking = false;
    private boolean muted = false;
    private int speedIndex = 0;
    private int videoWidth = 0;
    private int videoHeight = 0;
    private float videoRatio = 1.0f;
    private boolean destroyed = false;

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

    public NanoCloudVideoPlayerView(Context context) {
        super(context);
        setBackgroundColor(Color.BLACK);

        textureView = new TextureView(context);
        addView(textureView, LayoutHelper.createFrame(
                LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER));

        bufferingSpinner = new ProgressBar(context);
        bufferingSpinner.setVisibility(View.GONE);
        addView(bufferingSpinner, LayoutHelper.createFrame(44, 44, Gravity.CENTER));

        statusLabel = new TextView(context);
        statusLabel.setTextColor(0xFFFFFFFF);
        statusLabel.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        statusLabel.setGravity(Gravity.CENTER);
        statusLabel.setPadding(AndroidUtilities.dp(18), AndroidUtilities.dp(10), AndroidUtilities.dp(18), AndroidUtilities.dp(10));
        statusLabel.setVisibility(View.GONE);
        addView(statusLabel, LayoutHelper.createFrame(
                LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER));

        // Translucent bottom transport bar
        LinearLayout controls = new LinearLayout(context);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setBackgroundColor(0xBB0D0E10);
        controls.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(8), AndroidUtilities.dp(12), AndroidUtilities.dp(10));

        LinearLayout seekRow = new LinearLayout(context);
        seekRow.setOrientation(LinearLayout.HORIZONTAL);
        seekRow.setGravity(Gravity.CENTER_VERTICAL);

        elapsedLabel = makeTimeLabel(context, "0:00");
        seekRow.addView(elapsedLabel);

        seekBar = new SeekBar(context);
        seekBar.setMax(1000);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser && videoPlayer != null) {
                    long dur = videoPlayer.getDuration();
                    if (dur > 0) {
                        long targetMs = (dur * progress) / 1000L;
                        elapsedLabel.setText(formatMs(targetMs));
                    }
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                userSeeking = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                userSeeking = false;
                if (videoPlayer != null) {
                    long dur = videoPlayer.getDuration();
                    if (dur > 0) {
                        long targetMs = (dur * bar.getProgress()) / 1000L;
                        videoPlayer.seekTo(targetMs);
                    }
                }
            }
        });
        LinearLayout.LayoutParams sLp = LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1.0f);
        sLp.leftMargin = AndroidUtilities.dp(8);
        sLp.rightMargin = AndroidUtilities.dp(8);
        seekRow.addView(seekBar, sLp);

        durationLabel = makeTimeLabel(context, "0:00");
        seekRow.addView(durationLabel);
        controls.addView(seekRow);

        LinearLayout btnRow = new LinearLayout(context);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER_VERTICAL);
        btnRow.setPadding(0, AndroidUtilities.dp(6), 0, 0);

        playPauseBtn = makePillButton(context, "⏸", true, v -> togglePlayPause());
        btnRow.addView(playPauseBtn);

        btnRow.addView(new View(context), LayoutHelper.createLinear(0, 1, 1.0f));

        speedBtn = makePillButton(context, "1x", false, v -> cycleSpeed());
        LinearLayout.LayoutParams spLp = LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT);
        spLp.rightMargin = AndroidUtilities.dp(8);
        btnRow.addView(speedBtn, spLp);

        muteBtn = makePillButton(context, "🔊", false, v -> toggleMute());
        btnRow.addView(muteBtn);

        controls.addView(btnRow);
        addView(controls, LayoutHelper.createFrame(
                LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM));

        textureView.setOnClickListener(v -> togglePlayPause());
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

        AndroidUtilities.cancelRunOnUIThread(progressTicker);
        AndroidUtilities.runOnUIThread(progressTicker, 250L);
    }

    private void togglePlayPause() {
        if (videoPlayer == null) {
            return;
        }
        if (videoPlayer.isPlaying()) {
            videoPlayer.pause();
            playPauseBtn.setText("▶");
        } else {
            videoPlayer.play();
            playPauseBtn.setText("⏸");
        }
    }

    private void cycleSpeed() {
        speedIndex = (speedIndex + 1) % SPEED_STEPS.length;
        float speed = SPEED_STEPS[speedIndex];
        speedBtn.setText(speed == 1.0f ? "1x" : (speed == 2.0f ? "2x" : speed + "x"));
        if (videoPlayer != null) {
            videoPlayer.setPlaybackSpeed(speed);
        }
    }

    private void toggleMute() {
        muted = !muted;
        muteBtn.setText(muted ? "🔇" : "🔊");
        if (videoPlayer != null) {
            videoPlayer.setMute(muted);
        }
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
            int progress = (int) Math.min(1000L, (pos * 1000L) / dur);
            seekBar.setProgress(progress);
        }
        playPauseBtn.setText(videoPlayer.isPlaying() ? "⏸" : "▶");
    }

    private void showError(String msg) {
        bufferingSpinner.setVisibility(View.GONE);
        statusLabel.setText(msg);
        statusLabel.setVisibility(View.VISIBLE);
    }

    private void updateTextureAspect() {
        if (videoWidth <= 0 || videoHeight <= 0 || getWidth() <= 0 || getHeight() <= 0) {
            return;
        }
        float containerW = getWidth();
        float containerH = getHeight();
        float vidAspect = (videoWidth * videoRatio) / videoHeight;
        float viewAspect = containerW / containerH;
        int targetW;
        int targetH;
        if (vidAspect > viewAspect) {
            targetW = (int) containerW;
            targetH = (int) (containerW / vidAspect);
        } else {
            targetH = (int) containerH;
            targetW = (int) (containerH * vidAspect);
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
            if (playbackState == Player.STATE_BUFFERING) {
                bufferingSpinner.setVisibility(View.VISIBLE);
            } else {
                bufferingSpinner.setVisibility(View.GONE);
            }
            if (playbackState == Player.STATE_ENDED) {
                playPauseBtn.setText("▶");
            } else if (playbackState == Player.STATE_READY) {
                playPauseBtn.setText(playWhenReady ? "⏸" : "▶");
                updateProgressUi();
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
    }

    private static TextView makeTimeLabel(Context context, String text) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextColor(0xFFE3E3E3);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 11);
        return tv;
    }

    private static TextView makePillButton(
            Context context,
            String label,
            boolean primary,
            View.OnClickListener onClick
    ) {
        TextView tv = new TextView(context);
        tv.setText(label);
        tv.setTextColor(0xFFFFFFFF);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(AndroidUtilities.dp(14), AndroidUtilities.dp(6), AndroidUtilities.dp(14), AndroidUtilities.dp(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(AndroidUtilities.dp(16));
        bg.setColor(primary ? 0xFF1A73E8 : 0x33FFFFFF);
        tv.setBackground(bg);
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
