package com.psthetech.swara.ui.lyrics;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.color.MaterialColors;
import com.psthetech.swara.R;
import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.ui.nowplaying.PlaybackSheetTheme;
import com.psthetech.swara.ui.theme.DesignTokens;
import com.psthetech.swara.ui.theme.MorphismThemeManager;
import com.psthetech.swara.ui.viewmodel.PlaybackViewModel;
import com.psthetech.swara.util.TagNoise;

import org.json.JSONException;

import java.io.IOException;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

public final class LyricsDialogFragment extends BottomSheetDialogFragment {
    public static final class DraftState extends androidx.lifecycle.ViewModel {
        Draft draft;
    }

    private static final class Draft {
        final String key;
        final boolean paste;
        final boolean editing;
        String first;
        String second;

        Draft(String key, boolean paste, boolean editing, String first, String second) {
            this.key = key;
            this.paste = paste;
            this.editing = editing;
            this.first = first;
            this.second = second;
        }
    }

    private DraftState drafts;
    private AlertDialog draftDialog;
    private static final String TAG = "LyricsDialog";
    private static final String PICK_KEY = "lyrics_pick_key";
    private static final int STEP_MS = 100;
    private static final int MAX_ADJUSTMENT_MS = 60_000;
    private static final Executor IO = Executors.newSingleThreadExecutor();
    private static final Executor NETWORK = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final Runnable clock = new Runnable() {
        @Override public void run() {
            if (lyrics == null || !lyrics.timed || getView() == null) return;
            updateHighlight();
            MAIN.postDelayed(this, 50);
        }
    };

    @Nullable private String pendingKey;
    @Nullable private String trackKey;
    @Nullable private Lyrics lyrics;
    private int operation;
    private int adjustment;
    private boolean visible;
    private LyricsStore store;
    private PlaybackViewModel playback;
    private LinearLayoutManager layoutManager;
    private LineAdapter adapter;
    @Nullable private DesignTokens palette;
    private RecyclerView lines;
    private TextView title;
    private TextView message;
    private TextView timing;
    private View timingControls;
    private View earlier;
    private View later;
    private View choose;
    private TextView remove;
    private View restorePrevious;
    private View lookup;
    private TextView lyricsSource;
    private View jumpToLine;
    private boolean followPlayback;
    private LyricsStore.Origin origin = LyricsStore.Origin.NONE;
    private boolean loading;

