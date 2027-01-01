package com.psthetech.swara.desktop;

import com.psthetech.swara.playlistimport.PlaylistCsv;
import com.psthetech.swara.playlistimport.PlaylistImporter;
import com.psthetech.swara.playlistimport.SpotifyPlaylistFile;

import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SwingWorker;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.function.BiConsumer;

final class PlaylistFiles {
    private record Selection(String name, List<PlaylistImporter.Entry> entries) {}

    private static final class Row {
        final PlaylistImporter.Match match;
        PlaylistImporter.Track selected;
        boolean skipped;

        Row(PlaylistImporter.Match match) {
            this.match = match;
            selected = match.selected;
        }

        @Override public String toString() {
            String title = match.entry.title.isBlank() ? match.entry.path : match.entry.title;
            String state = selected != null ? label(selected)
                    : skipped ? "Skipped" : match.candidates.isEmpty() ? "Missing" : "Ambiguous";
            return title + " → " + state;
        }
    }

    private PlaylistFiles() {}

    static void importPlaylist(JFrame parent, List<PlaylistImporter.Track> tracks,
                               BiConsumer<String, List<Long>> onImported) {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileFilter(new FileNameExtensionFilter("Playlist files", "m3u", "m3u8", "csv", "json"));
        if (chooser.showOpenDialog(parent) != JFileChooser.APPROVE_OPTION) return;
        Path path = chooser.getSelectedFile().toPath();
        new SwingWorker<List<Selection>, Void>() {
            @Override protected List<Selection> doInBackground() throws IOException {
                String filename = path.getFileName().toString();
                try (var input = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                    if (filename.toLowerCase(Locale.ROOT).endsWith(".json")) {
                        return SpotifyPlaylistFile.read(input, "Spotify Liked Songs").stream()
                                .map(playlist -> new Selection(playlist.name, playlist.entries)).toList();
                    }
                    int extension = filename.lastIndexOf('.');
                    return List.of(new Selection(extension < 0 ? filename : filename.substring(0, extension),
                            PlaylistImporter.parse(input, filename)));
                }
            }

            @Override protected void done() {
                try {
                    List<Selection> choices = get();
                    if (choices.isEmpty()) {
                        JOptionPane.showMessageDialog(parent, "No music playlists were found in this file.");
                        return;
                    }
                    int selected = 0;
                    if (choices.size() > 1) {
                        String[] names = new String[choices.size()];
                        for (int i = 0; i < names.length; i++) names[i] = (i + 1) + ". " + choices.get(i).name();
                        Object choice = JOptionPane.showInputDialog(parent, "Choose a Spotify playlist", "Import playlist",
                                JOptionPane.PLAIN_MESSAGE, null, names, names[0]);
                        if (choice == null) return;
                        selected = Integer.parseInt(choice.toString().substring(0, choice.toString().indexOf('.'))) - 1;
                    }
                    match(parent, choices.get(selected), tracks, onImported);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException failure) {
                    JOptionPane.showMessageDialog(parent, "Couldn’t read this playlist. Check the format or file size.");
                }
            }
        }.execute();
    }

    private static void match(JFrame parent, Selection playlist, List<PlaylistImporter.Track> tracks,
                              BiConsumer<String, List<Long>> onImported) {
        new SwingWorker<List<PlaylistImporter.Match>, Void>() {
            @Override protected List<PlaylistImporter.Match> doInBackground() {
                return PlaylistImporter.match(playlist.entries(), tracks);
            }

            @Override protected void done() {
                try {
                    review(parent, playlist.name(), get(), tracks, onImported);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException failure) {
                    JOptionPane.showMessageDialog(parent, "Couldn’t match this playlist to your library.");
                }
            }
        }.execute();
    }

