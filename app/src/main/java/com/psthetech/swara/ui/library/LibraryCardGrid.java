package com.psthetech.swara.ui.library;

import android.view.View;
import android.widget.TextView;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.psthetech.swara.R;
import com.psthetech.swara.util.PermissionHelper;

final class LibraryCardGrid {
    private LibraryCardGrid() {}

    static void attach(RecyclerView list) {
        GridLayoutManager grid = new GridLayoutManager(list.getContext(), 1);
        list.setLayoutManager(grid);
        float minimumWidth = 160 * list.getResources().getDisplayMetrics().density
                * Math.max(1, list.getResources().getConfiguration().fontScale * 0.8f);
        list.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int available = right - left - list.getPaddingLeft() - list.getPaddingRight();
            int columns = columns(available, minimumWidth);
            if (columns != grid.getSpanCount()) grid.setSpanCount(columns);
        });
    }

    static int columns(int available, float minimumWidth) {
        return Math.max(1, (int) (available / minimumWidth));
    }

    static void render(View root, boolean empty, boolean loading, boolean failed, int emptyTitle,
                       Runnable retry) {
        boolean allowed = PermissionHelper.hasAudioPermission(root.getContext());
        boolean waiting = allowed && loading && empty;
        boolean showEmpty = !waiting && (!allowed || empty);
        root.findViewById(R.id.progressBar).setVisibility(waiting ? View.VISIBLE : View.GONE);
        root.findViewById(R.id.layoutEmpty).setVisibility(showEmpty ? View.VISIBLE : View.GONE);
        root.findViewById(R.id.recyclerView).setVisibility(showEmpty ? View.INVISIBLE : View.VISIBLE);
        if (!showEmpty) return;
        ((TextView) root.findViewById(R.id.tvEmptyTitle)).setText(!allowed ? R.string.permission_title
                : failed ? R.string.library_cards_error : emptyTitle);
        ((TextView) root.findViewById(R.id.tvEmptySubtitle)).setText(!allowed ? R.string.music_access_explanation
                : failed ? R.string.library_cards_retry_hint : R.string.library_empty_subtitle);
        TextView button = root.findViewById(R.id.songs_empty_action);
        button.setText(R.string.library_retry);
        button.setVisibility(allowed && failed ? View.VISIBLE : View.GONE);
        button.setOnClickListener(v -> retry.run());
    }
}
