package com.psthetech.swara.ui.playlists;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.NavController;
import androidx.navigation.Navigation;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.psthetech.swara.R;
import com.psthetech.swara.playlistimport.PlaylistImporter.Entry;
import com.psthetech.swara.playlistimport.PlaylistImporter.Track;
import com.psthetech.swara.playlistimport.YouTubePlaylist;
import com.psthetech.swara.ui.playlists.PlaylistImportViewModel.Row;
import com.psthetech.swara.ui.theme.DesignTokens;
import com.psthetech.swara.ui.theme.MorphismThemeManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;

public final class PlaylistImportFragment extends Fragment {
    private PlaylistImportViewModel model;
    private EditText name;
    private TextView status;
    private View help;
    private ImageView back;
    private Button chooseYouTube;
    private Button save;
    private RecyclerView list;
    private RowsAdapter adapter;
    private AlertDialog selectionDialog;
    private AlertDialog sourceDialog;
    private EditText sourceLink;
    private EditText sourceKey;
    private TextView sourceStatus;
    private OnBackPressedCallback duringSave;
    private int primaryColor;
    private int secondaryColor;

    public PlaylistImportFragment() {
        super(R.layout.fragment_playlist_import);
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        model = new ViewModelProvider(this).get(PlaylistImportViewModel.class);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        name = view.findViewById(R.id.importPlaylistName);
        status = view.findViewById(R.id.importStatus);
        help = view.findViewById(R.id.importHelp);
        back = view.findViewById(R.id.importBack);
        chooseYouTube = view.findViewById(R.id.importChooseYouTubePlaylist);
        save = view.findViewById(R.id.importSave);
        list = view.findViewById(R.id.importRows);
        primaryColor = ((TextView) view.findViewById(R.id.importTitle)).getCurrentTextColor();
        secondaryColor = status.getCurrentTextColor();
        adapter = new RowsAdapter();
        list.setLayoutManager(new LinearLayoutManager(requireContext()));
        list.setAdapter(adapter);
        duringSave = new OnBackPressedCallback(false) {
            @Override
            public void handleOnBackPressed() {
                // Wait for the playlist transaction to return.
            }
        };
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(), duringSave);

