package com.psthetech.swara.wrapped.ui;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityManager;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.psthetech.swara.R;
import com.psthetech.swara.SwaraApplication;
import com.psthetech.swara.wrapped.Period;
import com.psthetech.swara.wrapped.RecapRepository;
import com.psthetech.swara.wrapped.SlidePlan;
import com.psthetech.swara.wrapped.SlideType;
import com.psthetech.swara.wrapped.WrappedStats;
import com.psthetech.swara.wrapped.export.RecapVideoExporter;
import com.psthetech.swara.wrapped.export.SlideImageExporter;
import com.psthetech.swara.wrapped.render.SlideRenderer;

import java.text.NumberFormat;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Swara Wrapped story. Opens a stored recap (by key) or computes live stats for a period, so it
 * works straight from a notification even when nothing else in the app is running.
 */
public class WrappedStoryActivity extends AppCompatActivity {

    public static final String EXTRA_RECAP_KEY = "wrapped_recap_key";
    public static final String EXTRA_PERIOD_KIND = "wrapped_period_kind";
    public static final String EXTRA_PERIOD_START = "wrapped_period_start";
    public static final String EXTRA_PERIOD_END = "wrapped_period_end";

    private StoryView story;
    private View video;
    private View details;
    private View previous;
    private View next;
    private ImageButton pause;
    private boolean userPaused;
    private List<SlideType> chapters = Collections.emptyList();
    private boolean dialogOpen;
    private boolean foreground;
    @Nullable private WrappedStats stats;
    private Map<Long, Bitmap> art = Collections.emptyMap();
    @Nullable private RecapVideoExporter.Cancellable exportJob;

    public static Intent forRecap(@NonNull Context c, @NonNull String key) {
        return new Intent(c, WrappedStoryActivity.class).putExtra(EXTRA_RECAP_KEY, key);
    }

    public static Intent forPeriod(@NonNull Context c, @NonNull Period p) {
        return new Intent(c, WrappedStoryActivity.class)
                .putExtra(EXTRA_PERIOD_KIND, p.kind.name())
                .putExtra(EXTRA_PERIOD_START, p.start)
                .putExtra(EXTRA_PERIOD_END, p.end);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_wrapped_story);
        story = findViewById(R.id.storyView);
        video = findViewById(R.id.btnStoryVideo);
        details = findViewById(R.id.btnStoryDetails);
        details.setOnClickListener(v -> showDetails());
        View chapterButton = findViewById(R.id.btnStoryChapters);
        chapterButton.setOnClickListener(v -> showChapters());
        AccessibilityManager accessibility = getSystemService(AccessibilityManager.class);
        userPaused = savedInstanceState != null ? savedInstanceState.getBoolean("userPaused")
                : (accessibility != null && accessibility.isTouchExplorationEnabled())
                        || com.psthetech.swara.ui.glass.LiquidGlassRenderer.isReducedMotion(this);
        story.setUserPaused(userPaused);
        previous = findViewById(R.id.btnStoryPrevious);
        next = findViewById(R.id.btnStoryNext);
        pause = findViewById(R.id.btnStoryPause);
        previous.setOnClickListener(v -> story.showChapter(story.currentIndex() - 1));
        next.setOnClickListener(v -> story.showChapter(story.currentIndex() + 1));
        pause.setOnClickListener(v -> {
            userPaused = !userPaused;
            story.setUserPaused(userPaused);
            updateStoryControls();
        });
        int startingChapter = savedInstanceState == null ? 0 : savedInstanceState.getInt("chapter");
        ProgressBar loading = findViewById(R.id.storyLoading);
        findViewById(R.id.btnStoryClose).setOnClickListener(v -> finish());
        View share = findViewById(R.id.btnStoryShare);
        share.setOnClickListener(v -> shareCurrent());
        share.setVisibility(View.GONE);
        video.setOnClickListener(v -> exportVideo());

