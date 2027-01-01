package com.psthetech.swara.ui.adapter;

import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

import com.psthetech.swara.R;
import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.ui.theme.DesignTokens;
import com.psthetech.swara.ui.theme.MorphismThemeManager;
import com.psthetech.swara.util.ArtworkHelper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Adapter for the playback queue sheet.
 *
 * Supports:
 *  - Tap-to-skip (OnQueueItemClickListener)
 *  - Drag-to-reorder via the drag handle (OnStartDragListener)
 *  - "Now playing" highlight on the current song
 *
 * NOTE: The adapter owns an internal mutable list for drag purposes so that
 * real-time swap feedback is smooth. The authoritative order lives in ExoPlayer.
 */
public class QueueAdapter extends RecyclerView.Adapter<QueueAdapter.QueueViewHolder> {

    // ===== Callback interfaces =====

    public interface OnQueueItemClickListener {
        void onItemClick(int position, Song song);
    }

    public interface OnStartDragListener {
        void onStartDrag(RecyclerView.ViewHolder viewHolder);
    }

    public interface OnItemMoveListener {
        void onItemMove(int fromPosition, int toPosition);
    }

    public interface OnItemRemoveListener {
        void onItemRemove(int position);
    }

    // ===== State =====

    private final OnQueueItemClickListener clickListener;
    private final OnStartDragListener dragListener;
    private final OnItemMoveListener moveListener;
    private final OnItemRemoveListener removeListener;
    private int currentPlayingPosition = RecyclerView.NO_POSITION;

    /** Mutable working copy used for in-place drag swaps. */
    private List<Song> items = new ArrayList<>();

    public QueueAdapter(OnQueueItemClickListener clickListener,
                        OnStartDragListener dragListener,
                        OnItemMoveListener moveListener,
                        OnItemRemoveListener removeListener) {
        this.clickListener = clickListener;
        this.dragListener  = dragListener;
        this.moveListener  = moveListener;
        this.removeListener = removeListener;
        setHasStableIds(false); // positions change on drag; stable IDs would confuse RecyclerView
    }

    // ===== Data =====

    public void submitList(List<Song> newItems) {
        this.items = newItems != null ? new ArrayList<>(newItems) : new ArrayList<>();
        notifyDataSetChanged();
    }

    /** Called by ItemTouchHelper during drag; swaps items in-place for live feedback. */
    public boolean onItemMove(int from, int to) {
        if (from < 0 || to < 0 || from >= items.size() || to >= items.size()) return false;
        if (from == to) return false;
        items.add(to, items.remove(from));
        if (currentPlayingPosition == from) currentPlayingPosition = to;
        else if (from < currentPlayingPosition && currentPlayingPosition <= to) currentPlayingPosition--;
        else if (to <= currentPlayingPosition && currentPlayingPosition < from) currentPlayingPosition++;
        notifyItemMoved(from, to);
        if (moveListener != null) moveListener.onItemMove(from, to);
        return true;
    }

    public void setCurrentPlayingPosition(int position) {
        int previous = currentPlayingPosition;
        if (position == previous) return;
        currentPlayingPosition = position;
        if (previous >= 0 && previous < items.size()) notifyItemChanged(previous);
        if (position >= 0 && position < items.size()) notifyItemChanged(position);
    }

    public List<Song> getCurrentList() {
        return Collections.unmodifiableList(items);
    }

    // ===== RecyclerView.Adapter =====

    @Override
    public int getItemCount() {
        return items.size();
    }