    private static void review(JFrame parent, String name, List<PlaylistImporter.Match> matches,
                               List<PlaylistImporter.Track> tracks,
                               BiConsumer<String, List<Long>> onImported) {
        if (matches.isEmpty()) {
            JOptionPane.showMessageDialog(parent, "This file has no playlist entries.");
            return;
        }
        JTextField title = new JTextField(name.isBlank() ? "Imported playlist" : name);
        DefaultListModel<Row> rows = new DefaultListModel<>();
        matches.forEach(item -> rows.addElement(new Row(item)));
        JList<Row> preview = new JList<>(rows);
        preview.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        JPanel editor = new JPanel(new BorderLayout(0, 8));
        editor.add(title, BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(preview);
        scroll.setPreferredSize(new Dimension(560, 290));
        editor.add(scroll, BorderLayout.CENTER);
        JPanel actions = new JPanel();
        JButton choose = new JButton("Choose track…");
        JButton skip = new JButton("Skip entry");
        actions.add(choose);
        actions.add(skip);
        editor.add(actions, BorderLayout.SOUTH);
        choose.addActionListener(event -> {
            Row row = preview.getSelectedValue();
            if (row == null) return;
            java.util.Map<Long, PlaylistImporter.Track> ranked = new java.util.LinkedHashMap<>();
            for (PlaylistImporter.Track candidate : row.match.candidates) ranked.put(candidate.id, candidate);
            for (PlaylistImporter.Track track : tracks) ranked.putIfAbsent(track.id, track);
            List<PlaylistImporter.Track> options = new ArrayList<>(ranked.values());
            PlaylistImporter.Track replacement = pickTrack(parent, options);
            if (replacement != null) {
                row.selected = replacement;
                row.skipped = false;
                preview.repaint();
            }
        });
        skip.addActionListener(event -> {
            Row row = preview.getSelectedValue();
            if (row == null) return;
            row.selected = null;
            row.skipped = true;
            preview.repaint();
        });
        while (JOptionPane.showConfirmDialog(parent, editor, "Review playlist",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION) {
            List<Long> selected = new ArrayList<>();
            for (int i = 0; i < rows.size(); i++) {
                if (rows.get(i).selected != null) selected.add(rows.get(i).selected.id);
            }
            if (title.getText().isBlank() || selected.isEmpty()) {
                JOptionPane.showMessageDialog(parent, "Enter a playlist name and select at least one track.");
            } else {
                onImported.accept(title.getText().trim(), selected);
                return;
            }
        }
    }

    private static PlaylistImporter.Track pickTrack(JFrame parent, List<PlaylistImporter.Track> options) {
        if (options.isEmpty()) return null;
        JList<String> list = new JList<>(options.stream().map(PlaylistFiles::label).toArray(String[]::new));
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setSelectedIndex(0);
        JScrollPane scroll = new JScrollPane(list);
        scroll.setPreferredSize(new Dimension(520, 260));
        if (JOptionPane.showConfirmDialog(parent, scroll, "Choose a local track",
                JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return null;
        int index = list.getSelectedIndex();
        return index < 0 ? null : options.get(index);
    }

    private static String label(PlaylistImporter.Track track) {
        StringBuilder label = new StringBuilder(track.title);
        if (!track.artist.isBlank()) label.append(" · ").append(track.artist);
        if (!track.album.isBlank()) label.append(" · ").append(track.album);
        if (track.durationMs > 0) {
            long seconds = track.durationMs / 1000;
            label.append(String.format(Locale.ROOT, " · %d:%02d", seconds / 60, seconds % 60));
        }
        return label.toString();
    }

    static void exportCsv(JFrame parent, String name, List<PlaylistImporter.Entry> entries) {
        JFileChooser chooser = new JFileChooser();
        chooser.setSelectedFile(new java.io.File(name.replace('/', '_').replace('\\', '_') + ".csv"));
        if (chooser.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) return;
        Path path = chooser.getSelectedFile().toPath().toAbsolutePath();
        boolean replace = Files.exists(path);
        if (replace && JOptionPane.showConfirmDialog(parent, "Replace the selected file?",
                "Export playlist", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        new SwingWorker<Void, Void>() {
            @Override protected Void doInBackground() throws IOException {
                Path part = Files.createTempFile(path.getParent(), ".swara-playlist-", ".csv");
                try {
                    try (var output = Files.newBufferedWriter(part, StandardCharsets.UTF_8)) {
                        PlaylistCsv.write(output, entries);
                    }
                    if (replace) Files.move(part, path, StandardCopyOption.REPLACE_EXISTING);
                    else Files.move(part, path);
                } finally {
                    Files.deleteIfExists(part);
                }
                return null;
            }

            @Override protected void done() {
                try {
                    get();
                    JOptionPane.showMessageDialog(parent, "Playlist exported.");
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException failure) {
                    JOptionPane.showMessageDialog(parent, "Couldn’t export this playlist.");
                }
            }
        }.execute();
    }
}