        Intent in = getIntent();
        String key = in.getStringExtra(EXTRA_RECAP_KEY);
        Period period = key == null && in.hasExtra(EXTRA_PERIOD_KIND)
                ? new Period(Period.Kind.valueOf(in.getStringExtra(EXTRA_PERIOD_KIND)),
                in.getIntExtra(EXTRA_PERIOD_START, 0), in.getIntExtra(EXTRA_PERIOD_END, 0))
                : null;
        Context app = getApplicationContext();
        SwaraApplication.getInstance().getIoExecutor().execute(() -> {
            try {
                RecapRepository repo = new RecapRepository(app);
                WrappedStats s;
                if (key != null) {
                    s = repo.stored(key);
                    if (s != null) {
                        if (s.topTrackDetails.isEmpty() || (s.mostSkippedSongId != -1 && s.mostSkippedCount < 0)) {
                            WrappedStats refreshed = repo.statsFor(s.period);
                            if (refreshed.totalMs == s.totalMs && refreshed.topSongIds.equals(s.topSongIds)) s = refreshed;
                        }
                        repo.markSeen(key);
                    }
                } else {
                    s = repo.statsFor(period != null ? period : RecapRepository.thisMonth());
                }
                Map<Long, Bitmap> artwork = s != null ? repo.artFor(s) : Collections.emptyMap();
                WrappedStats loaded = s;
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    loading.setVisibility(View.GONE);
                    List<SlideType> plan = loaded != null ? SlidePlan.plan(loaded) : Collections.emptyList();
                    if (plan.isEmpty()) {
                        showLoadMessage(R.string.wrapped_not_enough, false);
                        return;
                    }
                    stats = loaded;
                    chapters = plan;
                    chapterButton.setVisibility(View.VISIBLE);
                    share.setVisibility(View.VISIBLE);
                    findViewById(R.id.storyNavigation).setVisibility(View.VISIBLE);
                    art = artwork;
                    story.bind(loaded, plan, artwork, new StoryView.Listener() {
                        @Override public void onSlideChanged(int index, SlideType type) {
                            video.setVisibility(type == SlideType.SUMMARY ? View.VISIBLE : View.GONE);
                            details.setVisibility(hasDetails(type, loaded) ? View.VISIBLE : View.GONE);
                            story.setContentDescription(getString(chapterLabel(type)) + ". " + story.describeChapter(type));
                            updateStoryControls();
                        }

                        @Override public void onFinished() {
                            updateStoryControls();
                        }
                    });
                    story.showChapter(Math.min(startingChapter, plan.size() - 1));
                    if (!foreground) story.pauseStory();
                });
            } catch (RuntimeException failure) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    loading.setVisibility(View.GONE);
                    showLoadMessage(R.string.wrapped_load_failed, true);
                });
            }
        });
    }

    private void showLoadMessage(int message, boolean retry) {
        android.widget.TextView text = findViewById(R.id.storyStatus);
        text.setText(message);
        findViewById(R.id.storyStatusPanel).setVisibility(View.VISIBLE);
        View retryButton = findViewById(R.id.btnStoryRetry);
        retryButton.setVisibility(retry ? View.VISIBLE : View.GONE);
        retryButton.setOnClickListener(v -> recreate());
    }

    private void updateStoryControls() {
        previous.setEnabled(story.currentIndex() > 0);
        next.setEnabled(story.currentIndex() + 1 < chapters.size());
        pause.setEnabled(!story.isFinished());
        pause.setImageResource(userPaused ? R.drawable.ic_play : R.drawable.ic_pause);
        pause.setContentDescription(getString(userPaused ? R.string.wrapped_resume_story : R.string.wrapped_pause_story));
    }

    @Override
    protected void onPause() {
        super.onPause();
        foreground = false;
        story.pauseStory();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("chapter", story.currentIndex());
        state.putBoolean("userPaused", userPaused);
    }

    @Override
    protected void onResume() {
        super.onResume();
        foreground = true;
        if (!dialogOpen && exportJob == null) story.resumeStory();
    }

    @Override
    protected void onDestroy() {
        if (exportJob != null) exportJob.cancel();
        super.onDestroy();
    }

    private void showChapters() {
        if (chapters.isEmpty()) return;
        CharSequence[] titles = new CharSequence[chapters.size()];
        for (int i = 0; i < titles.length; i++) titles[i] = getString(chapterLabel(chapters.get(i)));
        showStoryDialog(com.psthetech.swara.ui.theme.MorphismThemeManager.createDialogBuilder(this)
                .setTitle(R.string.wrapped_chapters)
                .setSingleChoiceItems(titles, story.currentIndex(), (dialog, index) -> {
                    story.showChapter(index);
                    dialog.dismiss();
                })
                .setNegativeButton(R.string.wrapped_close, null));
    }

    private void showDetails() {
        WrappedStats recap = stats;
        SlideType type = story.current();
        if (recap == null || !hasDetails(type, recap)) return;
        NumberFormat numbers = NumberFormat.getIntegerInstance();
        StringBuilder lines = new StringBuilder();
        if (type == SlideType.TOP_SONGS) {
            for (Long id : recap.topSongIds) {
                WrappedStats.TrackDetail item = recap.topTrackDetails.get(id);
                com.psthetech.swara.wrapped.SongInfo song = recap.songs.get(id);
                if (item == null || song == null) continue;
                if (lines.length() > 0) lines.append("\n\n");
                lines.append(com.psthetech.swara.wrapped.TitleCleaner.clean(song.title));
                lines.append('\n').append(getString(R.string.wrapped_track_plays, numbers.format(item.plays)));
                lines.append(" · ").append(listeningTime(item.playedMs, numbers));
                if (item.firstDayInPeriod > 0) lines.append('\n').append(
                        getString(R.string.wrapped_track_first_day, SlideRenderer.formatDay(item.firstDayInPeriod)));
            }
        } else {
            for (int i = 0; i < Math.min(recap.topArtistNames.size(), recap.topArtistMs.size()); i++) {
                if (lines.length() > 0) lines.append("\n\n");
                lines.append(com.psthetech.swara.wrapped.TitleCleaner.clean(recap.topArtistNames.get(i)))
                        .append('\n').append(listeningTime(recap.topArtistMs.get(i), numbers));
            }
        }
        showStoryDialog(com.psthetech.swara.ui.theme.MorphismThemeManager.createDialogBuilder(this)
                .setTitle(R.string.wrapped_details)
                .setMessage(lines)
                .setPositiveButton(R.string.wrapped_close, null));
    }

    private String listeningTime(long millis, NumberFormat numbers) {
        return millis < 60_000 ? getString(R.string.wrapped_under_minute)
                : getString(R.string.wrapped_minutes_value, numbers.format(millis / 60_000));
    }

    private static boolean hasDetails(@Nullable SlideType slide, WrappedStats recap) {
        if (slide == SlideType.TOP_SONGS) {
            for (Long id : recap.topSongIds) {
                if (recap.topTrackDetails.containsKey(id) && recap.songs.containsKey(id)) return true;
            }
        }
        return slide == SlideType.TOP_ARTISTS && !recap.topArtistMs.isEmpty() && !recap.topArtistNames.isEmpty();
    }

    private void showStoryDialog(MaterialAlertDialogBuilder builder) {
        dialogOpen = true;
        story.pauseStory();
        AlertDialog dialog = builder.create();
        dialog.setOnDismissListener(d -> {
            dialogOpen = false;
            if (foreground) story.resumeStory();
        });
        dialog.show();
    }

    @androidx.annotation.StringRes
    private static int chapterLabel(SlideType slide) {
        switch (slide) {
            case INTRO: return R.string.wrapped_cover_title_short;
            case OPENING_TRACK: return R.string.wrapped_opening_track;
            case MINUTES: return R.string.wrapped_tag_minutes;
            case YEAR_TIMELINE: return R.string.wrapped_year_timeline;
            case TOP_SONGS: return R.string.wrapped_tag_top_songs;
            case TOP_ARTISTS: return R.string.wrapped_tag_top_artists;
            case TOP_ALBUM: return R.string.wrapped_tag_top_album;
            case MOOD_MIX: return R.string.wrapped_tag_mood_mix;
            case MOOD_OF_PERIOD: return R.string.wrapped_chapter_mood;
            case VIBE: return R.string.wrapped_chapter_vibe;
            case HABITS: return R.string.wrapped_chapter_habits;
            case REPEAT_SKIP: return R.string.wrapped_chapter_repeat;
            case DISCOVERY: return R.string.wrapped_chapter_discovery;
            case PERSONALITY: return R.string.wrapped_chapter_personality;
            case SUMMARY: return R.string.wrapped_chapter_summary;
            default: throw new AssertionError(slide);
        }
    }

    private void shareCurrent() {
        SlideType t = story.current();
        if (t == null || stats == null) return;
        SlideImageExporter.share(this, t, stats, art.get(SlideRenderer.artSongFor(t, stats)));
    }

    private void exportVideo() {
        if (stats == null || exportJob != null) return;
        story.pauseStory();
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        int pad = (int) (24 * getResources().getDisplayMetrics().density);
        bar.setPadding(pad, pad, pad, 0);
        AlertDialog dialog = com.psthetech.swara.ui.theme.MorphismThemeManager.createDialogBuilder(this)
                .setTitle(R.string.wrapped_video_progress)
                .setView(bar)
                .setCancelable(false)
                .setNegativeButton(R.string.cancel, (d, w) -> {
                    if (exportJob != null) exportJob.cancel();
                })
                .show();
        exportJob = RecapVideoExporter.export(this, stats, SlidePlan.plan(stats), art, true,
                new RecapVideoExporter.Listener() {
                    @Override public void onProgress(float p) {
                        bar.setProgress(Math.round(p * 100));
                    }

                    @Override public void onDone(@NonNull Uri uri) {
                        exportJob = null;
                        if (isFinishing() || isDestroyed()) return;
                        dialog.dismiss();
                        if (android.provider.MediaStore.AUTHORITY.equals(uri.getAuthority())) {
                            Toast.makeText(WrappedStoryActivity.this, R.string.wrapped_video_saved, Toast.LENGTH_SHORT).show();
                        }
                        SlideImageExporter.shareVideo(WrappedStoryActivity.this, uri);
                    }

                    @Override public void onError(@NonNull String message) {
                        exportJob = null;
                        if (isFinishing() || isDestroyed()) return;
                        dialog.dismiss();
                        if (!"cancelled".equals(message)) {
                            Toast.makeText(WrappedStoryActivity.this, R.string.wrapped_video_failed, Toast.LENGTH_LONG).show();
                        }
                        story.resumeStory();
                    }
                });
    }
}
