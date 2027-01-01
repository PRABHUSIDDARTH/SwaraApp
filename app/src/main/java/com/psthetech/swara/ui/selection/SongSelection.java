package com.psthetech.swara.ui.selection;

import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.appbar.MaterialToolbar;
import com.psthetech.swara.R;
import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.ui.MainActivity;
import com.psthetech.swara.ui.mood.MoodPickerDialog;
import com.psthetech.swara.ui.playlists.AddToPlaylistDialog;
import com.psthetech.swara.ui.share.SongShareHelper;
import com.psthetech.swara.ui.theme.DesignTokens;
import com.psthetech.swara.ui.theme.MorphismThemeManager;
import com.psthetech.swara.ui.viewmodel.FavoritesViewModel;
import com.psthetech.swara.ui.viewmodel.PlaybackViewModel;
import com.psthetech.swara.ui.viewmodel.PlaylistViewModel;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Multi-select for one song list: the bar at the top and the bulk versions of the row menu.
 * The selection belongs to the fragment. The toolbar belongs to its current view.
 */
public final class SongSelection {
    private static final int PLAY_NEXT = 1;
    private static final int QUEUE = 2;
    private static final int PLAYLIST = 3;
    private static final int FAVORITE = 4;
    private static final int UNFAVORITE = 5;
    private static final int MOOD = 6;
    private static final int SHARE = 7;
    private static final int DELETE = 8;
    private static final int REMOVE = 9;
    private static final int ALL = 10;

    private final Fragment fragment;
    private final Supplier<List<Song>> songs;
    private final Runnable redraw;
    public static final class SavedSelection extends androidx.lifecycle.ViewModel {
        final SelectionModel<Song> model = new SelectionModel<>(SongSelection::keyOf);
    }

