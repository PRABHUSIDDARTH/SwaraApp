package com.psthetech.swara.desktop;

import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import javax.swing.JOptionPane;
import com.psthetech.swara.lan.LanLibrary;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.SwingConstants;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.JSlider;
import javax.swing.JTextField;
import javax.swing.border.EmptyBorder;

public final class SwaraDesktop {
    private static final Set<String> AUDIO = Set.of(
            "aac", "aiff", "alac", "flac", "m4a", "mp3", "ogg", "opus", "wav", "wma");
    private enum Page {
        HOME("Home"), LIBRARY("Library"), SEARCH("Search"), FAVORITES("Favorites"), QUEUE("Queue");
        final String title;
        Page(String title) { this.title = title; }
    }

    private final JFrame window = new JFrame("Swara");
    private final DesktopLibraryState state = new DesktopLibraryState();
    private final Set<String> favorites = state.favorites();
    private final List<Track> queue = new ArrayList<>();
    private final java.util.Map<Page, JButton> navigationButtons = new java.util.EnumMap<>(Page.class);
    private final DefaultListModel<Track> library = new DefaultListModel<>();
    private final JList<Track> tracks = new JList<>(library);
    private final JLabel status = DesktopTheme.label("Swara is ready.", 12, Font.PLAIN, DesktopTheme.MUTED);
    private final JLabel pageTitle = DesktopTheme.label("Home", 25, Font.BOLD, DesktopTheme.TEXT);
    private final JLabel pageCaption = DesktopTheme.label("", 13, Font.PLAIN, DesktopTheme.MUTED);
    private final JLabel nowTitle = DesktopTheme.label("Nothing playing", 19, Font.BOLD, DesktopTheme.TEXT);
    private final JLabel nowSubtitle = DesktopTheme.label("Select a song to play", 13, Font.PLAIN, DesktopTheme.MUTED);
    private final JLabel elapsed = DesktopTheme.label("0:00", 11, Font.PLAIN, DesktopTheme.MUTED);
    private final JLabel duration = DesktopTheme.label("0:00", 11, Font.PLAIN, DesktopTheme.MUTED);
    private final java.awt.CardLayout libraryContent = new java.awt.CardLayout();
    private final JPanel libraryView = new JPanel(libraryContent);
    private final JLabel emptyTitle = DesktopTheme.label("", 24, Font.BOLD, DesktopTheme.TEXT);
    private final JLabel emptyHint = DesktopTheme.label("", 14, Font.PLAIN, DesktopTheme.MUTED);
    private final JButton emptyAction = new JButton();
    private final java.util.LinkedHashMap<String, java.util.Optional<javax.swing.Icon>> thumbnails =
            new java.util.LinkedHashMap<>(80, .75f, true) {
                @Override protected boolean removeEldestEntry(java.util.Map.Entry<String, java.util.Optional<javax.swing.Icon>> item) {
                    return size() > 120;
                }
            };
    private final java.util.Set<String> loadingThumbnails = new java.util.HashSet<>();
    private final DesktopTheme.Disc disc = new DesktopTheme.Disc();
    private final JButton browse = new JButton("Open music folder");
    private final JButton play = new JButton("▶");
    private final JButton stop = new JButton("Stop");
    private final JButton share = new JButton("Share PC library");
    private final JButton connect = new JButton("Browse phone library");
    private final JButton similar = new JButton("Vibe");
    private final JButton addPlaylist = new JButton("Playlists");
    private final JButton queueButton = new JButton("Queue");
    private final JButton favorite = new JButton("♡");
    private final JButton shuffle = new JButton("⤨");
    private final JButton repeat = new JButton("↻");
    private final JButton voiceButton = new JButton("✦  Hey Swara");
    private final DesktopVoice voice = new DesktopVoice();
    private boolean voiceBusy;
    private volatile int voiceRequest;
    private String voiceLanguage = "en-IN";
    private final JTextField search = new JTextField();
    private final JSlider seek = new JSlider(0, 1000, 0);
    private final JSlider volume = new JSlider(0, 100, state.volume());
    private final JButton korokae = new JButton("Korokae");
    private final KorokaeRenderer vocalRemoval = new KorokaeRenderer();
    private boolean karaokeEnabled;
    private final AudioSimilarity similarity = new AudioSimilarity();
    private final javax.swing.Timer poll = new javax.swing.Timer(500, event -> pollPlayer());
    private final java.util.concurrent.ExecutorService playerIo = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread worker = new Thread(r, "swara-desktop-player");
        worker.setDaemon(true);
        return worker;
    });
    private List<Track> local = List.of();
    private List<Track> phone = List.of();
    private LanLibrary.Peer pairedPhone;
    private final JButton output = new JButton("Output");
    private DesktopStream activeStream;
    private boolean vibeEnabled;
    private LanLibrary.Server server;
    private MpvSession player;
    private Track playingTrack;
    private Page page = Page.HOME;
    private boolean polling;
    private boolean fetching;
    private boolean updatingSeek;
    private boolean shuffled;
    private boolean analyzing;
    private int repeatMode;
    private boolean sleepAtTrackEnd;
    private volatile int playbackRequest;
    private double positionSeconds;
    private double durationSeconds;
    private javax.swing.Timer sleepTimer;
    private com.psthetech.swara.audio.EqPresets.Preset eqPreset = com.psthetech.swara.audio.EqPresets.PRESETS[0];

    private record RankedTrack(Track track, double distance) {}

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            DesktopTheme.defaults();
            new SwaraDesktop().open();
        });
    }

    private void open() {
        DesktopTheme.defaults();
        JPanel root = DesktopTheme.canvas(new BorderLayout(0, 20));
        root.setBorder(new javax.swing.border.EmptyBorder(25, 30, 20, 30));
        window.setContentPane(root);

        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        JPanel brand = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        brand.setOpaque(false);
        brand.add(DesktopTheme.brandMark());
        brand.add(Box.createHorizontalStrut(11));
        brand.add(DesktopTheme.label("Swara", 29, Font.BOLD, DesktopTheme.TEXT));
        header.add(brand, BorderLayout.WEST);
        JPanel sources = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 3));
        sources.setOpaque(false);
        for (JButton button : List.of(browse, connect, share)) {
            DesktopTheme.button(button, false);
            sources.add(button);
        }
        header.add(sources, BorderLayout.EAST);
        root.add(header, BorderLayout.NORTH);

        JPanel body = new JPanel(new BorderLayout(18, 0));
        body.setOpaque(false);
        JPanel libraryCard = DesktopTheme.card(new BorderLayout(0, 12));
        JPanel section = new JPanel();
        section.setOpaque(false);
        section.setLayout(new BoxLayout(section, BoxLayout.Y_AXIS));
        pageTitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        section.add(pageTitle);
        section.add(Box.createVerticalStrut(5));
        section.add(pageCaption);
        JPanel libraryTools = new JPanel(new FlowLayout(FlowLayout.LEFT, 7, 0));
        libraryTools.setOpaque(false);
        for (JButton button : List.of(addPlaylist, queueButton, similar)) {
            DesktopTheme.button(button, false);
            libraryTools.add(button);
        }
        search.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(DesktopTheme.STROKE),
                new EmptyBorder(8, 10, 8, 10)));
        search.getAccessibleContext().setAccessibleName("Search title or folder");
        search.setMaximumSize(new Dimension(Short.MAX_VALUE, 42));
        search.setAlignmentX(Component.LEFT_ALIGNMENT);
        search.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override public void insertUpdate(javax.swing.event.DocumentEvent e) { refreshTracks(); }
            @Override public void removeUpdate(javax.swing.event.DocumentEvent e) { refreshTracks(); }
            @Override public void changedUpdate(javax.swing.event.DocumentEvent e) { refreshTracks(); }
        });
        section.add(Box.createVerticalStrut(12));
        section.add(search);
        libraryCard.add(section, BorderLayout.NORTH);
        tracks.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        tracks.setFixedCellHeight(62);
        tracks.setBackground(DesktopTheme.PANEL);
        tracks.setForeground(DesktopTheme.TEXT);
        tracks.setCellRenderer((list, item, index, selected, focused) -> {
            JPanel row = new JPanel(new BorderLayout(13, 0));
            row.setBackground(selected ? DesktopTheme.SELECTED : DesktopTheme.PANEL);
            row.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, DesktopTheme.STROKE), new EmptyBorder(6, 8, 6, 8)));
            javax.swing.Icon preview = thumbnail(item);
            JLabel cover = new JLabel(preview == null ? "♪" : "", preview, SwingConstants.CENTER);
            cover.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 21));
            cover.setForeground(DesktopTheme.GOLD);
            cover.setBackground(new java.awt.Color(58, 49, 40));
            cover.setOpaque(true);
            cover.setPreferredSize(new Dimension(47, 46));
            row.add(cover, BorderLayout.WEST);
            JPanel detail = new JPanel(new GridLayout(2, 1));
            detail.setOpaque(false);
            detail.add(DesktopTheme.label(item.title(), 14, Font.BOLD, DesktopTheme.TEXT));
            detail.add(DesktopTheme.label(item.subtitle(), 12, Font.PLAIN, DesktopTheme.MUTED));
            row.add(detail, BorderLayout.CENTER);
            if (favorites.contains(item.key())) row.add(DesktopTheme.label("♥", 17, Font.PLAIN, DesktopTheme.GOLD),
                    BorderLayout.EAST);
            return row;
        });
        JScrollPane scroll = new JScrollPane(tracks);
        scroll.setBorder(null);
        scroll.getViewport().setBackground(DesktopTheme.PANEL);
        libraryView.setOpaque(false);
        libraryView.add(scroll, "tracks");
        libraryView.add(emptyLibraryView(), "empty");
        libraryCard.add(libraryView, BorderLayout.CENTER);
        libraryCard.add(libraryTools, BorderLayout.SOUTH);
        body.add(libraryCard, BorderLayout.CENTER);
        body.add(nowPlaying(), BorderLayout.EAST);
        root.add(body, BorderLayout.CENTER);

        JPanel footer = new JPanel(new BorderLayout(0, 8));
        footer.setOpaque(false);
        JPanel navigation = DesktopTheme.card(new GridLayout(1, 5, 8, 0));
        navigation.setBorder(new EmptyBorder(7, 8, 7, 8));
        addNavigation(navigation, "⌂  Home", Page.HOME);
        addNavigation(navigation, "♫  Library", Page.LIBRARY);
        DesktopTheme.button(voiceButton, true);
        voiceButton.setToolTipText("Tap to speak or cancel. Right-click to choose a language.");
        voiceButton.addActionListener(event -> startVoice());
        var voiceMenu = new javax.swing.JPopupMenu();
        String[] languages = {"English (India)", "Hindi", "Tamil", "Telugu", "Kannada", "Malayalam"};
        String[] tags = {"en-IN", "hi-IN", "ta-IN", "te-IN", "kn-IN", "ml-IN"};
        for (int i = 0; i < languages.length; i++) {
            String tag = tags[i];
            String name = languages[i];
            voiceMenu.add(name).addActionListener(event -> {
                voiceLanguage = tag;
                status.setText("Voice language · " + name);
            });
        }
        voiceButton.setComponentPopupMenu(voiceMenu);
        navigation.add(voiceButton);
        addNavigation(navigation, "⌕  Search", Page.SEARCH);
        addNavigation(navigation, "♡  Favorites", Page.FAVORITES);
        footer.add(navigation, BorderLayout.CENTER);
        status.setForeground(DesktopTheme.MUTED);
        footer.add(status, BorderLayout.SOUTH);
        root.add(footer, BorderLayout.SOUTH);

        browse.addActionListener(event -> chooseFolder());
        play.addActionListener(event -> playOrPause());
        stop.addActionListener(event -> stopPlayback());
        share.addActionListener(event -> shareLibrary());
        connect.addActionListener(event -> connectToPhone());
        similar.addActionListener(event -> findSimilar());
        addPlaylist.addActionListener(event -> playlists());
        queueButton.addActionListener(event -> showPage(page == Page.QUEUE ? Page.LIBRARY : Page.QUEUE));
        tracks.addListSelectionListener(event -> updateControls());
        tracks.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent event) {
                if (SwingUtilities.isLeftMouseButton(event) && event.getClickCount() == 2
                        && tracks.getSelectedValue() != null) playSelected();
            }

            @Override public void mousePressed(java.awt.event.MouseEvent event) { maybeShowTrackMenu(event); }
            @Override public void mouseReleased(java.awt.event.MouseEvent event) { maybeShowTrackMenu(event); }
        });
        tracks.getInputMap().put(KeyStroke.getKeyStroke("ENTER"), "swara-play");
        tracks.getActionMap().put("swara-play", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent event) { playSelected(); }
        });

        window.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        window.addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent event) {
                stopPlayback();
                voiceRequest++;
                poll.stop();
                if (sleepTimer != null) sleepTimer.stop();
                playerIo.shutdownNow();
                if (server != null) server.close();
            }
        });
        showPage(Page.HOME);
        window.setMinimumSize(new Dimension(830, 620));
        window.setSize(1110, 760);
        window.setLocationByPlatform(true);
        window.setVisible(true);
        poll.start();
        String savedFolder = state.folder();
        if (savedFolder != null && Files.isDirectory(Path.of(savedFolder))) loadFolder(Path.of(savedFolder));
    }

    private JPanel emptyLibraryView() {
        JPanel surface = new JPanel(new java.awt.GridBagLayout());
        surface.setOpaque(false);
        JPanel actions = new JPanel();
        actions.setOpaque(false);
        actions.setLayout(new BoxLayout(actions, BoxLayout.Y_AXIS));
        JLabel emblem = DesktopTheme.label("♪", 40, Font.PLAIN, DesktopTheme.GOLD);
        emblem.setAlignmentX(Component.CENTER_ALIGNMENT);
        actions.add(emblem);
        actions.add(Box.createVerticalStrut(13));
        emptyTitle.setAlignmentX(Component.CENTER_ALIGNMENT);
        actions.add(emptyTitle);
        actions.add(Box.createVerticalStrut(7));
        emptyHint.setAlignmentX(Component.CENTER_ALIGNMENT);
        actions.add(emptyHint);
        actions.add(Box.createVerticalStrut(19));
        DesktopTheme.button(emptyAction, true);
        emptyAction.setAlignmentX(Component.CENTER_ALIGNMENT);
        emptyAction.addActionListener(event -> {
            if (page == Page.HOME || page == Page.LIBRARY) chooseFolder();
            else showPage(Page.LIBRARY);
        });
        actions.add(emptyAction);
        surface.add(actions);
        return surface;
    }

    private javax.swing.Icon thumbnail(Track track) {
        String id = track.key();
        var found = thumbnails.get(id);
        if (found != null) return found.orElse(null);
        if (loadingThumbnails.size() >= 3 || !window.isShowing() || !loadingThumbnails.add(id)) return null;
        new SwingWorker<javax.swing.Icon, Void>() {
            @Override protected javax.swing.Icon doInBackground() throws Exception {
                java.awt.image.BufferedImage image;
                if (track.path() != null) image = TrackArtwork.readLocal(track.path());
                else {
                    byte[] bytes = track.peer().artwork(track.remote());
                    image = bytes == null ? null : javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(bytes));
                }
                if (image == null) return null;
                int square = Math.min(image.getWidth(), image.getHeight());
                var cropped = image.getSubimage((image.getWidth() - square) / 2, (image.getHeight() - square) / 2,
                        square, square);
                return new javax.swing.ImageIcon(cropped.getScaledInstance(47, 46, java.awt.Image.SCALE_SMOOTH));
            }

            @Override protected void done() {
                loadingThumbnails.remove(id);
                try { thumbnails.put(id, java.util.Optional.ofNullable(get())); }
                catch (ExecutionException e) { thumbnails.put(id, java.util.Optional.empty()); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                tracks.repaint();
            }
        }.execute();
        return null;
    }

    private void maybeShowTrackMenu(java.awt.event.MouseEvent event) {
        if (!event.isPopupTrigger()) return;
        int index = tracks.locationToIndex(event.getPoint());
        if (index < 0 || !tracks.getCellBounds(index, index).contains(event.getPoint())) return;
        tracks.setSelectedIndex(index);
        Track track = tracks.getSelectedValue();
        var menu = new javax.swing.JPopupMenu();
        menu.add("Play").addActionListener(ignored -> playSelected());
        menu.add(favorites.contains(track.key()) ? "Remove favorite" : "Add to favorites")
                .addActionListener(ignored -> toggleFavorite(track));
        if (page == Page.QUEUE) {
            if (index > 0) menu.add("Move up").addActionListener(ignored -> moveQueuedTrack(index, index - 1));
            if (index < queue.size() - 1) menu.add("Move down").addActionListener(ignored -> moveQueuedTrack(index, index + 1));
            if (!track.equals(playingTrack)) menu.add("Remove from queue").addActionListener(ignored -> {
                queue.remove(index);
                refreshTracks();
            });
        } else {
            menu.add("Play next").addActionListener(ignored -> {
                if (track.equals(playingTrack)) return;
                queue.remove(track);
                queue.add(queue.indexOf(playingTrack) + 1, track);
            });
            menu.add("Add to queue").addActionListener(ignored -> {
                if (!queue.contains(track)) queue.add(track);
            });
        }
        menu.show(tracks, event.getX(), event.getY());
    }

    private void moveQueuedTrack(int from, int to) {
        java.util.Collections.swap(queue, from, to);
        refreshTracks();
        tracks.setSelectedIndex(to);
    }

    private JPanel nowPlaying() {
        JPanel panel = DesktopTheme.playerCard(new BorderLayout(0, 12));
        panel.setPreferredSize(new Dimension(386, 0));
        JPanel heading = new JPanel(new BorderLayout());
        heading.setOpaque(false);
        heading.add(DesktopTheme.label("Now playing", 19, Font.BOLD, DesktopTheme.TEXT), BorderLayout.WEST);
        DesktopTheme.button(favorite, false);
        favorite.setToolTipText("Toggle favorite");
        favorite.addActionListener(event -> toggleFavorite());
        heading.add(favorite, BorderLayout.EAST);
        panel.add(heading, BorderLayout.NORTH);
        panel.add(disc, BorderLayout.CENTER);
        JPanel info = new JPanel();
        info.setOpaque(false);
        info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));
        JPanel trackDetails = new JPanel(new GridLayout(2, 1));
        trackDetails.setOpaque(false);
        trackDetails.setAlignmentX(Component.LEFT_ALIGNMENT);
        trackDetails.add(nowTitle);
        trackDetails.add(nowSubtitle);
        trackDetails.setMaximumSize(new Dimension(Integer.MAX_VALUE, trackDetails.getPreferredSize().height));
        info.add(trackDetails);
        info.add(Box.createVerticalStrut(7));
        JPanel progress = new JPanel(new BorderLayout());
        progress.setOpaque(false);
        DesktopTheme.slider(seek);
        seek.setEnabled(false);
        seek.getAccessibleContext().setAccessibleName("Seek");
        progress.add(seek, BorderLayout.CENTER);
        progress.add(elapsed, BorderLayout.WEST);
        progress.add(duration, BorderLayout.EAST);
        info.add(progress);
        seek.addChangeListener(event -> {
            if (!updatingSeek && !seek.getValueIsAdjusting() && durationSeconds > 0) {
                command("seek", seek.getValue() * durationSeconds / seek.getMaximum(), "absolute+exact");
            }
        });

        JPanel transport = new JPanel(new FlowLayout(FlowLayout.CENTER, 6, 6));
        transport.setOpaque(false);
        JButton previous = new JButton("⏮");
        JButton next = new JButton("⏭");
        previous.setToolTipText("Previous track");
        next.setToolTipText("Next track");
        shuffle.setToolTipText("Shuffle queue");
        repeat.setToolTipText("Cycle repeat");
        previous.addActionListener(event -> moveQueue(-1, false));
        next.addActionListener(event -> moveQueue(1, false));
        shuffle.addActionListener(event -> toggleShuffle());
        repeat.addActionListener(event -> {
            repeatMode = (repeatMode + 1) % 3;
            repeat.getModel().setSelected(repeatMode != 0);
            repeat.setText(repeatMode == 1 ? "↻ 1" : "↻");
            status.setText(switch (repeatMode) {
                case 1 -> "Repeat one track.";
                case 2 -> "Repeat queue.";
                default -> "Repeat off.";
            });
        });
        for (JButton control : List.of(shuffle, previous, play, next, repeat)) {
            DesktopTheme.button(control, control == play);
            transport.add(control);
        }
        info.add(transport);

        JPanel options = new JPanel(new FlowLayout(FlowLayout.CENTER, 5, 2));
        options.setOpaque(false);
        JButton timer = new JButton("Sleep timer");
        JButton equalizer = new JButton("EQ");
        timer.addActionListener(event -> setSleepTimer());
        equalizer.addActionListener(event -> setEqualizer());
        korokae.setToolTipText("Reduce vocals with Swara’s Korokae model");
        korokae.addActionListener(event -> {
            karaokeEnabled = !karaokeEnabled;
            korokae.getModel().setSelected(karaokeEnabled);
            Track current = playingTrack;
            if (current != null) beginTrack(current, positionSeconds);
        });
        for (JButton button : List.of(korokae, stop, timer, equalizer)) {
            DesktopTheme.button(button, false);
            options.add(button);
        }
        info.add(options);

        JPanel volumeRow = new JPanel(new BorderLayout(9, 0));
        volumeRow.setBorder(new EmptyBorder(7, 25, 0, 25));
        volumeRow.setOpaque(false);
        DesktopTheme.slider(volume);
        volume.getAccessibleContext().setAccessibleName("Volume");
        volume.addChangeListener(event -> {
            if (!volume.getValueIsAdjusting()) {
                state.volume(volume.getValue());
                command("set_property", "volume", volume.getValue());
            }
        });
        volumeRow.add(DesktopTheme.label("Volume", 12, Font.PLAIN, DesktopTheme.MUTED), BorderLayout.WEST);
        volumeRow.add(volume, BorderLayout.CENTER);
        DesktopTheme.button(output, false);
        output.setToolTipText("Play on this PC or a paired phone");
        output.addActionListener(event -> chooseOutput());
        volumeRow.add(output, BorderLayout.EAST);
        info.add(volumeRow);
        panel.add(info, BorderLayout.SOUTH);
        return panel;
    }

    private void addNavigation(JPanel panel, String label, Page target) {
        JButton button = new JButton(label);
        DesktopTheme.button(button, false);
        button.addActionListener(event -> showPage(target));
        navigationButtons.put(target, button);
        panel.add(button);
    }

    private void showPage(Page target) {
        page = target;
        pageTitle.setText(target.title);
        search.setVisible(target == Page.SEARCH);
        navigationButtons.forEach((item, button) -> button.getModel().setSelected(item == target));
        refreshTracks();
        if (target == Page.SEARCH) search.requestFocusInWindow();
    }

    private List<Track> allTracks() {
        List<Track> all = new ArrayList<>(local);
        all.addAll(phone);
        return all;
    }

    private void refreshTracks() {
        String query = search.getText().trim().toLowerCase(Locale.ROOT);
        List<Track> visible = switch (page) {
            case HOME -> {
                List<Track> recent = new ArrayList<>();
                List<Track> all = allTracks();
                for (String key : state.recent()) all.stream().filter(t -> t.key().equals(key)).findFirst().ifPresent(recent::add);
                yield recent.isEmpty() ? all : recent;
            }
            case LIBRARY -> allTracks();
            case FAVORITES -> allTracks().stream().filter(track -> favorites.contains(track.key())).toList();
            case SEARCH -> allTracks().stream().filter(track -> track.label().toLowerCase(Locale.ROOT).contains(query)).toList();
            case QUEUE -> List.copyOf(queue);
        };
        Track selected = tracks.getSelectedValue();
        library.clear();
        library.addAll(visible);
        if (selected != null) tracks.setSelectedValue(selected, true);
        pageCaption.setText(switch (page) {
            case HOME -> state.recent().isEmpty() ? "Your music, ready to play" : "Recently played";
            case LIBRARY -> local.size() + " on this PC · " + phone.size() + " from your phone";
            case SEARCH -> visible.size() + (visible.size() == 1 ? " match" : " matches");
            case FAVORITES -> visible.size() + (visible.size() == 1 ? " favorite" : " favorites");
            case QUEUE -> vibeEnabled ? "Vibe is on" : visible.size() + (visible.size() == 1 ? " song" : " songs");
        });
        libraryContent.show(libraryView, visible.isEmpty() ? "empty" : "tracks");
        if (visible.isEmpty()) showEmptyLibrary();
        queueButton.setText(page == Page.QUEUE ? "Library" : "Queue");
        updateControls();
    }

    private void showEmptyLibrary() {
        emptyTitle.setText(switch (page) {
            case HOME, LIBRARY -> "Add your music";
            case FAVORITES -> "No favorites yet";
            case SEARCH -> "No matching tracks";
            case QUEUE -> "The queue is empty";
        });
        emptyHint.setText(switch (page) {
            case HOME, LIBRARY -> "Open a folder on this PC or browse a paired phone.";
            case FAVORITES -> "Tap the heart on a song to save it here.";
            case SEARCH -> "Try a different title or folder name.";
            case QUEUE -> "Play a song or add it to the queue.";
        });
        emptyAction.setText(page == Page.HOME || page == Page.LIBRARY ? "Open music folder" : "Browse library");
        emptyAction.setVisible(page != Page.SEARCH);
    }

    private void updateControls() {
        Track selected = tracks.getSelectedValue();
        play.setEnabled(selected != null || player != null);
        stop.setEnabled(player != null || fetching);
        favorite.setEnabled(selected != null || playingTrack != null);
        Track target = playingTrack != null ? playingTrack : selected;
        favorite.setText(target != null && favorites.contains(target.key()) ? "♥" : "♡");
        similar.setEnabled(vibeEnabled || (!analyzing && (playingTrack != null || selected != null)));
        share.setEnabled(server != null || !local.isEmpty());
    }

    private void chooseOutput() {
        Track current = playingTrack;
        if (current == null) current = tracks.getSelectedValue();
        if (current == null) return;
        Track selected = current;
        int localIndex = local.indexOf(selected);
        LanLibrary.Peer target = selected.peer() != null && selected.peer().supportsOutput()
                ? selected.peer() : pairedPhone;
        boolean fromPhone = target != null && target == selected.peer() && target.supportsOutput();
        var offer = !fromPhone && target != null && server != null && localIndex >= 0
                ? server.grant(new LanLibrary.Track(Integer.toString(localIndex), selected.title())) : null;
        Object[] destinations = fromPhone || offer != null
                ? new Object[]{"This PC", "Paired phone"} : new Object[]{"This PC"};
        int choice = JOptionPane.showOptionDialog(window, "Choose where Swara plays this track.", "Audio output",
                JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, destinations, destinations[0]);
        if (choice == 0) {
            if (player != null && selected.equals(playingTrack)) command("set_property", "pause", false);
            else beginTrack(selected);
            return;
        }
        if (choice != 1) return;
        MpvSession previous = player;
        long position = (long) (positionSeconds * 1000);
        new SwingWorker<Boolean, Void>() {
            @Override protected Boolean doInBackground() throws IOException {
                return fromPhone ? target.playOnSource(selected.remote(), position) : target.playFrom(offer, position);
            }

            @Override protected void done() {
                try {
                    if (get()) {
                        if (player == previous) command("set_property", "pause", true);
                        status.setText("Playing on the paired phone.");
                    } else status.setText("The paired phone could not start playback.");
                } catch (ExecutionException e) {
                    status.setText("Could not reach the paired phone.");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    private void startVoice() {
        if (voiceBusy) {
            voiceRequest++;
            voiceButton.setText("✦  Hey Swara");
            status.setText("Voice command cancelled.");
            return;
        }
        voiceBusy = true;
        int request = ++voiceRequest;
        String language = voiceLanguage;
        voiceButton.setText("Cancel voice");
        status.setText("Preparing the microphone…");
        new SwingWorker<String, Void>() {
            @Override protected String doInBackground() throws Exception {
                return voice.listen(language, () -> request != voiceRequest,
                        () -> voiceStatus(request, "Listening…"),
                        () -> voiceStatus(request, "Recognizing the command…"));
            }

            @Override protected void done() {
                voiceBusy = false;
                voiceButton.setText("✦  Hey Swara");
                if (request != voiceRequest || !window.isDisplayable()) return;
                try {
                    runVoiceCommand(get());
                } catch (ExecutionException e) {
                    status.setText("Could not use voice. Check that a 16 kHz microphone is available.");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    private void voiceStatus(int request, String message) {
        SwingUtilities.invokeLater(() -> {
            if (request == voiceRequest) status.setText(message);
        });
    }

    private void runVoiceCommand(String text) {
        var intent = com.psthetech.swara.voice.intent.IntentParser.parse(text);
        switch (intent.getType()) {
            case PAUSE -> command("set_property", "pause", true);
            case RESUME -> {
                if (player == null) playSelected();
                else command("set_property", "pause", false);
            }
            case NEXT -> moveQueue(1, false);
            case PREVIOUS -> moveQueue(-1, false);
            case PLAY_ANY, PLAY_ARTIST, PLAY_ALBUM -> {
                String query = intent.getQuery();
                List<Track> all = allTracks();
                List<Track> matches = all.stream().filter(track -> normalize(track.title()).equals(query)).toList();
                if (matches.isEmpty()) matches = all.stream()
                        .filter(track -> normalize(track.label()).contains(query)).toList();
                if (matches.size() == 1) setQueue(all, matches.get(0));
                else if (matches.size() > 1) {
                    showPage(Page.SEARCH);
                    search.setText(query);
                    status.setText("Choose the song you meant.");
                } else status.setText("No song matched “" + query + "”.");
            }
            default -> status.setText("Try “play” with a song title, “pause”, or “next”.");
        }
    }

    private static String normalize(String value) {
        return com.psthetech.swara.voice.intent.IntentParser.normalize(value);
    }

    private void toggleFavorite() {
        Track track = playingTrack != null ? playingTrack : tracks.getSelectedValue();
        if (track != null) toggleFavorite(track);
    }

    private void toggleFavorite(Track track) {
        if (!favorites.remove(track.key())) favorites.add(track.key());
        state.save();
        refreshTracks();
    }

    private void playlists() {
        var choices = new ArrayList<>(state.playlists().keySet());
        choices.add("New playlist…");
        String choice = (String) JOptionPane.showInputDialog(window, "Choose a playlist.", "Playlists",
                JOptionPane.PLAIN_MESSAGE, null, choices.toArray(), choices.get(0));
        if (choice == null) return;
        if (choice.equals("New playlist…")) {
            String name = JOptionPane.showInputDialog(window, "Playlist name");
            if (name == null || name.isBlank() || choices.contains(name.trim())) return;
            choice = name.trim();
            state.playlists().put(choice, new ArrayList<>());
            state.save();
        }
        List<String> playlist = state.playlists().get(choice);
        List<Track> tracksInPlaylist = new ArrayList<>();
        List<Track> all = allTracks();
        for (String key : playlist) all.stream().filter(track -> track.key().equals(key)).findFirst().ifPresent(tracksInPlaylist::add);
        String[] actions = {"Play playlist", "Add selected song", "Remove selected song", "Delete playlist"};
        int action = JOptionPane.showOptionDialog(window, tracksInPlaylist.size() + " available songs", choice,
                JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, actions, actions[0]);
        Track selected = tracks.getSelectedValue();
        if (action == 0 && !tracksInPlaylist.isEmpty()) {
            setQueue(tracksInPlaylist, tracksInPlaylist.get(0));
        } else if (action == 1 && selected != null && !playlist.contains(selected.key())) {
            playlist.add(selected.key());
        } else if (action == 2 && selected != null) {
            playlist.remove(selected.key());
        } else if (action == 3 && JOptionPane.showConfirmDialog(window, "Delete “" + choice + "”?",
                "Playlists", JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
            state.playlists().remove(choice);
        }
        state.save();
    }

    private void chooseFolder() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (chooser.showOpenDialog(window) != JFileChooser.APPROVE_OPTION) return;
        loadFolder(chooser.getSelectedFile().toPath());
    }

    private void loadFolder(Path folder) {
        browse.setEnabled(false);
        status.setText("Scanning " + folder);
        new SwingWorker<java.util.List<Track>, Void>() {
            @Override
            protected java.util.List<Track> doInBackground() throws IOException {
                try (var entries = Files.walk(folder)) {
                    return entries.filter(path -> Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS))
                            .filter(SwaraDesktop::isAudio)
                            .sorted()
                            .map(path -> new Track(folder.relativize(path).toString(), path.toAbsolutePath(), null, null))
                            .toList();
                }
            }

            @Override
            protected void done() {
                browse.setEnabled(true);
                try {
                    var found = get();
                    if (server != null) stopSharing();
                    local = found;
                    state.folder(folder);
                    showPage(Page.LIBRARY);
                    status.setText(found.size() + " tracks in " + folder);
                } catch (ExecutionException e) {
                    status.setText("Could not scan this folder. " + e.getCause().getMessage());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    status.setText("Folder scan interrupted.");
                }
            }
        }.execute();
    }

    static boolean isAudio(Path path) {
        String name = path.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot > 0 && AUDIO.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    private void shareLibrary() {
        if (server != null) {
            stopSharing();
            status.setText("Sharing stopped.");
            return;
        }
        try {
            var addresses = LanLibrary.localAddresses();
            if (addresses.isEmpty()) {
                status.setText("Join a local network first.");
                return;
            }
            String address = (String) JOptionPane.showInputDialog(window, "Choose this PC’s LAN address.",
                    "Share PC library", JOptionPane.PLAIN_MESSAGE, null, addresses.toArray(), addresses.get(0));
            if (address == null) return;
            List<Track> offered = local;
            new SwingWorker<LanLibrary.Server, Void>() {
                @Override protected LanLibrary.Server doInBackground() throws Exception {
                    DesktopIdentity identity = DesktopIdentity.create();
                    return new LanLibrary.Server(identity.tls(), identity.certificate(), address, new LanLibrary.Source() {
                        @Override public List<LanLibrary.Track> tracks() {
                            var result = new ArrayList<LanLibrary.Track>();
                            for (int i = 0; i < offered.size(); i++) {
                                result.add(new LanLibrary.Track(Integer.toString(i), offered.get(i).label()));
                            }
                            return result;
                        }

                        @Override public List<LanLibrary.Track> similar(String id) throws IOException {
                            int index;
                            try {
                                index = Integer.parseInt(id);
                            } catch (NumberFormatException e) {
                                return List.of();
                            }
                            if (index < 0 || index >= offered.size()) return List.of();
                            try {
                                List<Track> ranked = recommend(offered.get(index), offered, 48);
                                return ranked.stream().map(t -> new LanLibrary.Track(
                                        Integer.toString(offered.indexOf(t)), t.label())).toList();
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                throw new IOException("Analysis interrupted.", e);
                            }
                        }

                        @Override public long length(String id) throws IOException {
                            Track track = offeredTrack(offered, id);
                            return track == null ? -1 : Files.size(track.path());
                        }

                        @Override public byte[] artwork(String id) throws IOException {
                            Track track = offeredTrack(offered, id);
                            if (track == null) return null;
                            try {
                                var art = TrackArtwork.readLocal(track.path());
                                if (art == null) return null;
                                var output = new java.io.ByteArrayOutputStream();
                                return javax.imageio.ImageIO.write(art, "png", output) ? output.toByteArray() : null;
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                return null;
                            }
                        }

                        @Override public boolean play(String id, long positionMs) {
                            Track track = offeredTrack(offered, id);
                            return track != null && playOnDesktop(track, positionMs);
                        }

                        @Override public boolean playFrom(LanLibrary.Peer peer, LanLibrary.Track track, long positionMs) {
                            return playOnDesktop(new Track(track.title, null, peer, track), positionMs);
                        }

                        @Override public java.io.InputStream open(String id) throws IOException {
                            try {
                                Path path = offered.get(Integer.parseInt(id)).path();
                                return Files.newInputStream(path, java.nio.file.LinkOption.NOFOLLOW_LINKS);
                            } catch (IndexOutOfBoundsException | NumberFormatException e) {
                                return null;
                            }
                        }
                    });
                }

                @Override protected void done() {
                    try {
                        LanLibrary.Server started = get();
                        if (!window.isDisplayable() || local != offered) {
                            started.close();
                            return;
                        }
                        server = started;
                        share.setText("Stop sharing");
                        status.setText("Sharing PC library.");
                        JOptionPane.showMessageDialog(window,
                                new Object[]{"IP address: " + server.address(), "Pairing code: " + server.code()},
                                "Pair with Swara on your phone", JOptionPane.PLAIN_MESSAGE);
                    } catch (ExecutionException e) {
                        status.setText("Sharing failed. " + e.getCause().getMessage());
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } finally {
                        share.setEnabled(!local.isEmpty());
                    }
                }
            }.execute();
            share.setEnabled(false);
        } catch (IOException e) {
            status.setText(e.getMessage());
        }
    }

    private static Track offeredTrack(List<Track> offered, String id) {
        try { return offered.get(Integer.parseInt(id)); }
        catch (IndexOutOfBoundsException | NumberFormatException e) { return null; }
    }

    private boolean playOnDesktop(Track track, long positionMs) {
        var launch = new java.util.concurrent.FutureTask<Boolean>(() -> {
            if (!window.isDisplayable()) return false;
            queue.clear();
            queue.add(track);
            beginTrack(track, positionMs / 1000.0);
            return player != null || fetching;
        });
        SwingUtilities.invokeLater(launch);
        try { return launch.get(3, java.util.concurrent.TimeUnit.SECONDS); }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException | java.util.concurrent.TimeoutException e) {
            return false;
        } finally { launch.cancel(false); }
    }

    private void stopSharing() {
        server.close();
        server = null;
        share.setText("Share PC library");
    }

    private void connectToPhone() {
        var addressField = new javax.swing.JTextField(16);
        var codeField = new javax.swing.JTextField(8);
        int action = JOptionPane.showConfirmDialog(window,
                new Object[]{"IP address shown on your phone", addressField, "8-digit pairing code", codeField},
                "Pair with phone", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (action != JOptionPane.OK_OPTION) return;
        String address = addressField.getText();
        String code = codeField.getText();
        connect.setEnabled(false);
        new SwingWorker<List<Track>, Void>() {
            private LanLibrary.Peer peer;

            @Override protected List<Track> doInBackground() throws Exception {
                peer = LanLibrary.Peer.pair(address, code);
                return peer.list().stream().map(t -> new Track(t.title, null, peer, t)).toList();
            }

            @Override protected void done() {
                connect.setEnabled(true);
                try {
                    phone = get();
                    pairedPhone = peer;
                    thumbnails.keySet().removeIf(key -> key.startsWith("phone:"));
                    showPage(Page.LIBRARY);
                    status.setText("Phone library loaded.");
                } catch (ExecutionException e) {
                    status.setText("Could not open phone library. " + e.getCause().getMessage());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    private List<Track> recommend(Track seed, List<Track> pool, int limit)
            throws IOException, InterruptedException {
        List<com.psthetech.swara.vibe.dsp.AudioFeatures> anchor = audioFeatures(seed);
        if (anchor.isEmpty()) return List.of();
        var ranked = new ArrayList<RankedTrack>();
        int remoteCount = 0;
        int considered = 0;
        for (Track candidate : pool) {
            if (candidate.equals(seed)) continue;
            if (candidate.path() == null && remoteCount++ >= 12) continue;
            if (considered++ >= limit || Thread.currentThread().isInterrupted()) break;
            try {
                double distance = AudioSimilarity.distance(anchor, audioFeatures(candidate));
                if (Double.isFinite(distance)) ranked.add(new RankedTrack(candidate, distance));
            } catch (IOException ignored) {
                // An unavailable file does not invalidate the rest of the library.
            }
        }
        return ranked.stream().sorted(Comparator.comparingDouble(RankedTrack::distance))
                .limit(20).map(RankedTrack::track).toList();
    }

    private List<com.psthetech.swara.vibe.dsp.AudioFeatures> audioFeatures(Track track)
            throws IOException, InterruptedException {
        if (track.path() != null) return similarity.analyze(track.path());
        try (var stream = new DesktopStream(track.peer(), track.remote())) {
            return similarity.remote(stream.url());
        }
    }

    private void findSimilar() {
        if (vibeEnabled) {
            vibeEnabled = false;
            similar.getModel().setSelected(false);
            status.setText("Vibe is off.");
            return;
        }
        Track seed = playingTrack != null ? playingTrack : tracks.getSelectedValue();
        if (seed == null) return;
        List<Track> pool = allTracks();
        if (pool.stream().noneMatch(candidate -> !candidate.equals(seed))) {
            status.setText("Add another song to start Vibe.");
            return;
        }
        analyzing = true;
        updateControls();
        status.setText("Finding songs that fit " + seed.title() + "…");
        new SwingWorker<List<Track>, Void>() {
            @Override protected List<Track> doInBackground() throws Exception {
                return recommend(seed, pool, 32);
            }

            @Override protected void done() {
                analyzing = false;
                if (!window.isDisplayable()) return;
                try {
                    List<Track> matches = get();
                    if (matches.isEmpty()) {
                        status.setText("Vibe could not analyze enough playable tracks.");
                        return;
                    }
                    vibeEnabled = true;
                    similar.getModel().setSelected(true);
                    Track playing = playingTrack;
                    queue.clear();
                    queue.add(playing == null ? seed : playing);
                    for (Track match : matches) if (!queue.contains(match)) queue.add(match);
                    if (playing == null) beginTrack(seed);
                    showPage(Page.QUEUE);
                    status.setText("Vibe queued " + (queue.size() - 1) + " similar songs.");
                } catch (ExecutionException e) {
                    status.setText("Vibe could not read the seed track. Check ffmpeg and the connection.");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    updateControls();
                }
            }
        }.execute();
    }

    private void playOrPause() {
        if (player != null) {
            command("cycle", "pause");
        } else {
            playSelected();
        }
    }

    private void playSelected() {
        Track track = tracks.getSelectedValue();
        if (track == null) return;
        if (page == Page.QUEUE) {
            beginTrack(track);
            return;
        }
        setQueue(java.util.Collections.list(library.elements()), track);
    }

    private void setQueue(List<Track> tracksToPlay, Track first) {
        queue.clear();
        queue.addAll(tracksToPlay);
        if (shuffled) shuffleQueue(first);
        beginTrack(first);
    }

    private void toggleShuffle() {
        shuffled = !shuffled;
        shuffle.getModel().setSelected(shuffled);
        if (shuffled) shuffleQueue(playingTrack);
        if (page == Page.QUEUE) refreshTracks();
        status.setText(shuffled ? "Shuffle on." : "Shuffle off.");
    }

    private void shuffleQueue(Track first) {
        if (first != null) queue.remove(first);
        java.util.Collections.shuffle(queue);
        if (first != null) queue.add(0, first);
    }

    private void moveQueue(int step, boolean automatic) {
        if (queue.isEmpty()) return;
        int index = queue.indexOf(playingTrack);
        if (automatic && repeatMode == 1 && index >= 0) {
            beginTrack(queue.get(index));
            return;
        }
        int next = index + step;
        if (next < 0 || next >= queue.size()) {
            if (repeatMode != 2) return;
            next = Math.floorMod(next, queue.size());
        }
        beginTrack(queue.get(next));
    }

    private void beginTrack(Track track) {
        beginTrack(track, 0);
    }

    private void beginTrack(Track track, double startSeconds) {
        stopPlayback();
        playingTrack = track;
        nowTitle.setText(track.title());
        nowSubtitle.setText(track.subtitle());
        if (page == Page.QUEUE) refreshTracks();
        if (track.path() != null) {
            preparePlayback(track.path(), track, false, startSeconds);
            return;
        }
        if (!karaokeEnabled) {
            try {
                DesktopStream stream = new DesktopStream(track.peer(), track.remote());
                activeStream = stream;
                startPlayer(stream.url(), null, track, false, startSeconds, stream);
            } catch (IOException e) {
                status.setText("Could not start the shared track.");
            }
            return;
        }
        int request = playbackRequest;
        fetching = true;
        updateControls();
        status.setText("Fetching " + track.title());
        new SwingWorker<Path, Void>() {
            @Override protected Path doInBackground() throws IOException {
                Path path = Files.createTempFile("swara-track-", ".audio");
                try (var output = Files.newOutputStream(path)) {
                    track.peer().copy(track.remote(), output);
                    return path;
                } catch (IOException e) {
                    deleteTrack(path);
                    throw e;
                }
            }

            @Override protected void done() {
                try {
                    Path path = get();
                    if (!window.isDisplayable() || request != playbackRequest) {
                        deleteTrack(path);
                        return;
                    }
                    fetching = false;
                    preparePlayback(path, track, true, startSeconds);
                } catch (ExecutionException e) {
                    if (request == playbackRequest) {
                        fetching = false;
                        status.setText("Could not receive the selected track.");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                updateControls();
            }
        }.execute();
    }

    private void preparePlayback(Path path, Track track, boolean temporary, double startSeconds) {
        if (!karaokeEnabled) {
            startPlayer(path, track, temporary, startSeconds);
            return;
        }
        int request = playbackRequest;
        fetching = true;
        updateControls();
        status.setText("Preparing Korokae for " + track.title());
        new SwingWorker<Path, Void>() {
            @Override protected Path doInBackground() throws Exception {
                try {
                    return vocalRemoval.render(path, () -> request != playbackRequest);
                } finally {
                    if (temporary) deleteTrack(path);
                }
            }

            @Override protected void done() {
                try {
                    Path rendered = get();
                    if (!window.isDisplayable() || request != playbackRequest) {
                        deleteTrack(rendered);
                        return;
                    }
                    fetching = false;
                    startPlayer(rendered, track, true, startSeconds);
                } catch (ExecutionException e) {
                    if (request != playbackRequest) return;
                    fetching = false;
                    status.setText("Korokae could not prepare this track. Check that ffmpeg is on PATH.");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                updateControls();
            }
        }.execute();
    }

    private void startPlayer(Path path, Track track, boolean temporary, double startSeconds) {
        startPlayer(path.toString(), path, track, temporary, startSeconds, null);
    }

    private void startPlayer(String input, Path path, Track track, boolean temporary, double startSeconds,
                             DesktopStream stream) {
        try {
            MpvSession session = new MpvSession(input, volume.getValue(), equalizerFilter(), startSeconds);
            player = session;
            state.played(track.key());
            if (page == Page.HOME) refreshTracks();
            play.setText("Ⅱ");
            play.setToolTipText("Pause");
            status.setText("Playing " + track.title());
            loadArtwork(track, session, stream);
            disc.spinning(true);
            session.process.onExit().thenRun(() -> {
                if (temporary) deleteTrack(path);
                if (stream != null) stream.close();
                SwingUtilities.invokeLater(() -> {
                    if (player != session) return;
                    player = null;
                    if (activeStream == stream) activeStream = null;
                    disc.spinning(false);
                    play.setText("▶");
                    play.setToolTipText("Play");
                    seek.setEnabled(false);
                    updateControls();
                    if (session.process.exitValue() == 0) {
                        if (sleepAtTrackEnd) {
                            sleepAtTrackEnd = false;
                            status.setText("Sleep timer ended.");
                        } else {
                            status.setText("Playback finished.");
                            moveQueue(1, true);
                        }
                    } else {
                        status.setText("Could not play " + track.title());
                    }
                });
            });
        } catch (IOException e) {
            if (temporary) deleteTrack(path);
            if (stream != null) stream.close();
            status.setText("Could not start mpv. Make sure mpv is available on PATH.");
        }
        updateControls();
    }

    private void loadArtwork(Track track, MpvSession session, DesktopStream stream) {
        new SwingWorker<java.awt.image.BufferedImage, Void>() {
            @Override protected java.awt.image.BufferedImage doInBackground() throws IOException, InterruptedException {
                if (track.path() != null) return TrackArtwork.readLocal(track.path());
                try {
                    byte[] art = track.peer().artwork(track.remote());
                    if (art != null) return javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(art));
                } catch (IOException ignored) { }
                return stream == null ? null : TrackArtwork.readEmbedded(stream.url());
            }

            @Override protected void done() {
                if (player != session) return;
                try { disc.artwork(get()); } catch (ExecutionException ignored) {
                } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
        }.execute();
    }

    private void command(Object... args) {
        MpvSession session = player;
        if (session == null) return;
        playerIo.execute(() -> {
            try { session.request(args); } catch (IOException ignored) { }
        });
    }

    private void pollPlayer() {
        MpvSession session = player;
        if (session == null || polling) return;
        polling = true;
        playerIo.execute(() -> {
            try {
                Object now = session.request("get_property", "time-pos");
                Object total = session.request("get_property", "duration");
                boolean paused = Boolean.TRUE.equals(session.request("get_property", "pause"));
                Object meta = session.request("get_property", "metadata");
                SwingUtilities.invokeLater(() -> {
                    if (player != session) return;
                    updateProgress(now, total, paused);
                    if (meta instanceof org.json.JSONObject metadata) {
                        String title = metadata.optString("title", metadata.optString("TITLE", ""));
                        String artist = metadata.optString("artist", metadata.optString("ARTIST", ""));
                        String album = metadata.optString("album", metadata.optString("ALBUM", ""));
                        if (!title.isBlank()) nowTitle.setText(title);
                        if (!artist.isBlank() || !album.isBlank()) {
                            nowSubtitle.setText(artist.isBlank() ? album : album.isBlank() ? artist : artist + " · " + album);
                        }
                    }
                });
            } catch (IOException ignored) {
                // mpv can take a moment to create the IPC socket or exit between requests.
            } finally {
                SwingUtilities.invokeLater(() -> polling = false);
            }
        });
    }

    private void updateProgress(Object now, Object total, boolean paused) {
        double current = now instanceof Number n ? n.doubleValue() : 0;
        positionSeconds = current;
        durationSeconds = total instanceof Number n ? n.doubleValue() : 0;
        disc.spinning(player != null && !paused);
        play.setText(paused ? "▶" : "Ⅱ");
        play.setToolTipText(paused ? "Resume" : "Pause");
        if (!seek.getValueIsAdjusting()) {
            updatingSeek = true;
            seek.setEnabled(durationSeconds > 0);
            seek.setValue(durationSeconds > 0 ? (int) (current / durationSeconds * seek.getMaximum()) : 0);
            updatingSeek = false;
        }
        elapsed.setText(time(current));
        duration.setText(time(durationSeconds));
    }

    private static String time(double seconds) {
        long whole = Math.max(0, (long) seconds);
        return String.format(Locale.ROOT, "%d:%02d", whole / 60, whole % 60);
    }

    private void setSleepTimer() {
        String[] choices = {"Off", "End of track", "15 minutes", "30 minutes", "60 minutes"};
        String choice = (String) JOptionPane.showInputDialog(window, "Pause playback after", "Sleep timer",
                JOptionPane.PLAIN_MESSAGE, null, choices, choices[0]);
        if (choice == null) return;
        if (sleepTimer != null) sleepTimer.stop();
        sleepAtTrackEnd = choice.equals("End of track");
        if (sleepAtTrackEnd) {
            status.setText("Playback will stop at the end of the track.");
            return;
        }
        if (choice.equals("Off")) {
            status.setText("Sleep timer off.");
            return;
        }
        int minutes = Integer.parseInt(choice.substring(0, 2));
        sleepTimer = new javax.swing.Timer(minutes * 60_000, event -> {
            command("set_property", "pause", true);
            status.setText("Sleep timer ended.");
        });
        sleepTimer.setRepeats(false);
        sleepTimer.start();
        status.setText("Sleep timer set for " + choice + ".");
    }

    private void setEqualizer() {
        var presets = com.psthetech.swara.audio.EqPresets.PRESETS;
        String[] names = java.util.Arrays.stream(presets).map(preset -> preset.label).toArray(String[]::new);
        String chosen = (String) JOptionPane.showInputDialog(window, "Choose an equalizer preset.", "Equalizer",
                JOptionPane.PLAIN_MESSAGE, null, names, eqPreset.label);
        if (chosen == null) return;
        for (var preset : presets) if (preset.label.equals(chosen)) eqPreset = preset;
        command("af", "set", equalizerFilter());
        status.setText("Equalizer · " + chosen);
    }

    private String equalizerFilter() {
        var frequencies = com.psthetech.swara.audio.EqPresets.REF_FREQS_HZ;
        List<String> filters = new ArrayList<>();
        for (int i = 0; i < frequencies.length; i++) {
            if (eqPreset.gainsDb[i] != 0) filters.add("equalizer=f=" + frequencies[i] + ":t=o:w=1:g=" + eqPreset.gainsDb[i]);
        }
        return filters.isEmpty() ? "" : "lavfi=[" + String.join(",", filters) + "]";
    }

    private static void deleteTrack(Path path) {
        try { Files.deleteIfExists(path); } catch (IOException ignored) { }
    }

    private void stopPlayback() {
        playbackRequest++;
        fetching = false;
        MpvSession current = player;
        player = null;
        if (current != null) current.stop();
        if (activeStream != null) {
            activeStream.close();
            activeStream = null;
        }
        playingTrack = null;
        disc.artwork(null);
        updateProgress(null, null, true);
        nowTitle.setText("Nothing playing");
        nowSubtitle.setText("Select a song to play");
        status.setText("Playback stopped.");
        updateControls();
    }

    private record Track(String label, Path path, LanLibrary.Peer peer, LanLibrary.Track remote) {
        String title() {
            if (path == null) {
                int separator = label.indexOf(" · ");
                return separator < 0 ? label : label.substring(0, separator);
            }
            String filename = path.getFileName().toString();
            return filename.substring(0, filename.lastIndexOf('.'));
        }

        String subtitle() {
            if (path == null) {
                int separator = label.indexOf(" · ");
                return separator < 0 ? "Phone library" : label.substring(separator + 3) + " · Phone";
            }
            Path folder = path.getParent();
            return folder == null || folder.getFileName() == null ? "PC library" : folder.getFileName().toString();
        }

        String key() { return path == null ? "phone:" + label : path.toString(); }

        @Override public String toString() { return title(); }
    }
}
