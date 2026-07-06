package com.example.reverseplay;

import android.content.Intent;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private ImageView imageFrame;
    private Button btnPlayPause;
    private LinearLayout loadingOverlay;
    private ProgressBar progressBar;
    private TextView txtProgress;

    private final List<Bitmap> frames = new ArrayList<>();
    private boolean isPlaying = false;
    private int currentFrameIndex = 0;

    // 約30fps
    private static final int FRAME_DELAY_MS = 33;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private ExecutorService executorService;

    private final Runnable playbackRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isPlaying || frames.isEmpty()) {
                return;
            }

            imageFrame.setImageBitmap(frames.get(currentFrameIndex));
            currentFrameIndex++;

            if (currentFrameIndex >= frames.size()) {
                currentFrameIndex = 0;
            }

            handler.postDelayed(this, FRAME_DELAY_MS);
        }
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        imageFrame = findViewById(R.id.imageFrame);
        btnPlayPause = findViewById(R.id.btnPlayPause);
        loadingOverlay = findViewById(R.id.loadingOverlay);
        progressBar = findViewById(R.id.progressBar);
        txtProgress = findViewById(R.id.txtProgress);

        executorService = Executors.newSingleThreadExecutor();

        btnPlayPause.setOnClickListener(v -> {
            if (frames.isEmpty()) {
                Toast.makeText(this, R.string.loading, Toast.LENGTH_SHORT).show();
                return;
            }

            if (isPlaying) {
                pausePlayback();
            } else {
                startPlayback();
            }
        });

        handleIncomingIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        stopPlayback();
        clearFrames();
        handleIncomingIntent(intent);
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null) {
            showNoVideoMessage();
            return;
        }

        String action = intent.getAction();
        String type = intent.getType();

        if (Intent.ACTION_SEND.equals(action) && type != null && type.startsWith("video/")) {
            Uri videoUri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (videoUri != null) {
                loadVideoFrames(videoUri);
            } else {
                showNoVideoMessage();
            }
        } else {
            Toast.makeText(this, "Googleフォトなどから動画を共有してください", Toast.LENGTH_LONG).show();
        }
    }

    private void loadVideoFrames(Uri videoUri) {
        showLoadingUI(true);
        btnPlayPause.setEnabled(false);

        executorService.execute(() -> {
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();

            try {
                retriever.setDataSource(this, videoUri);

                String durationStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                long durationMs = durationStr != null ? Long.parseLong(durationStr) : 0;

                if (durationMs <= 0) {
                    runOnUiThread(() -> {
                        Toast.makeText(MainActivity.this, R.string.load_failed, Toast.LENGTH_SHORT).show();
                        showLoadingUI(false);
                    });
                    return;
                }

                List<Bitmap> tempFrames = new ArrayList<>();

                long stepMs = 33; // 約30fps
                int totalFrames = (int) Math.ceil((double) durationMs / stepMs);

                runOnUiThread(() -> {
                    progressBar.setMax(totalFrames);
                    progressBar.setProgress(0);
                    txtProgress.setText("画像を処理しています 0 / " + totalFrames);
                });

                int current = 0;

                for (long timeMs = 0; timeMs < durationMs; timeMs += stepMs) {
                    long timeUs = timeMs * 1000;

                    Bitmap bitmap = retriever.getFrameAtTime(
                            timeUs,
                            MediaMetadataRetriever.OPTION_CLOSEST
                    );

                    if (bitmap != null) {
                        Bitmap scaled = Bitmap.createScaledBitmap(
                                bitmap,
                                Math.max(1, bitmap.getWidth() / 2),
                                Math.max(1, bitmap.getHeight() / 2),
                                true
                        );

                        if (scaled != bitmap) {
                            bitmap.recycle();
                        }

                        tempFrames.add(scaled);
                    }

                    current++;
                    final int progressCurrent = current;

                    runOnUiThread(() -> {
                        progressBar.setProgress(progressCurrent);
                        txtProgress.setText("画像を処理しています " + progressCurrent + " / " + totalFrames);
                    });
                }

                Collections.reverse(tempFrames);

                runOnUiThread(() -> {
                    frames.addAll(tempFrames);

                    if (!frames.isEmpty()) {
                        currentFrameIndex = 0;
                        imageFrame.setImageBitmap(frames.get(0));
                        btnPlayPause.setEnabled(true);
                    } else {
                        Toast.makeText(MainActivity.this, R.string.load_failed, Toast.LENGTH_SHORT).show();
                    }

                    showLoadingUI(false);
                });

            } catch (Exception e) {
                e.printStackTrace();
                runOnUiThread(() -> {
                    Toast.makeText(MainActivity.this, R.string.load_failed, Toast.LENGTH_SHORT).show();
                    showLoadingUI(false);
                });
            } finally {
                try {
                    retriever.release();
                } catch (Exception ignored) {
                }
            }
        });
    }

    private void showLoadingUI(boolean show) {
        loadingOverlay.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void startPlayback() {
        if (frames.isEmpty()) return;

        isPlaying = true;
        btnPlayPause.setText(R.string.pause);
        handler.post(playbackRunnable);
    }

    private void pausePlayback() {
        isPlaying = false;
        btnPlayPause.setText(R.string.play);
        handler.removeCallbacks(playbackRunnable);
    }

    private void stopPlayback() {
        isPlaying = false;
        btnPlayPause.setText(R.string.play);
        handler.removeCallbacks(playbackRunnable);
        currentFrameIndex = 0;
    }

    private void clearFrames() {
        for (Bitmap bitmap : frames) {
            if (bitmap != null && !bitmap.isRecycled()) {
                bitmap.recycle();
            }
        }
        frames.clear();
    }

    private void showNoVideoMessage() {
        Toast.makeText(this, R.string.no_video, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onPause() {
        super.onPause();
        pausePlayback();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopPlayback();
        clearFrames();

        if (executorService != null) {
            executorService.shutdown();
        }
    }
}