    private final SelectionModel<Song> model;
    private final OnBackPressedCallback back = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() {
            finish();
        }
    };
    @Nullable private Consumer<List<Song>> removeFromPlaylist;
    @Nullable private MaterialToolbar bar;

    /** Create in onViewCreated. */
    public SongSelection(@NonNull Fragment fragment, @NonNull Supplier<List<Song>> songs,
                         @NonNull Runnable redraw) {
        this.fragment = fragment;
        this.songs = songs;
        this.redraw = redraw;
        model = new androidx.lifecycle.ViewModelProvider(fragment).get(SavedSelection.class).model;
        LifecycleOwner owner = fragment.getViewLifecycleOwner();
        fragment.requireActivity().getOnBackPressedDispatcher().addCallback(owner, back);
        owner.getLifecycle().addObserver(new DefaultLifecycleObserver() {
            @Override public void onResume(@NonNull LifecycleOwner o) {
                if (model.size() > 0 && bar == null) {
                    showBar();
                    updateTitle();
                    redraw.run();
                }
            }

            @Override public void onPause(@NonNull LifecycleOwner o) {
                dismissBar();
            }

            @Override public void onDestroy(@NonNull LifecycleOwner o) {
                dismissBar();
            }
        });
    }

    public void setRemoveFromPlaylist(@Nullable Consumer<List<Song>> action) {
        removeFromPlaylist = action;
    }

    /** A playlist can hold one song twice, so its rows are told apart by occurrence. */
    private static long keyOf(Song song) {
        return song instanceof PlaylistViewModel.PlaylistTrack
                ? ((PlaylistViewModel.PlaylistTrack) song).occurrenceId : song.getId();
    }

    public boolean isActive() {
        return model.size() > 0;
    }

    public void start(@NonNull Song first) {
        model.clear();
        model.toggle(first);
        if (bar == null) showBar();
        refresh();
    }

    public void toggle(@NonNull Song song) {
        model.toggle(song);
        if (model.size() == 0) finish();
        else refresh();
    }

    public void finish() {
        model.clear();
        dismissBar();
        redraw.run();
    }

    private void dismissBar() {
        if (bar == null) return;
        if (bar.getParent() instanceof ViewGroup) ((ViewGroup) bar.getParent()).removeView(bar);
        bar = null;
        back.setEnabled(false);
    }

    /** Paints or clears the tick highlight on a row. */
    public void decorate(@NonNull View row, @NonNull Song song) {
        boolean ticked = isActive() && model.contains(song);
        row.setSelected(ticked);
        DesignTokens tokens = MorphismThemeManager.getInstance().getCurrentTokens();
        int accent = tokens != null ? tokens.getAccentColor() : 0xFF888888;
        if (!ticked) {
            row.setForeground(null);
            return;
        }
        ColorDrawable highlight = new ColorDrawable(ColorUtils.setAlphaComponent(accent, 0x38));
        Drawable check = AppCompatResources.getDrawable(row.getContext(), R.drawable.ic_song_selection_check);
        if (check == null) {
            row.setForeground(highlight);
            return;
        }
        check = check.mutate();
        check.setTint(tokens != null ? tokens.getReadableAccentColor() : 0xFF666666);
        LayerDrawable mark = new LayerDrawable(new Drawable[]{highlight, check});
        int size = Math.round(24 * row.getResources().getDisplayMetrics().density);
        int inset = Math.round(16 * row.getResources().getDisplayMetrics().density);
        mark.setLayerSize(1, size, size);
        mark.setLayerGravity(1, Gravity.END | Gravity.CENTER_VERTICAL);
        mark.setLayerInsetRelative(1, 0, 0, inset, 0);
        row.setForeground(mark);
    }

    private void showBar() {
        FragmentActivity activity = fragment.requireActivity();
        ViewGroup content = activity.findViewById(android.R.id.content);
        MaterialToolbar toolbar = new MaterialToolbar(activity);
        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(content);
        if (insets != null) {
            toolbar.setPadding(0, insets.getInsets(WindowInsetsCompat.Type.statusBars()).top, 0, 0);
        }
        toolbar.setElevation(16 * activity.getResources().getDisplayMetrics().density);
        toolbar.setClickable(true);
        toolbar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material);
        toolbar.setNavigationContentDescription(android.R.string.cancel);
        toolbar.setNavigationOnClickListener(v -> finish());

        Menu menu = toolbar.getMenu();
        // No icon, so the button reads "Add to playlist" instead of an unnamed glyph.
        menu.add(0, PLAYLIST, 0, R.string.add_to_playlist)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        menu.add(0, SHARE, 1, R.string.share).setIcon(R.drawable.ic_share)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        menu.add(0, PLAY_NEXT, 2, R.string.play_next);
        menu.add(0, QUEUE, 3, R.string.add_to_queue);
        menu.add(0, FAVORITE, 4, R.string.add_to_favorites);
        menu.add(0, UNFAVORITE, 5, R.string.remove_from_favorites);
        menu.add(0, MOOD, 6, R.string.set_mood);
        if (removeFromPlaylist != null) menu.add(0, REMOVE, 7, R.string.remove_from_playlist);
        menu.add(0, DELETE, 8, R.string.delete_from_device);
        menu.add(0, ALL, 9, R.string.select_all);
        toolbar.setOnMenuItemClickListener(this::onAction);

        DesignTokens tokens = MorphismThemeManager.getInstance().getCurrentTokens();
        if (tokens != null) {
            int ink = tokens.getTextPrimaryColor();
            toolbar.setBackgroundColor(tokens.getBackgroundColor());
            toolbar.setTitleTextColor(ink);
            for (int i = 0; i < toolbar.getChildCount(); i++) {
                if (toolbar.getChildAt(i) instanceof androidx.appcompat.widget.ActionMenuView) {
                    androidx.appcompat.widget.ActionMenuView actions =
                            (androidx.appcompat.widget.ActionMenuView) toolbar.getChildAt(i);
                    for (int j = 0; j < actions.getChildCount(); j++) {
                        if (actions.getChildAt(j) instanceof android.widget.TextView) {
                            ((android.widget.TextView) actions.getChildAt(j)).setTextColor(ink);
                        }
                    }
                }
            }
            toolbar.getNavigationIcon().mutate().setTint(ink);
            if (toolbar.getOverflowIcon() != null) toolbar.getOverflowIcon().mutate().setTint(ink);
            for (int i = 0; i < menu.size(); i++) {
                if (menu.getItem(i).getIcon() != null) menu.getItem(i).getIcon().mutate().setTint(ink);
            }
        }
        content.addView(toolbar, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        bar = toolbar;
        back.setEnabled(true);
    }

    private void refresh() {
        model.retain(songs.get());
        updateTitle();
        redraw.run();
    }

    private void updateTitle() {
        if (bar != null) {
            bar.setTitle(fragment.getResources().getQuantityString(
                    R.plurals.selected_songs, model.size(), model.size()));
        }
    }

    private boolean onAction(MenuItem item) {
        if (item.getItemId() == ALL) {
            model.selectAll(songs.get());
            refresh();
            return true;
        }
        List<Song> picked = model.selected(songs.get());
        if (picked.isEmpty()) return true;
        FragmentActivity activity = fragment.requireActivity();
        ViewModelProvider models = new ViewModelProvider(activity);
        switch (item.getItemId()) {
            case PLAY_NEXT: {
                PlaybackViewModel playback = models.get(PlaybackViewModel.class);
                // Each insert goes right after the current song, so add them last to first.
                for (int i = picked.size() - 1; i >= 0; i--) playback.playNext(picked.get(i));
                break;
            }
            case QUEUE:
                models.get(PlaybackViewModel.class).addAllToQueue(new ArrayList<>(picked));
                break;
            case PLAYLIST:
                AddToPlaylistDialog.show(activity, fragment.requireView(), picked,
                        models.get(PlaylistViewModel.class));
                return true;
            case FAVORITE:
            case UNFAVORITE: {
                FavoritesViewModel favorites = models.get(FavoritesViewModel.class);
                for (Song song : picked) {
                    if (item.getItemId() == FAVORITE) favorites.addFavorite(song);
                    else favorites.removeFavorite(song.getId());
                }
                break;
            }
            case MOOD:
                MoodPickerDialog.show(activity, picked);
                return true;
            case SHARE:
                SongShareHelper.shareSongFiles(activity, picked);
                return true;
            case DELETE:
                if (activity instanceof MainActivity) ((MainActivity) activity).promptDeleteSongs(picked);
                return true;
            case REMOVE:
                if (removeFromPlaylist != null) removeFromPlaylist.accept(picked);
                break;
            default:
                return false;
        }
        finish();
        return true;
    }
}