        back.setOnClickListener(v -> Navigation.findNavController(v).navigateUp());
        chooseYouTube.setOnClickListener(v -> showYouTubePlaylist());
        save.setOnClickListener(v -> model.save());
        name.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                model.name = s.toString();
                updateSaveEnabled();
            }
            @Override public void afterTextChanged(Editable s) { }
        });
        MorphismThemeManager.getInstance().getDesignTokens().observe(getViewLifecycleOwner(), tokens -> {
            if (tokens == null) return;
            primaryColor = tokens.getTextPrimaryColor();
            secondaryColor = tokens.getTextSecondaryColor();
            view.setBackground(tokens.createAmbientDrawable());
            ((TextView) view.findViewById(R.id.importTitle)).setTextColor(primaryColor);
            ((TextView) help).setTextColor(secondaryColor);
            status.setTextColor(secondaryColor);
            name.setTextColor(primaryColor);
            name.setHintTextColor(tokens.getSearchHintColor());
            name.setBackgroundTintList(ColorStateList.valueOf(tokens.getReadableAccentColor()));
            back.setColorFilter(tokens.getIconPrimaryColor());
            ColorStateList actionColors = new ColorStateList(
                    new int[][]{{-android.R.attr.state_enabled}, {}},
                    new int[]{tokens.getTextTertiaryColor(), tokens.getReadableAccentColor()});
            chooseYouTube.setTextColor(actionColors);
            save.setTextColor(actionColors);
            adapter.notifyDataSetChanged();
        });
        model.updates().observe(getViewLifecycleOwner(), this::render);
        if (model.loading || !model.sourceKey.isEmpty()) showYouTubePlaylist();
    }

    private void render(PlaylistImportViewModel state) {
        renderSourceDialog(state);
        if (state.savedPlaylistId > 0) {
            openPlaylist(state);
            return;
        }
        boolean hasPreview = !state.rows.isEmpty();
        boolean busy = state.loading || state.saving;
        help.setVisibility(hasPreview ? View.GONE : View.VISIBLE);
        name.setVisibility(hasPreview ? View.VISIBLE : View.GONE);
        save.setVisibility(hasPreview ? View.VISIBLE : View.GONE);
        chooseYouTube.setEnabled(!busy);
        name.setEnabled(!busy);
        back.setEnabled(!state.saving);
        duringSave.setEnabled(state.saving);
        if (!name.getText().toString().equals(state.name)) name.setText(state.name);
        adapter.show(state.rows);
        updateSaveEnabled();

        if (state.saving) status.setText(R.string.playlist_import_saving);
        else if (state.loading) status.setText(R.string.playlist_import_loading);
        else if (state.error != 0) status.setText(state.error);
        else if (hasPreview) status.setText(summary(state.rows));
        else status.setText("");
    }

    private void showYouTubePlaylist() {
        if (sourceDialog != null) return;
        MaterialAlertDialogBuilder builder = MorphismThemeManager.createDialogBuilder(requireContext());
        Context context = builder.getContext();
        LinearLayout form = new LinearLayout(context);
        form.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(20 * getResources().getDisplayMetrics().density);
        form.setPadding(padding, 0, padding, 0);

        sourceLink = new EditText(context);
        sourceLink.setSingleLine(true);
        sourceLink.setHint(R.string.playlist_import_youtube_link);
        sourceLink.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        sourceLink.setText(model.sourceLink);
        styleDialogInput(sourceLink);
        form.addView(sourceLink);
        sourceKey = new EditText(context);
        sourceKey.setSingleLine(true);
        sourceKey.setSaveEnabled(false);
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            sourceKey.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        }
        sourceKey.setHint(R.string.playlist_import_youtube_key);
        sourceKey.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        sourceKey.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        sourceKey.setText(model.sourceKey);
        styleDialogInput(sourceKey);
        form.addView(sourceKey);
        TextView explanation = new TextView(context);
        explanation.setTextColor(secondaryColor);
        explanation.setText(R.string.playlist_import_youtube_help);
        form.addView(explanation);
        sourceStatus = new TextView(context);
        sourceStatus.setTextColor(secondaryColor);
        sourceStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        sourceStatus.setVisibility(View.GONE);
        form.addView(sourceStatus);

        sourceDialog = builder
                .setTitle(R.string.playlist_import_youtube)
                .setView(form)
                .setPositiveButton(R.string.playlist_import_load, null)
                .setNegativeButton(R.string.cancel, (dialog, which) -> clearSource())
                .create();
        sourceDialog.setOnCancelListener(dialog -> clearSource());
        sourceDialog.setOnDismissListener(dialog -> {
            sourceDialog = null;
            sourceLink = null;
            sourceKey = null;
            sourceStatus = null;
        });
        if (sourceDialog.getWindow() != null) {
            sourceDialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        }
        sourceDialog.show();
        sourceDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String link = sourceLink.getText().toString().trim();
            String key = sourceKey.getText().toString().trim();
            if (YouTubePlaylist.playlistId(link).isEmpty()) {
                sourceLink.setError(getString(R.string.library_playlist_url_required));
                return;
            }
            if (key.isEmpty()) {
                sourceKey.setError(getString(R.string.library_playlist_key_required));
                return;
            }
            sourceLink.setError(null);
            sourceKey.setError(null);
            model.openYouTube(link, key);
        });
        renderSourceDialog(model);
    }

    private void renderSourceDialog(PlaylistImportViewModel state) {
        if (sourceDialog == null) return;
        boolean busy = state.loading;
        if (!busy && state.error == 0 && state.sourceKey.isEmpty() && !state.rows.isEmpty()
                && sourceKey.length() > 0) {
            sourceDialog.dismiss();
            return;
        }
        int message = busy ? R.string.playlist_import_loading : state.error;
        sourceStatus.setVisibility(message == 0 ? View.GONE : View.VISIBLE);
        sourceStatus.setText(message == 0 ? "" : getString(message));
        sourceLink.setEnabled(!busy);
        sourceKey.setEnabled(!busy);
        sourceDialog.setCancelable(!busy);
        sourceDialog.setCanceledOnTouchOutside(!busy);
        sourceDialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(!busy);
        sourceDialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(!busy);
    }

    private void clearSource() {
        model.sourceLink = "";
        model.sourceKey = "";
        model.error = 0;
        render(model);
    }

    private void openPlaylist(PlaylistImportViewModel state) {
        NavController navigation = Navigation.findNavController(requireView());
        if (navigation.getCurrentDestination() == null
                || navigation.getCurrentDestination().getId() != R.id.playlistImportFragment) return;
        Bundle args = new Bundle();
        args.putLong("playlistId", state.savedPlaylistId);
        args.putString("playlistName", state.name.trim());
        navigation.navigate(R.id.action_playlist_import_to_detail, args);
    }

    private void updateSaveEnabled() {
        save.setEnabled(!model.loading && !model.saving && !model.name.trim().isEmpty()
                && model.rows.stream().anyMatch(row -> row.selected != null));
    }

    private String summary(List<Row> rows) {
        int ready = 0;
        int ambiguous = 0;
        int missing = 0;
        int skipped = 0;
        for (Row row : rows) {
            if (row.selected != null) ready++;
            else if (row.skipped) skipped++;
            else if (row.match.candidates.isEmpty()) missing++;
            else ambiguous++;
        }
        return getString(R.string.playlist_import_summary, ready, ambiguous, missing, skipped);
    }

    private void chooseMatch(Row row) {
        if (model.loading || model.saving) return;
        LinkedHashMap<Long, Track> choices = new LinkedHashMap<>();
        for (Track track : row.match.candidates) choices.putIfAbsent(track.id, track);
        for (Track track : model.library) choices.putIfAbsent(track.id, track);

        MaterialAlertDialogBuilder builder = MorphismThemeManager.createDialogBuilder(requireContext());
        Context context = builder.getContext();
        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(16 * getResources().getDisplayMetrics().density);
        panel.setPadding(padding, 0, padding, 0);
        EditText search = new EditText(context);
        search.setSingleLine(true);
        search.setHint(R.string.search_hint);
        styleDialogInput(search);
        panel.addView(search);
        ListView tracks = new ListView(context);
        panel.addView(tracks, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                Math.round(320 * getResources().getDisplayMetrics().density)));

        List<Choice> items = new ArrayList<>();
        for (Track track : choices.values()) items.add(new Choice(track, choiceLabel(track)));
        ArrayAdapter<Choice> choiceAdapter = new ArrayAdapter<Choice>(context,
                android.R.layout.simple_list_item_1, items) {
            @NonNull
            @Override
            public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                TextView item = (TextView) super.getView(position, convertView, parent);
                item.setTextColor(primaryColor);
                return item;
            }
        };
        tracks.setAdapter(choiceAdapter);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                choiceAdapter.getFilter().filter(s);
            }
            @Override public void afterTextChanged(Editable s) { }
        });
        builder
                .setTitle(R.string.playlist_import_replacement)
                .setView(panel)
                .setNegativeButton(R.string.cancel, null)
                .setNeutralButton(R.string.playlist_import_skip, (alert, which) -> model.choose(row, null));
        String providerLink = row.match.entry.path;
        if (providerLink.matches("https://music[.]youtube[.]com/watch[?]v=[A-Za-z0-9_-]{11}")) {
            builder.setPositiveButton(R.string.playlist_import_youtube_open, (alert, which) -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(providerLink)));
                } catch (ActivityNotFoundException missingHandler) {
                    Toast.makeText(requireContext(), R.string.playlist_import_youtube_open_error,
                            Toast.LENGTH_SHORT).show();
                }
            });
        }
        selectionDialog = builder.create();
        tracks.setOnItemClickListener((parent, view, position, id) -> {
            Choice choice = choiceAdapter.getItem(position);
            if (choice != null) model.choose(row, choice.track);
            selectionDialog.dismiss();
        });
        selectionDialog.show();
    }

    private void styleDialogInput(EditText input) {
        DesignTokens tokens = MorphismThemeManager.getInstance().getCurrentTokens();
        if (tokens == null) return;
        input.setTextColor(tokens.getTextPrimaryColor());
        input.setHintTextColor(tokens.getSearchHintColor());
        input.setBackgroundTintList(ColorStateList.valueOf(tokens.getReadableAccentColor()));
    }

    private String choiceLabel(Track track) {
        String label = getString(R.string.playlist_import_choice_label, track.title, track.artist, track.album,
                model.durationLabel(track));
        String file = model.fileLabel(track);
        return file == null ? label : label + "\n" + file;
    }

    @Override
    public void onDestroyView() {
        if (sourceDialog != null) sourceDialog.dismiss();
        if (selectionDialog != null) selectionDialog.dismiss();
        selectionDialog = null;
        list.setAdapter(null);
        list = null;
        adapter = null;
        name = null;
        status = null;
        help = null;
        back = null;
        chooseYouTube = null;
        save = null;
        super.onDestroyView();
    }

    private static final class Choice {
        final Track track;
        final String label;

        Choice(Track track, String label) {
            this.track = track;
            this.label = label;
        }

        @NonNull @Override public String toString() {
            return label;
        }
    }

    private final class RowsAdapter extends RecyclerView.Adapter<RowHolder> {
        private List<Row> rows = Collections.emptyList();

        void show(List<Row> rows) {
            this.rows = rows;
            notifyDataSetChanged();
        }

        @NonNull @Override public RowHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_playlist_import, parent, false);
            return new RowHolder(view);
        }

        @Override public void onBindViewHolder(@NonNull RowHolder holder, int position) {
            Row row = rows.get(position);
            Entry entry = row.match.entry;
            String title = entry.title.isEmpty() ? entry.path : entry.title;
            if (title.isEmpty()) title = getString(R.string.playlist_import_untitled_entry, position + 1);
            holder.title.setText(entry.artist.isEmpty()
                    ? title : getString(R.string.playlist_import_track_label, title, entry.artist));
            if (row.selected != null) {
                holder.detail.setText(getString(R.string.playlist_import_matched, choiceLabel(row.selected)));
            } else if (row.skipped) holder.detail.setText(R.string.playlist_import_skipped);
            else if (row.match.candidates.isEmpty()) holder.detail.setText(R.string.playlist_import_missing);
            else holder.detail.setText(R.string.playlist_import_ambiguous);
            holder.title.setTextColor(primaryColor);
            holder.detail.setTextColor(secondaryColor);
            holder.itemView.setOnClickListener(view -> chooseMatch(row));
        }

        @Override public int getItemCount() {
            return rows.size();
        }
    }

    private static final class RowHolder extends RecyclerView.ViewHolder {
        final TextView title;
        final TextView detail;

        RowHolder(View view) {
            super(view);
            title = view.findViewById(R.id.importRowTitle);
            detail = view.findViewById(R.id.importRowDetail);
        }
    }
}