    @NonNull
    @Override
    public QueueViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_queue_song, parent, false);
        return new QueueViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull QueueViewHolder holder, int position) {
        Song song = items.get(position);
        boolean isPlaying = position == currentPlayingPosition;
        holder.bind(song, isPlaying, clickListener);
        holder.ivDragHandle.setOnClickListener(anchor -> showItemActions(holder, anchor));
        holder.ivDragHandle.setOnLongClickListener(anchor -> {
            dragListener.onStartDrag(holder);
            return true;
        });
    }

    private void showItemActions(QueueViewHolder holder, View anchor) {
        int position = holder.getBindingAdapterPosition();
        if (position == RecyclerView.NO_POSITION) return;
        PopupMenu menu = new PopupMenu(anchor.getContext(), anchor);
        menu.getMenu().add(0, R.string.queue_move_up, 0, R.string.queue_move_up).setEnabled(position > 0);
        menu.getMenu().add(0, R.string.queue_move_down, 1, R.string.queue_move_down)
                .setEnabled(position + 1 < items.size());
        menu.getMenu().add(0, R.string.queue_remove_item, 2,
                position == currentPlayingPosition ? R.string.queue_remove_current : R.string.queue_remove_item);
        menu.setOnMenuItemClickListener(item -> {
            int current = holder.getBindingAdapterPosition();
            if (current == RecyclerView.NO_POSITION) return false;
            int action = item.getItemId();
            if (action == R.string.queue_move_up) return onItemMove(current, current - 1);
            if (action == R.string.queue_move_down) return onItemMove(current, current + 1);
            removeListener.onItemRemove(current);
            return true;
        });
        menu.show();
    }

    @Override
    public void onViewRecycled(@NonNull QueueViewHolder holder) {
        super.onViewRecycled(holder);
        ArtworkHelper.clear(holder.itemView.getContext(), holder.queueSongArt);
        holder.queueSongArt.setImageDrawable(null);
        holder.itemView.setBackgroundResource(R.drawable.ripple_item);
        holder.queueSongTitle.setTypeface(null, android.graphics.Typeface.NORMAL);
        holder.itemView.setScaleX(1.0f);
        holder.itemView.setScaleY(1.0f);
        holder.itemView.setAlpha(1.0f);
        holder.itemView.setTranslationX(0f);
        holder.itemView.setTranslationY(0f);
    }

    private static void applyPlaybackGlow(QueueViewHolder holder, boolean isPlaying, DesignTokens tokens) {
        if (isPlaying && tokens != null) {
            GradientDrawable glow = new GradientDrawable();
            glow.setShape(GradientDrawable.RECTANGLE);
            glow.setColor(tokens.getPlaybackSurfaceColor());
            float density = holder.itemView.getContext().getResources().getDisplayMetrics().density;
            glow.setCornerRadius(tokens.getCornerRadiusDp() * density);
            glow.setStroke(Math.max(1, Math.round(1.5f * density)), tokens.getPlaybackStrokeColor());
            holder.itemView.setBackground(glow);
        } else {
            holder.itemView.setBackgroundResource(R.drawable.ripple_item);
        }
    }

    // ===== ViewHolder =====

    static class QueueViewHolder extends RecyclerView.ViewHolder {
        final ImageView queuePlayingIndicator;
        final ImageView queueSongArt;
        final TextView  queueSongTitle;
        final TextView  queueSongArtist;
        final ImageView ivDragHandle;

        QueueViewHolder(@NonNull View itemView) {
            super(itemView);
            queuePlayingIndicator = itemView.findViewById(R.id.queuePlayingIndicator);
            queueSongArt          = itemView.findViewById(R.id.queueSongArt);
            queueSongTitle        = itemView.findViewById(R.id.queueSongTitle);
            queueSongArtist       = itemView.findViewById(R.id.queueSongArtist);
            ivDragHandle          = itemView.findViewById(R.id.ivDragHandle);
        }

        void bind(Song song, boolean isPlaying, OnQueueItemClickListener clickListener) {

            queueSongTitle.setText(song.getTitle());
            queueSongArtist.setText(song.getArtist());
            queueSongTitle.setTypeface(null, isPlaying ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            ViewCompat.setStateDescription(itemView, isPlaying
                    ? itemView.getResources().getString(R.string.queue_current_track) : null);
            ivDragHandle.setContentDescription(itemView.getResources().getString(
                    R.string.queue_item_options, song.getTitle()));

            DesignTokens tokens = MorphismThemeManager.getInstance().getCurrentTokens();
            if (tokens != null) {
                queueSongTitle.setTextColor(
                        isPlaying ? tokens.getReadableAccentColor() : tokens.getTextPrimaryColor());
                queueSongArtist.setTextColor(tokens.getTextSecondaryColor());
                if (queuePlayingIndicator != null) {
                    queuePlayingIndicator.setColorFilter(tokens.getPlaybackIconColor());
                }
                if (ivDragHandle != null) {
                    ivDragHandle.setColorFilter(tokens.getTextSecondaryColor());
                }
            }

            applyPlaybackGlow(this, isPlaying, tokens);

            if (queuePlayingIndicator != null) {
                queuePlayingIndicator.setVisibility(isPlaying ? View.VISIBLE : View.GONE);
            }

            ArtworkHelper.loadSongArt(itemView.getContext(), song, queueSongArt);

            itemView.setOnClickListener(v -> {
                int position = getBindingAdapterPosition();
                if (position != RecyclerView.NO_POSITION) clickListener.onItemClick(position, song);
            });
        }
    }

    // ===== ItemTouchHelper callback (used by QueueFragment) =====

    public static class DragCallback extends ItemTouchHelper.SimpleCallback {

        private final QueueAdapter adapter;

        public DragCallback(QueueAdapter adapter) {
            super(ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0);
            this.adapter = adapter;
        }

        @Override
        public boolean onMove(@NonNull RecyclerView rv,
                              @NonNull RecyclerView.ViewHolder from,
                              @NonNull RecyclerView.ViewHolder to) {
            return adapter.onItemMove(from.getAdapterPosition(), to.getAdapterPosition());
        }

        @Override
        public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
            // No swipe-to-dismiss in the queue
        }

        @Override
        public boolean isLongPressDragEnabled() {
            // Drag only via the handle; long-press drag is disabled to keep tap-to-skip reliable.
            return false;
        }
    }
}