    private final ActivityResultLauncher<String[]> picker = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), uri -> {
                String key = pendingKey;
                pendingKey = null;
                if (uri == null || key == null) return;
                if (store == null) store = new LyricsStore(requireContext());
                LyricsStore destination = store;
                boolean showingTarget = Objects.equals(trackKey, key) && getView() != null;
                int request = showingTarget ? ++operation : -1;
                IO.execute(() -> {
                    try {
                        Lyrics saved = destination.importFile(key, uri);
                        MAIN.post(() -> {
                            if (request == operation && Objects.equals(trackKey, key) && getView() != null) {
                                showResult(new LyricsStore.Result(saved, LyricsStore.Origin.FILE));
                            }
                        });
                    } catch (IOException | RuntimeException error) {
                        MAIN.post(() -> {
                            if (getContext() != null && isAdded()) {
                                Toast.makeText(requireContext(), R.string.lyrics_open_error,
                                        Toast.LENGTH_LONG).show();
                            }
                            if (request == operation && Objects.equals(trackKey, key) && getView() != null) {
                                Song song = playback.getCurrentSong().getValue();
                                if (Objects.equals(trackKey, keyFor(song))) load(song);
                            }
                        });
                    }
                });
            });

    public static void show(@NonNull FragmentManager manager) {
        if (!manager.isStateSaved() && manager.findFragmentByTag(TAG) == null) {
            new LyricsDialogFragment().showNow(manager, TAG);
        }
    }

    @Override public void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        if (state != null) pendingKey = state.getString(PICK_KEY);
    }

    @Override public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(PICK_KEY, pendingKey);
    }

    @NonNull @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle state) {
        return inflater.inflate(R.layout.sheet_lyrics, container, false);
    }

    @Override public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        super.onViewCreated(view, state);
        store = new LyricsStore(requireContext());
        drafts = new ViewModelProvider(this).get(DraftState.class);
        playback = new ViewModelProvider(requireActivity()).get(PlaybackViewModel.class);
        title = view.findViewById(R.id.lyrics_song_title);
        message = view.findViewById(R.id.lyrics_message);
        timing = view.findViewById(R.id.lyrics_reset_timing);
        timingControls = view.findViewById(R.id.lyrics_timing_controls);
        earlier = view.findViewById(R.id.lyrics_earlier);
        later = view.findViewById(R.id.lyrics_later);
        choose = view.findViewById(R.id.lyrics_choose_file);
        remove = view.findViewById(R.id.lyrics_remove_file);
        restorePrevious = view.findViewById(R.id.lyrics_restore_previous);
        lookup = view.findViewById(R.id.lyrics_lookup);
        lyricsSource = view.findViewById(R.id.lyrics_source);
        jumpToLine = view.findViewById(R.id.lyrics_jump);
        lines = view.findViewById(R.id.lyrics_lines);
        layoutManager = new LinearLayoutManager(requireContext());
        adapter = new LineAdapter();
        lines.setLayoutManager(layoutManager);
        lines.setAdapter(adapter);
        lines.setItemAnimator(null);
        lines.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING && lyrics != null && lyrics.timed) {
                    followPlayback = false;
                    jumpToLine.setVisibility(View.VISIBLE);
                }
            }
        });
        jumpToLine.setOnClickListener(button -> {
            followPlayback = true;
            jumpToLine.setVisibility(View.GONE);
            centerLine(adapter.activeLine);
        });

        PlaybackSheetTheme.observe(this, tokens -> {
            palette = tokens;
            PlaybackSheetTheme.text(view, tokens.getDialogTextColor(),
                    R.id.lyrics_heading, R.id.lyrics_song_title);
            lyricsSource.setTextColor(tokens.getDialogSecondaryTextColor());
            message.setTextColor(tokens.getDialogSecondaryTextColor());
            PlaybackSheetTheme.buttons(view, tokens, R.id.lyrics_close, R.id.lyrics_choose_file,
                    R.id.lyrics_remove_file, R.id.lyrics_lookup, R.id.lyrics_earlier,
                    R.id.lyrics_reset_timing, R.id.lyrics_later, R.id.lyrics_jump);
            adapter.notifyItemRangeChanged(0, adapter.getItemCount());
        });

        view.findViewById(R.id.lyrics_close).setOnClickListener(button -> dismiss());
        choose.setOnClickListener(button -> showAddLyrics());
        remove.setOnClickListener(button -> {
            String key = trackKey;
            if (key == null) return;
            LyricsStore destination = store;
            LyricsStore.Origin removed = origin;
            IO.execute(() -> destination.remove(key, removed));
            load(playback.getCurrentSong().getValue());
        });
        restorePrevious.setOnClickListener(button -> confirmRestorePrevious());
        lookup.setOnClickListener(button -> confirmLookup());
        earlier.setOnClickListener(button -> setAdjustment(adjustment - STEP_MS));
        later.setOnClickListener(button -> setAdjustment(adjustment + STEP_MS));
        timing.setOnClickListener(button -> setAdjustment(0));

        playback.getCurrentSong().observe(getViewLifecycleOwner(), song -> {
            title.setText(song == null ? "" : song.getTitle());
            if (!Objects.equals(trackKey, keyFor(song))) load(song);
        });
        if (trackKey == null) load(playback.getCurrentSong().getValue());
    }

    @Override public void onStart() {
        super.onStart();
        BottomSheetDialog dialog = (BottomSheetDialog) getDialog();
        if (dialog != null) {
            View sheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (sheet != null) {
                int screenHeight = getResources().getConfiguration().screenHeightDp;
                sheet.getLayoutParams().height = Math.round(screenHeight * 0.9f
                        * getResources().getDisplayMetrics().density);
                sheet.requestLayout();
            }
            dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
            dialog.getBehavior().setSkipCollapsed(true);
        }
        visible = true;
        restartClock();
    }

    @Override public void onStop() {
        visible = false;
        MAIN.removeCallbacks(clock);
        super.onStop();
    }

    @Override public void onDestroyView() {
        dismissDraftDialog();
        ++operation;
        trackKey = null;
        lyrics = null;
        lines.setAdapter(null);
        lines = null;
        adapter = null;
        layoutManager = null;
        title = null;
        message = null;
        timing = null;
        timingControls = null;
        earlier = null;
        later = null;
        choose = null;
        remove = null;
        lookup = null;
        lyricsSource = null;
        jumpToLine = null;
        super.onDestroyView();
    }

    private void load(@Nullable Song song) {
        String key = keyFor(song);
        if (drafts.draft != null && key != null && !key.equals(drafts.draft.key)) {
            dismissDraftDialog();
            drafts.draft = null;
        }
        trackKey = key;
        int request = ++operation;
        showResult(new LyricsStore.Result(null, LyricsStore.Origin.NONE));
        if (key == null || song == null) {
            message.setText(R.string.lyrics_unavailable);
            return;
        }
        loading = true;
        updateLookupButton();
        message.setText(R.string.lyrics_loading);
        long id = song.getId();
        LyricsStore source = store;
        IO.execute(() -> {
            LyricsStore.Result result;
            try {
                result = source.read(key, id);
            } catch (IOException | RuntimeException ignored) {
                result = new LyricsStore.Result(null, LyricsStore.Origin.NONE);
            }
            LyricsStore.Result loaded = result;
            MAIN.post(() -> {
                if (request == operation && getView() != null) {
                    showResult(loaded);
                    restoreDraft();
                }
            });
        });
    }

    private void confirmLookup() {
        Song song = playback.getCurrentSong().getValue();
        String key = keyFor(song);
        if (song == null || key == null || !key.equals(trackKey) || loading) return;

        View form = getLayoutInflater().inflate(R.layout.dialog_lyrics_search, null);
        EditText track = form.findViewById(R.id.lyrics_search_track);
        EditText artist = form.findViewById(R.id.lyrics_search_artist);
        String initialArtist = LyricsQuery.primaryArtist(song.getArtist());
        String initialTitle = LyricsQuery.searchTitle(song.getTitle(), song.getAlbum(), initialArtist);
        Draft draft = drafts.draft;
        if (draft == null || draft.paste || !key.equals(draft.key)) {
            draft = new Draft(key, false, false, initialTitle, initialArtist);
        }
        track.setText(draft.first);
        artist.setText(draft.second);
        AlertDialog dialog = MorphismThemeManager.createDialogBuilder(requireContext())
                .setTitle(R.string.lyrics_lookup)
                .setView(form)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.lyrics_lookup_confirm, null)
                .show();
        retainDraft(dialog, draft, track, artist);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            String searchTitle = track.getText().toString().trim();
            if (searchTitle.isEmpty()) {
                track.setError(getString(R.string.lyrics_lookup_title_required));
                return;
            }
            String searchArtist = artist.getText().toString().trim();
            dialog.dismiss();
            if (!key.equals(trackKey) || loading || getView() == null) return;
            String album = initialTitle.equals(searchTitle) && initialArtist.equals(searchArtist)
                    ? TagNoise.stripAlbumNoise(song.getAlbum()) : "";
            lookup(song, key, searchTitle, searchArtist, album);
        });
    }

    private void lookup(Song song, String key, String searchTitle, String artist, String album) {
        int request = ++operation;
        Long playbackDuration = playback.getDurationMs().getValue();
        long duration = playbackDuration == null || playbackDuration <= 0
                ? song.getDuration() : playbackDuration;
        long roundedSeconds = Math.round(duration / 1000.0);
        long seconds = roundedSeconds >= 1 && roundedSeconds <= 3600 ? roundedSeconds : 0;
        Context context = requireContext().getApplicationContext();
        loading = true;
        updateLookupButton();
        message.setText(R.string.lyrics_lookup_loading);
        NETWORK.execute(() -> {
            try {
                LrclibClient.Result found = LrclibClient.lookup(context, searchTitle, artist, album, seconds);
                MAIN.post(() -> {
                    if (request != operation || getView() == null) return;
                    if (found.matched != null) saveLyrics(key, found.matched, false);
                    else if (!found.alternatives.isEmpty()) showAlternatives(key, seconds, found.alternatives);
                    else showLookupStatus(request, R.string.lyrics_lookup_missing);
                });
            } catch (LrclibClient.RetryLaterException ignored) {
                showLookupStatus(request, R.string.lyrics_lookup_throttled);
            } catch (IOException | JSONException | RuntimeException error) {
                android.util.Log.w("SwaraLyrics", "Lookup failed: " + error.getClass().getSimpleName());
                showLookupStatus(request, R.string.lyrics_lookup_error);
            }
        });
    }

    private void showAlternatives(String key, long seconds, List<LyricsQuery.Candidate> candidates) {
        int request = operation;
        loading = false;
        updateLookupButton();
        message.setText(R.string.lyrics_lookup_choose_hint);
        CharSequence[] labels = new CharSequence[candidates.size()];
        for (int i = 0; i < labels.length; i++) {
            LyricsQuery.Candidate candidate = candidates.get(i);
            String details = candidate.artist;
            if (!candidate.album.isEmpty()) details = details.isEmpty() ? candidate.album : details + " · " + candidate.album;
            if (candidate.seconds > 0) {
                String duration = String.format(java.util.Locale.getDefault(), "%d:%02d",
                        candidate.seconds / 60, candidate.seconds % 60);
                details = details.isEmpty() ? duration : details + " · " + duration;
            }
            String mode = getString(candidate.canSync(seconds) ? R.string.lyrics_synced : R.string.lyrics_plain);
            labels[i] = candidate.title + "\n" + (details.isEmpty() ? mode : details + " · " + mode);
        }
        MorphismThemeManager.createDialogBuilder(requireContext())
                .setTitle(R.string.lyrics_lookup_choose)
                .setItems(labels, (dialog, which) -> {
                    if (request == operation && key.equals(trackKey) && getView() != null) {
                        saveLyrics(key, candidates.get(which).lyricsFor(seconds), false);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showAddLyrics() {
        String key = trackKey;
        if (key == null) return;
        boolean editable = origin == LyricsStore.Origin.FILE;
        boolean hasLyrics = origin != LyricsStore.Origin.NONE;
        java.util.ArrayList<String> labels = new java.util.ArrayList<>();
        if (editable) labels.add(getString(R.string.lyrics_edit));
        labels.add(getString(R.string.lyrics_paste));
        labels.add(getString(R.string.lyrics_choose_file));
        if (hasLyrics) labels.add(getString(R.string.lyrics_lookup));
        MorphismThemeManager.createDialogBuilder(requireContext())
                .setTitle(hasLyrics ? R.string.lyrics_options : R.string.lyrics_add)
                .setItems(labels.toArray(new String[0]), (dialog, which) -> {
                    if (!key.equals(trackKey) || getView() == null) return;
                    if (editable && which == 0) {
                        editLocalLyrics(key);
                        return;
                    }
                    int option = editable ? which - 1 : which;
                    if (option == 0) showPaste(key, null);
                    else if (option == 1) {
                        pendingKey = key;
                        picker.launch(new String[]{"*/*"});
                    } else confirmLookup();
                })
                .show();
    }

    private void editLocalLyrics(String key) {
        LyricsStore destination = store;
        IO.execute(() -> {
            try {
                String text = destination.readLocalText(key);
                MAIN.post(() -> {
                    if (key.equals(trackKey) && getView() != null) showPaste(key, text);
                });
            } catch (IOException error) {
                MAIN.post(() -> {
                    if (key.equals(trackKey) && getView() != null) {
                        Toast.makeText(requireContext(), R.string.lyrics_open_error, Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
    }

    private void showPaste(String key, @Nullable String existing) {
        Draft draft = drafts.draft;
        if (draft == null || !draft.paste || !key.equals(draft.key)) {
            draft = new Draft(key, true, existing != null, existing, null);
        }
        View form = getLayoutInflater().inflate(R.layout.dialog_lyrics_paste, null);
        EditText input = form.findViewById(R.id.lyrics_paste_input);
        input.setText(draft.first);
        AlertDialog dialog = MorphismThemeManager.createDialogBuilder(requireContext())
                .setTitle(draft.editing ? R.string.lyrics_edit : R.string.lyrics_paste)
                .setView(form)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.lyrics_save, null)
                .show();
        retainDraft(dialog, draft, input, null);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            String text = input.getText().toString();
            if (!Lyrics.parse(text).hasText()) {
                input.setError(getString(R.string.lyrics_paste_required));
                return;
            }
            dialog.dismiss();
            if (key.equals(trackKey) && getView() != null) saveLyrics(key, text, true);
        });
    }

    private void restoreDraft() {
        Draft draft = drafts.draft;
        if (draft == null || draftDialog != null || !draft.key.equals(trackKey)) return;
        if (draft.paste) showPaste(draft.key, null);
        else confirmLookup();
    }

    private void retainDraft(AlertDialog dialog, Draft draft, EditText first, @Nullable EditText second) {
        drafts.draft = draft;
        draftDialog = dialog;
        watch(first, value -> draft.first = value);
        if (second != null) watch(second, value -> draft.second = value);
        dialog.setOnDismissListener(ignored -> {
            if (draftDialog != dialog) return;
            draftDialog = null;
            if (getActivity() == null || !requireActivity().isChangingConfigurations()) drafts.draft = null;
        });
    }

    private void dismissDraftDialog() {
        if (draftDialog == null) return;
        draftDialog.setOnDismissListener(null);
        draftDialog.dismiss();
        draftDialog = null;
    }

    private static void watch(EditText input, java.util.function.Consumer<String> changed) {
        input.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                changed.accept(text.toString());
            }
            @Override public void afterTextChanged(android.text.Editable text) {}
        });
    }

    private void saveLyrics(String key, String text, boolean pasted) {
        Lyrics replacement = Lyrics.parse(text);
        if (!replacement.hasText()) return;
        StringBuilder preview = new StringBuilder();
        preview.append(getString(replacement.timed ? R.string.lyrics_synced : R.string.lyrics_plain));
        appendPreview(preview, replacement);
        if (lyrics != null && lyrics.hasText()) {
            preview.append("\n\n").append(getString(R.string.lyrics_current_preview));
            appendPreview(preview, lyrics);
            preview.append("\n\n").append(getString(R.string.lyrics_replacement_preview));
            appendPreview(preview, replacement);
            MorphismThemeManager.createDialogBuilder(requireContext())
                    .setTitle(R.string.lyrics_review_replacement)
                    .setMessage(preview.toString())
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.lyrics_replace, (dialog, which) -> saveLyricsNow(key, text, pasted))
                    .show();
            return;
        }
        MorphismThemeManager.createDialogBuilder(requireContext())
                .setTitle(R.string.lyrics_preview)
                .setMessage(preview.toString())
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.lyrics_save, (dialog, which) -> saveLyricsNow(key, text, pasted))
                .show();
    }

    private void appendPreview(StringBuilder out, Lyrics value) {
        int limit = Math.min(4, value.lines.size());
        for (int i = 0; i < limit; i++) out.append('\n').append(value.lines.get(i).text);
        if (value.lines.size() > limit) out.append("\n…");
    }

    private void saveLyricsNow(String key, String text, boolean pasted) {
        int request = ++operation;
        LyricsStore destination = store;
        String previous = lyrics == null || !lyrics.hasText() ? null : serializeLyrics(lyrics);
        loading = true;
        updateLookupButton();
        message.setText(R.string.lyrics_loading);
        IO.execute(() -> {
            try {
                if (previous != null) destination.savePrevious(key, previous);
                LyricsStore.Result result;
                if (pasted) {
                    result = new LyricsStore.Result(destination.importText(key, text), LyricsStore.Origin.FILE);
                } else {
                    destination.saveLookup(key, text);
                    result = destination.read(key, Long.parseLong(key));
                }
                MAIN.post(() -> {
                    if (request == operation && getView() != null) showResult(result);
                });
            } catch (IOException | RuntimeException error) {
                MAIN.post(() -> {
                    if (request != operation || getView() == null) return;
                    Toast.makeText(requireContext(), R.string.lyrics_save_error, Toast.LENGTH_LONG).show();
                    load(playback.getCurrentSong().getValue());
                });
            }
        });
    }

    private static String serializeLyrics(Lyrics value) {
        StringBuilder text = new StringBuilder();
        if (value.timed) {
            text.append("[offset:").append(value.fileOffsetMs).append("]\n");
            for (Lyrics.Line line : value.lines) {
                long ms = Math.max(0, line.timeMs);
                text.append(String.format(java.util.Locale.ROOT, "[%02d:%02d.%02d]",
                        ms / 60_000, (ms / 1_000) % 60, (ms % 1_000) / 10));
                text.append(line.text).append('\n');
            }
        } else {
            for (Lyrics.Line line : value.lines) text.append(line.text).append('\n');
        }
        return text.toString();
    }

    private void confirmRestorePrevious() {
        String key = trackKey;
        if (key == null || !store.hasPrevious(key)) return;
        MorphismThemeManager.createDialogBuilder(requireContext())
                .setTitle(R.string.lyrics_restore_previous)
                .setMessage(R.string.lyrics_restore_previous_confirm)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.lyrics_restore, (dialog, which) -> {
                    LyricsStore destination = store;
                    IO.execute(() -> {
                        try {
                            Lyrics restored = destination.restorePrevious(key);
                            MAIN.post(() -> {
                                if (!key.equals(trackKey) || getView() == null) return;
                                showResult(new LyricsStore.Result(restored, LyricsStore.Origin.FILE));
                            });
                        } catch (IOException error) {
                            MAIN.post(() -> {
                                if (key.equals(trackKey) && getView() != null) {
                                    Toast.makeText(requireContext(), R.string.lyrics_save_error, Toast.LENGTH_LONG).show();
                                }
                            });
                        }
                    });
                }).show();
    }

    private void showLookupStatus(int request, int text) {
        MAIN.post(() -> {
            if (request != operation || getView() == null) return;
            loading = false;
            updateLookupButton();
            message.setText(text);
        });
    }

    private void updateLookupButton() {
        Song song = playback.getCurrentSong().getValue();
        boolean metadataPresent = song != null && !song.getTitle().trim().isEmpty();
        lookup.setVisibility(trackKey != null && origin == LyricsStore.Origin.NONE && metadataPresent
                ? View.VISIBLE : View.GONE);
        lookup.setEnabled(!loading);
    }

    @Nullable private static String keyFor(@Nullable Song song) {
        return song == null || song.getId() <= 0 ? null
                : LyricsStore.trackKey(song.getId());
    }

    private void showResult(LyricsStore.Result result) {
        lyrics = result.lyrics;
        origin = result.origin;
        loading = false;
        adjustment = trackKey == null ? 0 : store.adjustment(trackKey);
        adapter.activeLine = -1;
        adapter.activeWord = -1;
        adapter.notifyDataSetChanged();
        layoutManager.scrollToPositionWithOffset(0, 0);
        boolean hasLyrics = lyrics != null && lyrics.hasText();
        followPlayback = true;
        jumpToLine.setVisibility(View.GONE);
        lines.setVisibility(hasLyrics ? View.VISIBLE : View.GONE);
        message.setVisibility(hasLyrics ? View.GONE : View.VISIBLE);
        if (!hasLyrics) message.setText(R.string.lyrics_empty);
        choose.setEnabled(trackKey != null);
        ((TextView) choose).setText(hasLyrics ? R.string.lyrics_options : R.string.lyrics_add);
        lyricsSource.setVisibility(hasLyrics ? View.VISIBLE : View.GONE);
        if (hasLyrics) {
            int name = origin == LyricsStore.Origin.LRCLIB ? R.string.lyrics_source_lrclib
                    : origin == LyricsStore.Origin.EMBEDDED ? R.string.lyrics_source_embedded : R.string.lyrics_source_local;
            lyricsSource.setText(getString(R.string.lyrics_source_format, getString(name),
                    getString(lyrics.timed ? R.string.lyrics_synced : R.string.lyrics_plain)));
        }
        boolean removable = origin == LyricsStore.Origin.FILE || origin == LyricsStore.Origin.LRCLIB;
        remove.setVisibility(removable ? View.VISIBLE : View.GONE);
        remove.setText(origin == LyricsStore.Origin.LRCLIB
                ? R.string.lyrics_remove_lookup : R.string.lyrics_remove_file);
        restorePrevious.setVisibility(trackKey != null && store.hasPrevious(trackKey) ? View.VISIBLE : View.GONE);
        updateLookupButton();
        timingControls.setVisibility(hasLyrics && lyrics.timed ? View.VISIBLE : View.GONE);
        updateAdjustmentLabel();
        restartClock();
    }

    private void setAdjustment(int offset) {
        if (trackKey == null) return;
        adjustment = Math.max(-MAX_ADJUSTMENT_MS, Math.min(MAX_ADJUSTMENT_MS, offset));
        store.setAdjustment(trackKey, adjustment);
        updateAdjustmentLabel();
        updateHighlight();
    }

    private void updateAdjustmentLabel() {
        timing.setText(getString(R.string.lyrics_timing, adjustment));
        timing.setContentDescription(getString(R.string.lyrics_timing, adjustment) + ". "
                + getString(R.string.lyrics_reset_timing));
        timing.setEnabled(adjustment != 0);
        earlier.setEnabled(adjustment > -MAX_ADJUSTMENT_MS);
        later.setEnabled(adjustment < MAX_ADJUSTMENT_MS);
    }

    private void restartClock() {
        MAIN.removeCallbacks(clock);
        if (visible && lyrics != null && lyrics.timed) MAIN.post(clock);
    }

    private void updateHighlight() {
        if (lyrics == null || !lyrics.timed) return;
        long position = playback.readPlaybackPositionMs();
        int next = lyrics.activeLine(position, adjustment);
        int word = lyrics.activeWord(next, position, adjustment);
        int previous = adapter.activeLine;
        if (previous == next && adapter.activeWord == word) return;

        adapter.activeLine = next;
        adapter.activeWord = word;
        if (previous >= 0 && previous != next) adapter.notifyItemChanged(previous);
        if (next >= 0) adapter.notifyItemChanged(next);

        if (followPlayback && previous != next && lines.getScrollState() == RecyclerView.SCROLL_STATE_IDLE) centerLine(next);
    }

    private void centerLine(int index) {
        if (index < 0) layoutManager.scrollToPositionWithOffset(0, 0);
        else layoutManager.scrollToPositionWithOffset(index, lines.getHeight() / 3);
    }

    private final class LineAdapter extends RecyclerView.Adapter<LineHolder> {
        int activeLine = -1;
        int activeWord = -1;

        @NonNull @Override public LineHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            return new LineHolder((TextView) LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_lyrics_line, parent, false));
        }

        @Override public void onBindViewHolder(@NonNull LineHolder holder, int index) {
            Lyrics.Line line = lyrics.lines.get(index);
            boolean active = index == activeLine && !line.text.trim().isEmpty();
            TextView row = holder.row;
            row.setSelected(active);
            int lineColor = palette != null
                    ? (active ? palette.getDialogTextColor() : palette.getDialogSecondaryTextColor())
                    : MaterialColors.getColor(row, active ? com.google.android.material.R.attr.colorOnSurface
                            : com.google.android.material.R.attr.colorOnSurfaceVariant);
            row.setTextColor(lineColor);
            row.setTypeface(null, active ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            if (active && activeWord >= 0) {
                Lyrics.Word word = line.words.get(activeWord);
                SpannableString styled = new SpannableString(line.text);
                int wordColor = palette != null ? palette.getReadableAccentColor()
                        : MaterialColors.getColor(row, com.google.android.material.R.attr.colorPrimary);
                styled.setSpan(new ForegroundColorSpan(wordColor),
                        word.start, word.end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                row.setText(styled);
            } else {
                row.setText(line.text);
            }
            boolean seekable = lyrics.timed && !line.text.trim().isEmpty();
            row.setOnClickListener(seekable ? view -> {
                int current = holder.getBindingAdapterPosition();
                if (current != RecyclerView.NO_POSITION
                        && Objects.equals(trackKey, keyFor(playback.getCurrentSong().getValue()))) {
                    playback.seekTo(lyrics.seekPosition(current, adjustment));
                    updateHighlight();
                }
            } : null);
            row.setClickable(seekable);
            row.setFocusable(seekable);
        }

        @Override public int getItemCount() {
            return lyrics == null ? 0 : lyrics.lines.size();
        }
    }

    private static final class LineHolder extends RecyclerView.ViewHolder {
        final TextView row;

        LineHolder(TextView row) {
            super(row);
            this.row = row;
        }
    }
}
