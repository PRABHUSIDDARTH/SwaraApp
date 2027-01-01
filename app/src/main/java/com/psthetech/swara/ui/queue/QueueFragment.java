package com.psthetech.swara.ui.queue;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.psthetech.swara.R;
import com.psthetech.swara.domain.model.Song;
import com.psthetech.swara.ui.adapter.QueueAdapter;
import com.psthetech.swara.ui.nowplaying.PlaybackSheetTheme;
import com.psthetech.swara.ui.theme.MorphismThemeManager;
import com.psthetech.swara.ui.viewmodel.PlaybackViewModel;

/**
 * Queue bottom sheet — shows the current playback queue.
 *
 * Features:
 *  - Tap a song to skip to it
 *  - Hold the row actions button to drag, or tap it for queue actions
 */
public class QueueFragment extends BottomSheetDialogFragment
        implements QueueAdapter.OnQueueItemClickListener,
                   QueueAdapter.OnStartDragListener,
                   QueueAdapter.OnItemMoveListener {

    private PlaybackViewModel playbackViewModel;
    private RecyclerView recyclerView;
    private QueueAdapter queueAdapter;
    private ItemTouchHelper itemTouchHelper;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_queue, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        playbackViewModel = new ViewModelProvider(requireActivity()).get(PlaybackViewModel.class);

        recyclerView  = view.findViewById(R.id.recyclerView);
        View clearUpcoming = view.findViewById(R.id.btnClearQueue);
        View stopAndClear = view.findViewById(R.id.btnStopAndClear);
        View empty = view.findViewById(R.id.queue_empty_state);

        queueAdapter = new QueueAdapter(this, this, this, playbackViewModel::removeFromQueue);
        recyclerView.setLayoutManager(new LinearLayoutManager(getContext()));
        recyclerView.setAdapter(queueAdapter);

        // Attach ItemTouchHelper for drag-to-reorder via the drag handle
        QueueAdapter.DragCallback dragCallback = new QueueAdapter.DragCallback(queueAdapter);
        itemTouchHelper = new ItemTouchHelper(dragCallback);
        itemTouchHelper.attachToRecyclerView(recyclerView);

        clearUpcoming.setOnClickListener(v -> playbackViewModel.clearUpcomingQueueItems());
        stopAndClear.setOnClickListener(v -> MorphismThemeManager.createDialogBuilder(requireContext())
                .setTitle(R.string.queue_stop_and_clear)
                .setMessage(R.string.queue_stop_and_clear_confirmation)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.queue_stop_and_clear,
                        (dialog, which) -> playbackViewModel.clearQueue())
                .show());

        PlaybackSheetTheme.observe(this, tokens -> {
            PlaybackSheetTheme.text(view, tokens.getDialogTextColor(), R.id.queue_heading);
            PlaybackSheetTheme.buttons(view, tokens, R.id.btnClearQueue, R.id.btnStopAndClear);
            PlaybackSheetTheme.text(view, tokens.getDialogSecondaryTextColor(), R.id.queue_empty_state);
            view.findViewById(R.id.queue_drag_handle).setBackgroundColor(tokens.getTextTertiaryColor());
            queueAdapter.notifyItemRangeChanged(0, queueAdapter.getItemCount());
        });

        Runnable syncActions = () -> {
            boolean hasItems = queueAdapter.getItemCount() > 0;
            empty.setVisibility(hasItems ? View.GONE : View.VISIBLE);
            recyclerView.setVisibility(hasItems ? View.VISIBLE : View.GONE);
            clearUpcoming.setEnabled(hasItems && playbackViewModel.hasUpcomingQueueItems());
            stopAndClear.setEnabled(hasItems);
        };
        playbackViewModel.getQueue().observe(getViewLifecycleOwner(), songs -> {
            queueAdapter.submitList(songs);
            syncActions.run();
        });

        playbackViewModel.getCurrentQueueIndex().observe(getViewLifecycleOwner(), index -> {
            queueAdapter.setCurrentPlayingPosition(index == null ? RecyclerView.NO_POSITION : index);
            syncActions.run();
        });
        playbackViewModel.getShuffleMode().observe(getViewLifecycleOwner(), value -> syncActions.run());
    }

    @Override
    public void onStart() {
        super.onStart();
        if (getDialog() instanceof BottomSheetDialog) {
            BottomSheetBehavior<?> behavior = ((BottomSheetDialog) getDialog()).getBehavior();
            behavior.setSkipCollapsed(true);
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
        }
    }

    // ===== OnQueueItemClickListener =====

    @Override
    public void onItemClick(int position, Song song) {
        playbackViewModel.skipToQueueItem(position);
    }

    // ===== OnStartDragListener — called from the drag handle touch =====

    @Override
    public void onStartDrag(RecyclerView.ViewHolder viewHolder) {
        if (itemTouchHelper != null) {
            itemTouchHelper.startDrag(viewHolder);
        }
    }

    // ===== OnItemMoveListener — called after each swap during drag =====

    @Override
    public void onItemMove(int fromPosition, int toPosition) {
        // Persist reorder to ExoPlayer via QueueManager
        playbackViewModel.moveQueueItem(fromPosition, toPosition);
    }
}
