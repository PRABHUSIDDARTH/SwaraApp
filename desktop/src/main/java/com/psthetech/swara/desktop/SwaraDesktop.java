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
import com.psthetech.swara.playlistimport.PlaylistImporter;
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
        HOME("Home"), LIBRARY("Library"), SEARCH("Search"), FAVORITES("Favorites"), QUEUE("Queue"), PLAYLIST("Playlist"),
        PHONE_PLAYLIST("Phone playlist");
        final String title;
        Page(String title) { this.title = title; }
    }

    private enum PlaylistAction {
        CREATE("New playlist…"), IMPORT("Import playlist file…");
        private final String label;
        PlaylistAction(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    private final JFrame window = new JFrame("Swara");
    private final DesktopLibraryState state = new DesktopLibraryState();
    private final Set<String> favorites = state.favorites();
    private final PlaybackQueue<Track> queue = new PlaybackQueue<>();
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
    private final Poster.Cover disc = new Poster.Cover(DesktopTheme.px(60));
    private final DesktopTheme.Hero hero = new DesktopTheme.Hero();
    private final JPanel playlistLinks = new JPanel();
    private String currentPlaylist;
    /** Keyed like {@link Track#key()}. Filled in the background. */
    private final java.util.Map<String, SongDetails> details = new java.util.concurrent.ConcurrentHashMap<>();
    private final javax.swing.JComboBox<SongDetails.Order> sortBy =
            new javax.swing.JComboBox<>(SongDetails.Order.values());
    private long currentPhonePlaylist;
    private final PhonePlaylists phonePlaylists = new PhonePlaylists(() -> this.pairedPhone,
            this::phonePlaylistsChanged, this::showPlaylistProblem);
    private MiniPlayer mini;
    private String playingArtist = "";
    private String playingAlbum = "";
    private final JButton previousButton = new JButton("⏮");
    private final JButton nextButton = new JButton("⏭");
    private final PhonePanel phonePanel = new PhonePanel(() -> this.pairedPhone);
    private final Listening listening = new Listening(
            Path.of(System.getProperty("user.home"), ".swara", "listening.json"));
    private long listenedAt;
    private Track countedTrack;
    private double countedSeconds;
    private final JButton browse = new JButton("Open music folder");
    private final JButton play = new JButton("▶");
    private final JButton stop = new JButton("Stop");
    private final JButton share = new JButton("Share PC library");
    private final JButton connect = new JButton("Connect phone");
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
    private final javax.swing.Timer poll = new javax.swing.Timer(500, event -> {
        rememberSession();
        if (this.mediaKeys != null) this.mediaKeys.update();
        pollPlayer();
    });
    private final java.util.concurrent.ExecutorService playerIo = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread worker = new Thread(r, "swara-desktop-player");
        worker.setDaemon(true);
        return worker;
    });
    private List<Track> local = List.of();
    private List<Track> phone = List.of();
    private LanLibrary.Peer pairedPhone;
    private final JButton output = new JButton("Output");
    private final PhonePolling phonePolling = new PhonePolling(window, phonePanel, phonePlaylists);
    private DesktopStream activeStream;
    private boolean vibeEnabled;
    private LanLibrary.Server server;
    private MpvSession player;
    private Double pendingSpeed;
    private boolean readingAudioStats;
    private Track playingTrack;
    private Page page = Page.HOME;
    private JPanel sidebar;
    private final JButton expand = new JButton();
    private boolean expanded;
    private JPanel rootPane;
    private JPanel libraryPane;
    private DiscView discView;
    private JPanel playerBar;
    private boolean polling;
    private boolean fetching;
    private boolean updatingSeek;
    private boolean shuffled;
    private MediaKeys mediaKeys;
    /** A restored song waiting for Play; nothing sounds on its own. */
    private Track resumeTrack;
    private double resumeSeconds;
    /** True while some of the saved queue is still unavailable, for example phone songs. */
    private boolean restorePending = true;
    private String rememberedSession = "";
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
        JPanel root = DesktopTheme.canvas(new BorderLayout());
        window.setContentPane(root);

        sidebar = new JPanel(new BorderLayout(0, 12));
        sidebar.setBackground(DesktopTheme.PANEL);
        sidebar.setBorder(new EmptyBorder(18, 12, 14, 12));
        JPanel menu = new JPanel();
        menu.setOpaque(false);
        menu.setLayout(new BoxLayout(menu, BoxLayout.Y_AXIS));
        row(menu, DesktopTheme.label("Swara", 28, Font.BOLD, DesktopTheme.GOLD));
        menu.add(Box.createVerticalStrut(14));
        for (Page target : List.of(Page.HOME, Page.LIBRARY, Page.SEARCH, Page.FAVORITES, Page.QUEUE)) {
            addNavigation(menu, target.title, target);
        }
        menu.add(Box.createVerticalStrut(16));
        JButton wrapped = new JButton("Wrapped");
        DesktopTheme.link(wrapped);
        wrapped.addActionListener(event -> showWrapped());
        row(menu, wrapped);
        menu.add(Box.createVerticalStrut(12));
        row(menu, DesktopTheme.label("Playlists", 12, Font.BOLD, DesktopTheme.MUTED));
        playlistLinks.setOpaque(false);
        playlistLinks.setLayout(new BoxLayout(playlistLinks, BoxLayout.Y_AXIS));
        row(menu, playlistLinks);
        JScrollPane menuScroll = new JScrollPane(new DesktopTheme.Page(menu),
                JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        menuScroll.setBorder(null);
        menuScroll.setOpaque(false);
        menuScroll.getViewport().setOpaque(false);
        sidebar.add(menuScroll, BorderLayout.CENTER);
        JPanel sources = new JPanel(new GridLayout(0, 1, 0, 6));
        sources.setOpaque(false);
        for (JButton button : List.of(browse, connect, share, voiceButton)) {
            DesktopTheme.button(button, button == voiceButton);
            sources.add(button);
        }
        menu.add(Box.createVerticalStrut(12));
        row(menu, phonePanel);
        menu.add(Box.createVerticalStrut(16));
        row(menu, sources);
        sources.setMaximumSize(new Dimension(Integer.MAX_VALUE, sources.getPreferredSize().height));
        root.add(sidebar, BorderLayout.WEST);

        JPanel libraryCard = new JPanel(new BorderLayout(0, 12));
        libraryCard.setOpaque(false);
        libraryCard.setBorder(new EmptyBorder(14, 16, 8, 16));
        JPanel section = new JPanel();
        section.setOpaque(false);
        section.setLayout(new BoxLayout(section, BoxLayout.Y_AXIS));
        DesktopTheme.font(pageTitle, Font.BOLD, 40);
        pageTitle.setForeground(java.awt.Color.WHITE);
        pageCaption.setForeground(java.awt.Color.WHITE);
        hero.setLayout(new BoxLayout(hero, BoxLayout.Y_AXIS));
        hero.add(Box.createVerticalGlue());
        hero.add(pageTitle);
        hero.add(pageCaption);
        hero.setAlignmentX(Component.LEFT_ALIGNMENT);
        section.add(hero);
        JPanel libraryTools = new JPanel(new DesktopTheme.WrapLayout(FlowLayout.LEFT, 7, 4));
        libraryTools.setOpaque(false);
        for (JButton button : List.of(addPlaylist, queueButton, similar)) {
            DesktopTheme.button(button, false);
            libraryTools.add(button);
        }
        addPlaylist.setText("Manage playlists");
        var prefs = java.util.prefs.Preferences.userNodeForPackage(SwaraDesktop.class);
        try {
            sortBy.setSelectedItem(SongDetails.Order.valueOf(prefs.get("sort", "TITLE")));
        } catch (IllegalArgumentException ignored) { }
        DesktopTheme.font(sortBy, Font.PLAIN, 13);
        sortBy.getAccessibleContext().setAccessibleName("Sort songs");
        sortBy.setToolTipText("Sort songs");
        sortBy.addActionListener(event -> {
            prefs.put("sort", sortOrder().name());
            refreshTracks();
        });
        DesktopTheme.combo(sortBy);
        libraryTools.add(sortBy);
        search.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(DesktopTheme.STROKE),
                new EmptyBorder(8, 10, 8, 10)));
        search.getAccessibleContext().setAccessibleName("Search title or folder");
        DesktopTheme.font(search, Font.PLAIN, 13);
        search.setMaximumSize(new Dimension(Short.MAX_VALUE, DesktopTheme.px(42)));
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
        tracks.setFixedCellHeight(DesktopTheme.px(62));
        tracks.setBackground(DesktopTheme.BACK);
        tracks.setForeground(DesktopTheme.TEXT);
        tracks.setCellRenderer((list, item, index, selected, focused) -> {
            JPanel row = new JPanel(new BorderLayout(13, 0));
            row.setBackground(selected ? DesktopTheme.SELECTED : DesktopTheme.BACK);
            row.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createEmptyBorder(), new EmptyBorder(6, 8, 6, 8)));
            javax.swing.Icon preview = thumbnail(item);
            javax.swing.JComponent cover = preview == null ? new Poster.Cover(DesktopTheme.px(46))
                    : new JLabel("", preview, SwingConstants.CENTER);
            if (cover instanceof Poster.Cover poster) poster.show(item.key(), null);
            cover.setPreferredSize(new Dimension(DesktopTheme.px(47), DesktopTheme.px(46)));
            row.add(cover, BorderLayout.WEST);
            JPanel detail = new JPanel(new GridLayout(2, 1));
            detail.setOpaque(false);
            boolean current = page == Page.QUEUE
                    ? playingTrack != null && index == queue.current() : item.equals(playingTrack);
            detail.add(DesktopTheme.label(current ? "▶  " + item.title() : item.title(), 14, Font.BOLD,
                    current ? DesktopTheme.GOLD : DesktopTheme.TEXT));
            if (current && !selected) row.setBackground(DesktopTheme.PANEL);
            String sortedBy = sortable() ? detailsOf(item).describe(sortOrder()) : "";
            detail.add(DesktopTheme.label(sortedBy.isEmpty() ? item.subtitle() : sortedBy + "  ·  " + item.subtitle(),
                    12, Font.PLAIN, DesktopTheme.MUTED));
            row.add(detail, BorderLayout.CENTER);
            if (favorites.contains(item.key())) row.add(DesktopTheme.label("♥", 17, Font.PLAIN, DesktopTheme.GOLD),
                    BorderLayout.EAST);
            return row;
        });
        JScrollPane scroll = new JScrollPane(tracks);
        scroll.setBorder(null);
        scroll.getViewport().setBackground(DesktopTheme.BACK);
        libraryView.setOpaque(false);
        libraryView.add(scroll, "tracks");
        libraryView.add(emptyLibraryView(), "empty");
        libraryCard.add(libraryView, BorderLayout.CENTER);
        libraryCard.add(libraryTools, BorderLayout.SOUTH);
        root.add(libraryCard, BorderLayout.CENTER);
        libraryPane = libraryCard;
        rootPane = root;
        JButton collapse = new JButton();
        collapse.setToolTipText("Back to library (Esc)");
        Symbols.apply(collapse, text -> Symbols.COLLAPSE, 26, false);
        collapse.addActionListener(event -> setExpanded(false));
        discView = new DiscView(disc, seek.getModel(), nowTitle, nowSubtitle,
                () -> player != null && !"▶".equals(play.getText()), collapse);
        root.getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke("ESCAPE"), "swara-collapse");
        root.getActionMap().put("swara-collapse", new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent event) { setExpanded(false); }
        });

        JPanel footer = new JPanel(new BorderLayout());
        footer.setBackground(DesktopTheme.PANEL);
        footer.setBorder(new EmptyBorder(10, 16, 8, 16));
        playerBar = nowPlaying();
        footer.add(playerBar, BorderLayout.CENTER);
        footer.add(status, BorderLayout.SOUTH);
        root.add(footer, BorderLayout.SOUTH);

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
                status.setText("Voice language: " + name);
            });
        }
        voiceButton.setComponentPopupMenu(voiceMenu);
        refreshPlaylistLinks();
        root.addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override public void componentResized(java.awt.event.ComponentEvent event) { adapt(root); }
        });
        bindZoom(root, "control EQUALS", 1);
        bindZoom(root, "control PLUS", 1);
        bindZoom(root, "control ADD", 1);
        bindZoom(root, "control MINUS", -1);
        bindZoom(root, "control SUBTRACT", -1);
        bindZoom(root, "control 0", 0);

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
                rememberSession();
                if (mediaKeys != null) mediaKeys.close();
                listening.save();
                stopPlayback();
                voiceRequest++;
                poll.stop();
                if (sleepTimer != null) sleepTimer.stop();
                playerIo.shutdownNow();
                if (server != null) server.close();
                if (mini != null) mini.dispose();
                phonePolling.stop();
                phonePlaylists.stop();
            }
        });
        showPage(Page.HOME);
        java.awt.Rectangle usable = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        window.setMinimumSize(new Dimension(Math.min(720, usable.width), Math.min(560, usable.height)));
        window.setSize(Math.min(DesktopTheme.px(1110), usable.width), Math.min(DesktopTheme.px(760), usable.height));
        window.setLocationByPlatform(true);
        window.setVisible(true);
        poll.start();
        mediaKeys = new MediaKeys(mediaPlayer());
        String savedFolder = state.folder();
        if (savedFolder != null && Files.isDirectory(Path.of(savedFolder))) loadFolder(Path.of(savedFolder));
    }

    /** Narrow windows get a slimmer sidebar and a two-row player; short ones lose the banner. */
    private void adapt(JPanel root) {
        float width = root.getWidth() / DesktopTheme.scale();
        float height = root.getHeight() / DesktopTheme.scale();
        sidebar.setPreferredSize(new Dimension(DesktopTheme.px(width < 900 ? 170 : 220), 0));
        hero.setPreferredSize(new Dimension(0, DesktopTheme.px(height < 640 ? 84 : 150)));
        hero.setMaximumSize(new Dimension(Integer.MAX_VALUE, hero.getPreferredSize().height));
        boolean narrow = width < 1060;
        disc.setVisible(!narrow);
        root.revalidate();
        root.repaint();
    }

    private static void row(JPanel menu, javax.swing.JComponent item) {
        item.setAlignmentX(Component.LEFT_ALIGNMENT);
        item.setMaximumSize(new Dimension(Integer.MAX_VALUE, item instanceof JPanel
                ? Integer.MAX_VALUE : item.getPreferredSize().height));
        menu.add(item);
    }

    private void addPhonePlaylistLinks() {
        row(playlistLinks, DesktopTheme.label("On your phone", 11, Font.PLAIN, DesktopTheme.MUTED));
        for (PhonePlaylists.Playlist playlist : phonePlaylists.all()) {
            JButton link = new JButton(playlist.name());
            link.putClientProperty("html.disable", true);
            DesktopTheme.link(link);
            link.setToolTipText("Right-click to rename or delete");
            link.getModel().setSelected(page == Page.PHONE_PLAYLIST && playlist.id() == currentPhonePlaylist);
            link.addActionListener(event -> {
                currentPhonePlaylist = playlist.id();
                showPage(Page.PHONE_PLAYLIST);
                refreshPlaylistLinks();
                phonePlaylists.refresh();
            });
            var menu = new javax.swing.JPopupMenu();
            menu.add("Rename").addActionListener(event -> {
                String name = askName("Rename playlist", playlist.name());
                if (name != null) phonePlaylists.rename(playlist.id(), name);
            });
            menu.add("Delete").addActionListener(event -> {
                if (JOptionPane.showConfirmDialog(window, "Delete this playlist from your phone?", "Delete playlist",
                        JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) phonePlaylists.delete(playlist.id());
            });
            link.setComponentPopupMenu(menu);
            row(playlistLinks, link);
        }
        JButton create = new JButton("+ New playlist");
        DesktopTheme.link(create);
        create.addActionListener(event -> {
            String name = askName("New phone playlist", "");
            if (name != null) phonePlaylists.create(name, "");
        });
        row(playlistLinks, create);
    }

    private String askName(String title, String current) {
        String name = (String) JOptionPane.showInputDialog(window, "Playlist name", title,
                JOptionPane.PLAIN_MESSAGE, null, null, current);
        return name == null || name.isBlank() ? null : name.trim();
    }

    private void phonePlaylistsChanged() {
        if (page == Page.PHONE_PLAYLIST) {
            PhonePlaylists.Playlist open = phonePlaylists.get(currentPhonePlaylist);
            if (open == null) showPage(Page.LIBRARY);
            else {
                pageTitle.setText(open.name());
                refreshTracks();
            }
        }
        refreshPlaylistLinks();
    }

    private void showPlaylistProblem(String message) {
        status.setText(message);
    }

    private void refreshPlaylistLinks() {
        playlistLinks.removeAll();
        for (String name : state.playlists().keySet()) {
            JButton link = new JButton(name);
            DesktopTheme.link(link);
            link.getModel().setSelected(page == Page.PLAYLIST && name.equals(currentPlaylist));
            link.addActionListener(event -> {
                currentPlaylist = name;
                showPage(Page.PLAYLIST);
                refreshPlaylistLinks();
            });
            row(playlistLinks, link);
        }
        if (pairedPhone != null) addPhonePlaylistLinks();
        playlistLinks.revalidate();
        playlistLinks.repaint();
    }

    /** Exchanges histories with the paired phone, then runs {@code after} on the UI thread. */
    private void syncListening(Runnable after) {
        LanLibrary.Peer peer = pairedPhone;
        if (peer == null) {
            if (after != null) after.run();
            return;
        }
        new SwingWorker<Void, Void>() {
            @Override protected Void doInBackground() throws IOException {
                listening.receive(peer.syncListening(listening.export()));
                return null;
            }

            @Override protected void done() {
                try {
                    get();
                    status.setText("Wrapped synced with your phone.");
                } catch (ExecutionException e) {
                    status.setText("Wrapped sync failed. Update the phone app and keep sharing on.");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                if (after != null) after.run();
            }
        }.execute();
    }

    private void showWrapped() {
        syncListening(this::openWrapped);
    }

    private void openWrapped() {
        int year = java.time.LocalDate.now().getYear();
        Listening.Summary summary = listening.summary(year);
        // The phone library names the artist of songs recorded before artists were saved.
        var artists = new java.util.HashMap<String, String>();
        for (Track track : phone) {
            int split = track.label().indexOf(" · ");
            if (split > 0) {
                artists.put(com.psthetech.swara.lan.ListeningKey.of(WrappedStory.clean(track.title())),
                        track.label().substring(split + 3));
            }
        }
        var pages = WrappedStory.pages(listening.rows(), artists, year, summary.phoneSeconds(), summary.peakHour());
        if (pages.isEmpty()) {
            pages = List.of(new WrappedStory.Page("empty", "Nothing to wrap yet", "",
                    List.of("Play some music and come back.")));
        }
        var dialog = new javax.swing.JDialog(window, "Swara Wrapped " + year, true);
        dialog.setContentPane(new WrappedView(pages));
        dialog.setSize(DesktopTheme.px(460), Math.min(DesktopTheme.px(680), window.getHeight()));
        dialog.setLocationRelativeTo(window);
        dialog.setVisible(true);
    }

    /** Swaps the library for the spinning disc. The player bar below stays the only set of controls. */
    private void setExpanded(boolean value) {
        if (expanded == value) return;
        expanded = value;
        if (value) {
            rootPane.remove(sidebar);
            rootPane.remove(libraryPane);
            rootPane.add(discView, BorderLayout.CENTER);
        } else {
            rootPane.remove(discView);
            rootPane.add(sidebar, BorderLayout.WEST);
            rootPane.add(libraryPane, BorderLayout.CENTER);
        }
        rootPane.revalidate();
        rootPane.repaint();
        expand.setToolTipText(value ? "Back to library" : "Expanded player");
    }

    private void showMiniPlayer() {
        if (mini != null) mini.dispose();
        mini = new MiniPlayer(nowTitle, nowSubtitle, disc, seek,
                new JButton[]{shuffle, previousButton, play, nextButton, repeat, favorite}, 2,
                () -> window.setExtendedState(JFrame.NORMAL));
        mini.open();
        // Hyprland ignores minimise, but Java would then stop redrawing the still visible window.
        if (System.getenv("HYPRLAND_INSTANCE_SIGNATURE") == null) window.setExtendedState(JFrame.ICONIFIED);
    }

    private void bindZoom(JPanel root, String key, int step) {
        String name = "swara-zoom-" + step;
        root.getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key), name);
        root.getActionMap().put(name, new AbstractAction() {
            @Override public void actionPerformed(java.awt.event.ActionEvent event) {
                DesktopTheme.zoom(step);
                DesktopTheme.defaults();
                DesktopTheme.rescale(root);
                tracks.setFixedCellHeight(DesktopTheme.px(62));
                thumbnails.clear();
                adapt(root);
                status.setText("Text size · " + Math.round(DesktopTheme.scale() * 100) + "% (Ctrl 0 resets)");
            }
        });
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
                return new javax.swing.ImageIcon(cropped.getScaledInstance(DesktopTheme.px(47), DesktopTheme.px(46), java.awt.Image.SCALE_SMOOTH));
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
            if (index > 0) {
                menu.add("Move up").addActionListener(ignored -> moveQueuedTrack(track, index, index - 1));
            }
            if (index < queue.size() - 1) {
                menu.add("Move down").addActionListener(ignored -> moveQueuedTrack(track, index, index + 1));
            }
            if (index != queue.current()) {
                menu.add("Remove from queue").addActionListener(ignored -> {
                    if (page != Page.QUEUE || index == queue.current() || !queue.matches(index, track)) return;
                    queue.remove(index);
                    refreshTracks();
                    rememberSession();
                });
            }
        } else {
            menu.add("Play next").addActionListener(ignored -> {
                queue.playNext(track);
                rememberSession();
            });
            menu.add("Add to queue").addActionListener(ignored -> {
                queue.appendIfAbsent(track);
                rememberSession();
            });
        }
        if (!state.playlists().isEmpty()) {
            var into = new javax.swing.JMenu("Add to playlist");
            state.playlists().forEach((name, keys) -> into.add(name).addActionListener(ignored -> {
                if (!keys.contains(track.key())) keys.add(track.key());
                state.save();
            }));
            menu.add(into);
        }
        if (track.remote() != null && pairedPhone != null) {
            String song = track.remote().id;
            var into = new javax.swing.JMenu("Add to phone playlist");
            for (PhonePlaylists.Playlist playlist : phonePlaylists.all()) {
                var item = new javax.swing.JMenuItem();
                item.putClientProperty("html.disable", true);
                item.setText(playlist.name());
                item.addActionListener(ignored -> phonePlaylists.add(playlist.id(), song));
                into.add(item);
            }
            into.add("New playlist…").addActionListener(ignored -> {
                String name = askName("New phone playlist", "");
                if (name != null) phonePlaylists.create(name, song);
            });
            menu.add(into);
            if (page == Page.PHONE_PLAYLIST) {
                menu.add("Remove from this playlist")
                        .addActionListener(ignored -> phonePlaylists.remove(currentPhonePlaylist, song));
            }
        }
        menu.show(tracks, event.getX(), event.getY());
    }

    private void moveQueuedTrack(Track track, int from, int to) {
        if (page != Page.QUEUE || !queue.matches(from, track) || to < 0 || to >= queue.size()) return;
        queue.swap(from, to);
        refreshTracks();
        tracks.setSelectedIndex(to);
        rememberSession();
    }

    private JPanel nowPlaying() {
        JPanel bar = new JPanel(new GridLayout(1, 0, 16, 0));
        bar.setOpaque(false);
        JPanel song = new JPanel(new BorderLayout(12, 0));
        song.setOpaque(false);
        song.add(disc, BorderLayout.WEST);
        disc.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.HAND_CURSOR));
        disc.setToolTipText("Expanded player");
        disc.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent event) { setExpanded(true); }
        });
        JPanel names = new JPanel(new GridLayout(2, 1));
        names.setOpaque(false);
        nowTitle.setMinimumSize(new Dimension(0, 0));
        names.add(nowTitle);
        names.add(nowSubtitle);
        song.add(names, BorderLayout.CENTER);
        favorite.setToolTipText("Toggle favorite");
        Symbols.apply(favorite, text -> text.equals("♥") ? Symbols.LIKED : Symbols.LIKE, 20, false);
        favorite.addActionListener(event -> toggleFavorite());
        JPanel heart = new JPanel(new java.awt.GridBagLayout());
        heart.setOpaque(false);
        heart.add(favorite);
        song.add(heart, BorderLayout.EAST);
        bar.add(song);
        JPanel info = new JPanel();
        info.setOpaque(false);
        info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));
        JPanel progress = new JPanel(new BorderLayout(8, 0));
        progress.setOpaque(false);
        DesktopTheme.slider(seek);
        seek.setEnabled(false);
        seek.getAccessibleContext().setAccessibleName("Seek");
        progress.add(seek, BorderLayout.CENTER);
        progress.add(elapsed, BorderLayout.WEST);
        progress.add(duration, BorderLayout.EAST);
        seek.addChangeListener(event -> {
            if (!updatingSeek && !seek.getValueIsAdjusting() && durationSeconds > 0) {
                command("seek", seek.getValue() * durationSeconds / seek.getMaximum(), "absolute+exact");
            }
        });

        JPanel transport = new JPanel(new DesktopTheme.WrapLayout(FlowLayout.CENTER, 6, 6));
        transport.setOpaque(false);
        JButton previous = previousButton;
        JButton next = nextButton;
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
        play.setToolTipText("Play");
        Symbols.apply(shuffle, text -> Symbols.SHUFFLE, 20, false);
        Symbols.apply(previous, text -> Symbols.PREVIOUS, 28, false);
        Symbols.apply(play, text -> text.equals("▶") ? Symbols.PLAY : Symbols.PAUSE, 26, true);
        Symbols.apply(next, text -> Symbols.NEXT, 28, false);
        Symbols.apply(repeat, text -> text.endsWith("1") ? Symbols.REPEAT_ONE : Symbols.REPEAT, 20, false);
        for (JButton control : List.of(shuffle, previous, play, next, repeat)) transport.add(control);
        info.add(transport);
        info.add(progress);
        bar.add(info);

        JPanel options = new JPanel(new DesktopTheme.WrapLayout(FlowLayout.RIGHT, 2, 2));
        options.setOpaque(false);
        JButton timer = new JButton("Sleep timer");
        JButton equalizer = new JButton("EQ");
        JButton widget = new JButton("Mini player");
        JButton playbackOptions = new JButton("Playback");
        playbackOptions.setToolTipText("Playback speed and audio stats");
        playbackOptions.addActionListener(event -> showPlaybackMenu(playbackOptions));
        widget.addActionListener(event -> showMiniPlayer());
        timer.addActionListener(event -> setSleepTimer());
        equalizer.addActionListener(event -> setEqualizer());
        korokae.setToolTipText("Reduce vocals with Swara’s Korokae model");
        korokae.addActionListener(event -> {
            karaokeEnabled = !karaokeEnabled;
            korokae.getModel().setSelected(karaokeEnabled);
            Track current = playingTrack;
            if (current != null) beginTrack(current, queue.current(), positionSeconds);
        });
        equalizer.setToolTipText("Equalizer");
        output.setToolTipText("Play on this PC or a paired phone");
        timer.setToolTipText("Sleep timer");
        stop.setToolTipText("Stop");
        widget.setToolTipText("Mini player");
        expand.setToolTipText("Expanded player");
        expand.addActionListener(event -> setExpanded(!expanded));
        Symbols.apply(korokae, text -> Symbols.MIC, 18, false);
        Symbols.apply(equalizer, text -> Symbols.EQUALIZER, 18, false);
        Symbols.apply(output, text -> Symbols.SPEAKER, 18, false);
        Symbols.apply(timer, text -> Symbols.TIMER, 18, false);
        Symbols.apply(stop, text -> Symbols.STOP, 18, false);
        Symbols.apply(widget, text -> Symbols.MINI, 18, false);
        Symbols.apply(expand, text -> expanded ? Symbols.COLLAPSE : Symbols.EXPAND, 22, false);
        for (JButton button : List.of(korokae, equalizer, output, timer, stop, widget, playbackOptions, expand)) options.add(button);
        JPanel extras = new JPanel();
        extras.setOpaque(false);
        extras.setLayout(new BoxLayout(extras, BoxLayout.Y_AXIS));
        extras.add(options);
        JPanel volumeRow = new JPanel(new BorderLayout(9, 0));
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
        extras.add(volumeRow);
        output.addActionListener(event -> chooseOutput());
        bar.add(extras);
        return bar;
    }

    private void addNavigation(JPanel panel, String label, Page target) {
        JButton button = new JButton(label);
        DesktopTheme.link(button);
        button.addActionListener(event -> { showPage(target); refreshPlaylistLinks(); });
        navigationButtons.put(target, button);
        row(panel, button);
    }

    private void showPage(Page target) {
        page = target;
        PhonePlaylists.Playlist onPhone = phonePlaylists.get(currentPhonePlaylist);
        pageTitle.setText(target == Page.PLAYLIST ? currentPlaylist
                : target == Page.PHONE_PLAYLIST && onPhone != null ? onPhone.name() : target.title);
        hero.seed(pageTitle.getText());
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
            case SEARCH -> allTracks().stream().filter(track -> Match.matches(track.label(), query)).toList();
            case QUEUE -> queue.snapshot();
            case PLAYLIST -> {
                List<Track> all = allTracks();
                yield state.playlists().getOrDefault(currentPlaylist, List.of()).stream()
                        .flatMap(key -> all.stream().filter(t -> t.key().equals(key)).limit(1)).toList();
            }
            case PHONE_PLAYLIST -> {
                PhonePlaylists.Playlist open = phonePlaylists.get(currentPhonePlaylist);
                yield open == null ? List.<Track>of() : open.songs().stream()
                        .flatMap(id -> phone.stream().filter(t -> t.remote().id.equals(id)).limit(1)).toList();
            }
        };
        Track selected = tracks.getSelectedValue();
        int selectedIndex = tracks.getSelectedIndex();
        sortBy.setVisible(sortable());
        if (sortable()) {
            visible = visible.stream().sorted(SongDetails.comparator(sortOrder(), Track::title, this::detailsOf)).toList();
        }
        library.clear();
        library.addAll(visible);
        if (selected != null && selectedIndex >= 0 && selectedIndex < visible.size()
                && selected.equals(visible.get(selectedIndex))) {
            tracks.setSelectedIndex(selectedIndex);
        } else if (page == Page.QUEUE && queue.current() >= 0) {
            tracks.setSelectedIndex(queue.current());
            tracks.ensureIndexIsVisible(queue.current());
        } else if (selected != null) {
            tracks.setSelectedValue(selected, true);
        }
        pageCaption.setText(switch (page) {
            case HOME -> state.recent().isEmpty() ? "Your music, ready to play" : "Recently played";
            case LIBRARY -> local.size() + " on this PC · " + phone.size() + " from your phone";
            case SEARCH -> visible.size() + (visible.size() == 1 ? " match" : " matches");
            case FAVORITES -> visible.size() + (visible.size() == 1 ? " favorite" : " favorites");
            case PLAYLIST -> visible.size() + (visible.size() == 1 ? " song" : " songs");
            case PHONE_PLAYLIST -> visible.size() + (visible.size() == 1 ? " song" : " songs") + " · on your phone";
            case QUEUE -> vibeEnabled ? "Vibe is on" : visible.size() + (visible.size() == 1 ? " song" : " songs");
        });
        libraryContent.show(libraryView, visible.isEmpty() ? "empty" : "tracks");
        if (visible.isEmpty()) showEmptyLibrary();
        queueButton.setText(page == Page.QUEUE ? "Library" : "Queue");
        updateControls();
    }

    /** Queues and playlists keep their own order, and Home stays newest-played first. */
    private boolean sortable() {
        return page == Page.LIBRARY || page == Page.SEARCH || page == Page.FAVORITES;
    }

    private SongDetails.Order sortOrder() {
        return (SongDetails.Order) sortBy.getSelectedItem();
    }

    private SongDetails detailsOf(Track track) {
        SongDetails known = details.getOrDefault(track.key(), SongDetails.UNKNOWN);
        if (track.remote() == null) return known;
        int split = track.label().indexOf(" · ");
        return new SongDetails(known.added(), known.bytes(), known.durationMs(),
                split < 0 ? "" : track.label().substring(split + 3));
    }

    private void describeLocal(List<Track> found) {
        for (Track track : found) details.put(track.key(), SongDetails.quick(track.path()));
        Thread probe = new Thread(() -> {
            int done = 0;
            for (Track track : found) {
                try {
                    details.put(track.key(), details.get(track.key()).probe(track.path()));
                } catch (InterruptedException e) {
                    return;
                }
                if (++done % 50 == 0 || done == found.size()) SwingUtilities.invokeLater(this::resort);
            }
        }, "swara-song-details");
        probe.setDaemon(true);
        probe.start();
    }

    private void describePhone(LanLibrary.Peer peer, List<Track> found) {
        new SwingWorker<Void, Void>() {
            @Override protected Void doInBackground() throws IOException {
                var all = new org.json.JSONObject(peer.details());
                for (Track track : found) {
                    var item = all.optJSONArray(track.remote().id);
                    if (item != null) {
                        details.put(track.key(), new SongDetails(item.optLong(0), item.optLong(1), item.optLong(2), ""));
                    }
                }
                return null;
            }

            @Override protected void done() {
                try {
                    get();
                    resort();
                } catch (ExecutionException e) {
                    status.setText("Update the phone app to sort its songs by date, size or length.");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    private void resort() {
        if (sortable()) refreshTracks();
    }

    private void showEmptyLibrary() {
        emptyTitle.setText(switch (page) {
            case HOME, LIBRARY -> "Add your music";
            case FAVORITES -> "No favorites yet";
            case SEARCH -> "No matching tracks";
            case QUEUE -> "The queue is empty";
            case PLAYLIST, PHONE_PLAYLIST -> "This playlist is empty";
        });
        String hint = switch (page) {
            case HOME, LIBRARY -> "Open a folder on this PC or browse a paired phone.";
            case FAVORITES -> "Tap the heart on a song to save it here.";
            case SEARCH -> "Try a different title or folder name.";
            case QUEUE -> "Play a song or add it to the queue.";
            case PLAYLIST -> "Right-click a song and choose Add to playlist.";
            case PHONE_PLAYLIST -> "Right-click a phone song and choose Add to phone playlist.";
        };
        emptyHint.setText("<html><div style='text-align:center;width:" + DesktopTheme.px(180) + "px'>" + hint + "</div></html>");
        emptyAction.setText(page == Page.HOME || page == Page.LIBRARY ? "Open music folder" : "Browse library");
        emptyAction.setVisible(page != Page.SEARCH);
    }

    private void updateControls() {
        Track selected = tracks.getSelectedValue();
        play.setEnabled(selected != null || player != null || resumeTrack != null);
        stop.setEnabled(player != null || fetching);
        favorite.setEnabled(selected != null || playingTrack != null);
        Track target = playingTrack != null ? playingTrack : resumeTrack != null ? resumeTrack : selected;
        favorite.setText(target != null && favorites.contains(target.key()) ? "♥" : "♡");
        similar.setEnabled(vibeEnabled || (!analyzing && (playingTrack != null || selected != null)));
        share.setEnabled(server != null || !local.isEmpty());
    }

    private void chooseOutput() {
        Track current = playingTrack;
        if (current == null) current = tracks.getSelectedValue();
        if (current == null) return;
        Track selected = current;
        int occurrence = playingTrack != null ? queue.current()
                : page == Page.QUEUE ? tracks.getSelectedIndex() : queue.indexOf(selected);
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
            else beginTrack(selected, queue.matches(occurrence, selected) ? occurrence : -1, 0);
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
                if (matches.size() == 1) setQueue(all, all.indexOf(matches.get(0)));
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
        boolean on = !favorites.remove(track.key());
        if (on) favorites.add(track.key());
        state.save();
        // The phone owns favorites for its own songs.
        if (track.remote() != null) phonePlaylists.favorite(track.remote().id, on);
        refreshTracks();
        updateControls();
    }

    /** Makes the hearts on phone songs match the phone. */
    private void mirrorFavorites(Set<String> liked) {
        if (!state.favoritesMerged()) {
            // First time only: send over phone songs hearted on this PC before favorites synced.
            for (Track track : phone) {
                if (favorites.contains(track.key()) && !liked.contains(track.remote().id)) {
                    phonePlaylists.favorite(track.remote().id, true);
                }
            }
            state.favoritesMerged(true);
            phonePlaylists.refresh();
            return;
        }
        Set<String> wanted = new java.util.HashSet<>();
        Set<String> known = new java.util.HashSet<>();
        for (Track track : phone) {
            known.add(track.key());
            if (liked.contains(track.remote().id)) wanted.add(track.key());
        }
        boolean changed = favorites.removeIf(key -> known.contains(key) && !wanted.contains(key));
        for (String key : wanted) changed |= favorites.add(key);
        if (!changed) return;
        state.save();
        if (page == Page.FAVORITES) refreshTracks();
        tracks.repaint();
        updateControls();
    }

    private void playlists() {
        List<Object> choices = new ArrayList<>(state.playlists().keySet());
        choices.add(PlaylistAction.CREATE);
        choices.add(PlaylistAction.IMPORT);
        Object picked = JOptionPane.showInputDialog(window, "Choose a playlist.", "Playlists",
                JOptionPane.PLAIN_MESSAGE, null, choices.toArray(), choices.get(0));
        if (picked == null) return;
        if (picked == PlaylistAction.IMPORT) {
            importPlaylist();
            return;
        }
        String choice = picked.toString();
        if (picked == PlaylistAction.CREATE) {
            String name = JOptionPane.showInputDialog(window, "Playlist name");
            if (name == null || name.isBlank() || state.playlists().containsKey(name.trim())) return;
            choice = name.trim();
            state.playlists().put(choice, new ArrayList<>());
            state.save();
        }
        List<String> playlist = state.playlists().get(choice);
        List<Track> tracksInPlaylist = new ArrayList<>();
        List<Track> all = allTracks();
        for (String key : playlist) all.stream().filter(track -> track.key().equals(key)).findFirst().ifPresent(tracksInPlaylist::add);
        String[] actions = {"Play playlist", "Add selected song", "Remove selected song", "Delete playlist", "Export CSV"};
        int action = JOptionPane.showOptionDialog(window, tracksInPlaylist.size() + " available songs", choice,
                JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, actions, actions[0]);
        Track selected = tracks.getSelectedValue();
        if (action == 0 && !tracksInPlaylist.isEmpty()) {
            setQueue(tracksInPlaylist, 0);
        } else if (action == 1 && selected != null && !playlist.contains(selected.key())) {
            playlist.add(selected.key());
        } else if (action == 2 && selected != null) {
            playlist.remove(selected.key());
        } else if (action == 3 && JOptionPane.showConfirmDialog(window, "Delete “" + choice + "”?",
                "Playlists", JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION) {
            state.playlists().remove(choice);
        } else if (action == 4) {
            List<PlaylistImporter.Entry> entries = tracksInPlaylist.stream().map(track -> {
                SongDetails metadata = detailsOf(track);
                return new PlaylistImporter.Entry(metadata.title().isBlank() ? track.title() : metadata.title(),
                        metadata.artist(), metadata.album(), "", metadata.durationMs());
            }).toList();
            PlaylistFiles.exportCsv(window, choice, entries);
            return;
        }
        state.save();
        if (page == Page.PLAYLIST && !state.playlists().containsKey(currentPlaylist)) showPage(Page.LIBRARY);
        refreshPlaylistLinks();
        refreshTracks();
    }

    private void importPlaylist() {
        List<Track> source = List.copyOf(local);
        if (source.isEmpty()) {
            JOptionPane.showMessageDialog(window, "Open a music folder before importing a playlist.");
            return;
        }
        List<PlaylistImporter.Track> indexed = new ArrayList<>(source.size());
        for (Track track : source) {
            SongDetails metadata = detailsOf(track);
            indexed.add(new PlaylistImporter.Track(indexed.size(),
                    metadata.title().isBlank() ? track.title() : metadata.title(), metadata.artist(),
                    metadata.album(), metadata.durationMs(), List.of(track.path().toString(), track.label())));
        }
        PlaylistFiles.importPlaylist(window, indexed, (name, ids) -> {
            String availableName = name;
            for (int suffix = 2; state.playlists().containsKey(availableName); suffix++) {
                availableName = name + " (" + suffix + ")";
            }
            List<String> keys = new ArrayList<>(ids.size());
            for (long id : ids) keys.add(source.get((int) id).key());
            if (!state.addImportedPlaylist(availableName, keys)) {
                JOptionPane.showMessageDialog(window, "Could not save the imported playlist.",
                        "Playlist import", JOptionPane.ERROR_MESSAGE);
                return;
            }
            currentPlaylist = availableName;
            showPage(Page.PLAYLIST);
            refreshPlaylistLinks();
            status.setText("Imported " + keys.size() + " songs into “" + availableName + "”.");
        });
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
                    describeLocal(found);
                    state.folder(folder);
                    showPage(Page.LIBRARY);
                    restoreSession();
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
            queue.replace(List.of(track), 0);
            beginQueuedTrack(0, positionMs / 1000.0);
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

    private static final Path PAIRING = Path.of(System.getProperty("user.home"), ".swara", "phone.key");

    /** Tries the remembered phone first, then looks for it elsewhere on the same network. */
    private void connectToPhone() {
        if (!Files.isRegularFile(PAIRING)) {
            pairWithCode();
            return;
        }
        connect.setEnabled(false);
        status.setText("Looking for your phone…");
        new SwingWorker<LanLibrary.Peer, Void>() {
            private List<Track> found;

            @Override protected LanLibrary.Peer doInBackground() throws Exception {
                String saved = Files.readString(PAIRING);
                LanLibrary.Peer peer = LanLibrary.Peer.restore(saved, null);
                List<LanLibrary.Track> listed;
                try {
                    try {
                        listed = peer.list();
                    } catch (IOException asleep) {
                        // The first request often only wakes the phone.
                        listed = peer.list();
                    }
                    if (listed.isEmpty()) throw new IOException("No answer.");
                } catch (IOException moved) {
                    peer = Discovery.find(saved);
                    listed = peer.list();
                }
                LanLibrary.Peer connected = peer;
                found = listed.stream().map(t -> new Track(t.title, null, connected, t)).toList();
                return connected;
            }

            @Override protected void done() {
                connect.setEnabled(true);
                try {
                    paired(get(), found);
                } catch (ExecutionException e) {
                    status.setText("Phone not found.");
                    if (JOptionPane.showConfirmDialog(window,
                            "Start sharing on your phone. Pair with a new code instead?", "Phone not found",
                            JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) pairWithCode();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        }.execute();
    }

    private void paired(LanLibrary.Peer peer, List<Track> found) {
        phone = found;
        pairedPhone = peer;
        describePhone(peer, found);
        thumbnails.keySet().removeIf(key -> key.startsWith("phone:"));
        showPage(Page.LIBRARY);
        status.setText("Phone connected.");
        try {
            Files.createDirectories(PAIRING.getParent());
            Files.deleteIfExists(PAIRING);
            try {
                Files.createFile(PAIRING, java.nio.file.attribute.PosixFilePermissions.asFileAttribute(
                        java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")));
            } catch (UnsupportedOperationException windows) {
                Files.createFile(PAIRING);
            }
            Files.writeString(PAIRING, peer.save());
        } catch (IOException e) {
            status.setText("Phone connected, but the pairing could not be saved.");
        }
        phonePanel.start();
        phonePlaylists.favorites = this::mirrorFavorites;
        phonePlaylists.start();
        phonePolling.start();
        restoreSession();
        refreshPlaylistLinks();
        syncListening(null);
    }

    private void pairWithCode() {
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
                    paired(peer, get());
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
                    queue.replace(List.of(playing == null ? seed : playing), 0);
                    for (Track match : matches) queue.appendIfAbsent(match);
                    if (playing == null) beginQueuedTrack(0, 0);
                    else rememberSession();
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

    private MediaKeys.Player mediaPlayer() {
        return new MediaKeys.Player() {
            @Override public MediaKeys.Now now() {
                Track current = playingTrack != null ? playingTrack : resumeTrack;
                // The play button's symbol is what the window shows, so the panel follows it.
                String state = player != null ? play.getText().equals("▶") ? "Paused" : "Playing"
                        : current == null ? "Stopped" : "Paused";
                return new MediaKeys.Now(state, current == null ? "" : nowTitle.getText(), playingArtist,
                        playingAlbum, player == null ? 0 : (long) (durationSeconds * 1e6));
            }
            @Override public long positionMicros() { return player == null ? 0 : (long) (positionSeconds * 1e6); }
            @Override public void playPause() { playOrPause(); }
            @Override public void play() { if (player == null || play.getText().equals("▶")) playOrPause(); }
            @Override public void pause() { if (player != null && !play.getText().equals("▶")) playOrPause(); }
            @Override public void next() { moveQueue(1, false); }
            @Override public void previous() { moveQueue(-1, false); }
            @Override public void raise() { window.setVisible(true); window.toFront(); }
        };
    }

    private void rememberSession() {
        // Do not overwrite the saved queue while part of it is still waiting to be restored.
        if (restorePending && playingTrack == null) return;
        Track current = playingTrack != null ? playingTrack : resumeTrack;
        if (current == null || queue.isEmpty()) return;
        double at = playingTrack != null ? positionSeconds : resumeSeconds;
        var saved = new org.json.JSONObject()
                .put("queue", new org.json.JSONArray(queue.snapshot().stream().map(Track::key).toList()))
                .put("current", current.key())
                .put("currentIndex", queue.current())
                // Whole steps of five seconds, so the file is not rewritten twice a second.
                .put("seconds", (long) (at / 5) * 5)
                .put("shuffle", shuffled)
                .put("repeat", repeatMode);
        String text = saved.toString();
        if (text.equals(rememberedSession)) return;
        if (state.session(saved)) rememberedSession = text;
    }

    private void restoreSession() {
        var saved = state.session();
        if (!restorePending || saved == null || player != null || fetching) return;
        var available = new java.util.HashMap<String, Track>();
        for (Track track : allTracks()) available.putIfAbsent(track.key(), track);
        var keys = saved.optJSONArray("queue");
        String currentKey = saved.optString("current");
        Track current = available.get(currentKey);
        if (current == null || keys == null) return;
        List<String> savedKeys = new ArrayList<>(keys.length());
        for (int i = 0; i < keys.length(); i++) savedKeys.add(keys.optString(i));
        queue.restore(savedKeys, available, currentKey, saved.optInt("currentIndex", -1));
        restorePending = queue.size() < keys.length();
        shuffled = saved.optBoolean("shuffle");
        shuffle.getModel().setSelected(shuffled);
        repeatMode = Math.floorMod(saved.optInt("repeat"), 3);
        repeat.getModel().setSelected(repeatMode != 0);
        repeat.setText(repeatMode == 1 ? "↻ 1" : "↻");
        resumeTrack = current;
        resumeSeconds = saved.optDouble("seconds", 0);
        nowTitle.setText(current.title());
        nowSubtitle.setText(current.subtitle());
        if (page == Page.QUEUE) {
            refreshTracks();
            tracks.setSelectedIndex(queue.current());
        } else {
            tracks.setSelectedValue(current, true);
        }
        disc.show(current.key(), null);
        status.setText("Press play to continue where you left off.");
        updateControls();
    }

    private void playOrPause() {
        if (player != null) {
            command("cycle", "pause");
        } else if (resumeTrack != null && (tracks.getSelectedValue() == null
                || (page == Page.QUEUE ? tracks.getSelectedIndex() == queue.current()
                : resumeTrack.equals(tracks.getSelectedValue())))) {
            beginTrack(resumeTrack, queue.current(), resumeSeconds);
        } else {
            playSelected();
        }
    }

    private void playSelected() {
        int index = tracks.getSelectedIndex();
        if (index < 0) return;
        if (page == Page.QUEUE) {
            beginQueuedTrack(index, 0);
            return;
        }
        setQueue(java.util.Collections.list(library.elements()), index);
    }

    private void setQueue(List<Track> tracksToPlay, int first) {
        queue.replace(tracksToPlay, first);
        if (shuffled) queue.shuffle();
        beginQueuedTrack(queue.current(), 0);
    }

    private void toggleShuffle() {
        shuffled = !shuffled;
        shuffle.getModel().setSelected(shuffled);
        if (shuffled) queue.shuffle();
        if (page == Page.QUEUE) {
            refreshTracks();
            if (queue.current() >= 0) tracks.setSelectedIndex(queue.current());
        }
        rememberSession();
        status.setText(shuffled ? "Shuffle on." : "Shuffle off.");
    }

    private void moveQueue(int step, boolean automatic) {
        beginQueuedTrack(queue.next(step, automatic, repeatMode), 0);
    }

    private void beginQueuedTrack(int index, double startSeconds) {
        if (index >= 0 && index < queue.size()) beginTrack(queue.get(index), index, startSeconds);
    }

    private void beginTrack(Track track, int index, double startSeconds) {
        stopPlayback();
        queue.select(index);
        resumeTrack = null;
        restorePending = false;
        positionSeconds = startSeconds;
        playingTrack = track;
        playingArtist = "";
        playingAlbum = "";
        nowTitle.setText(track.title());
        nowSubtitle.setText(track.subtitle());
        if (page == Page.QUEUE) refreshTracks();
        followPlaying();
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

    /** Keeps the list pointing at whatever is playing, however the song was started. */
    private void followPlaying() {
        if (page == Page.QUEUE) {
            tracks.setSelectedIndex(queue.current());
            if (queue.current() >= 0) tracks.ensureIndexIsVisible(queue.current());
        } else if (!playingTrack.equals(tracks.getSelectedValue())) {
            tracks.setSelectedValue(playingTrack, true);
        }
        tracks.repaint();
        updateControls();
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
            MpvSession session = new MpvSession(input, volume.getValue(), equalizerFilter(), startSeconds, state.speed());
            player = session;
            state.played(track.key());
            if (page == Page.HOME) refreshTracks();
            play.setText("Ⅱ");
            play.setToolTipText("Pause");
            status.setText("Playing " + track.title());
            disc.show(track.key(), null);
            loadArtwork(track, session, stream);
            session.process.onExit().thenRun(() -> {
                if (temporary) deleteTrack(path);
                if (stream != null) stream.close();
                SwingUtilities.invokeLater(() -> {
                    if (player != session) return;
                    player = null;
                    pendingSpeed = null;
                    if (activeStream == stream) activeStream = null;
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
                        status.setText("Could not play " + track.title() + " · details in " + MpvSession.LOG);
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
                try { disc.show(track.key(), get()); } catch (ExecutionException ignored) {
                } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
        }.execute();
    }

    private void showPlaybackMenu(JButton button) {
        var menu = new javax.swing.JPopupMenu();
        var speedMenu = new javax.swing.JMenu("Playback speed (" + formatSpeed(state.speed()) + ")");
        var choices = new javax.swing.ButtonGroup();
        for (double speed : new double[] {0.5, 0.75, 1, 1.25, 1.5, 1.75, 2}) {
            var item = new javax.swing.JRadioButtonMenuItem(formatSpeed(speed), speed == state.speed());
            item.addActionListener(event -> setPlaybackSpeed(speed));
            choices.add(item);
            speedMenu.add(item);
        }
        menu.add(speedMenu);
        var stats = menu.add("Stats for nerds");
        stats.setEnabled(!readingAudioStats);
        stats.addActionListener(event -> showAudioStats());
        menu.show(button, 0, button.getHeight());
    }

    private void setPlaybackSpeed(double speed) {
        boolean saved = state.speed(speed);
        if (player != null) {
            pendingSpeed = speed;
            pollPlayer();
        }
        status.setText(saved ? "Playback speed " + formatSpeed(speed)
                : "Playback speed changed. Could not save the preference.");
    }

    private static String formatSpeed(double speed) {
        var formatter = java.text.NumberFormat.getNumberInstance();
        formatter.setMaximumFractionDigits(2);
        return formatter.format(speed) + "×";
    }

    private void showAudioStats() {
        MpvSession session = player;
        if (session == null) {
            JOptionPane.showMessageDialog(window, "Start playback on this PC to see audio stats.",
                    "Stats for nerds", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (readingAudioStats) return;
        readingAudioStats = true;
        boolean processed = karaokeEnabled;
        new SwingWorker<String, Void>() {
            @Override protected String doInBackground() throws IOException {
                return MpvAudioStats.read(session, processed);
            }

            @Override protected void done() {
                readingAudioStats = false;
                if (!window.isDisplayable()) return;
                if (player != session) {
                    JOptionPane.showMessageDialog(window, "Playback changed. Reopen Stats for nerds for the current track.",
                            "Stats for nerds", JOptionPane.INFORMATION_MESSAGE);
                    return;
                }
                try {
                    var details = new javax.swing.JTextArea(get());
                    details.setOpaque(false);
                    details.setEditable(false);
                    JOptionPane.showMessageDialog(window, details, "Stats for nerds", JOptionPane.PLAIN_MESSAGE);
                } catch (ExecutionException ignored) {
                    JOptionPane.showMessageDialog(window, "Audio stats are currently unavailable.",
                            "Stats for nerds", JOptionPane.INFORMATION_MESSAGE);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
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
        Double speed = pendingSpeed;
        playerIo.execute(() -> {
            try {
                if (speed != null) {
                    session.setSpeed(speed);
                    SwingUtilities.invokeLater(() -> {
                        if (player == session && speed.equals(pendingSpeed)) pendingSpeed = null;
                    });
                }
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
                        playingArtist = artist;
                        playingAlbum = album;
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
        long tick = System.nanoTime();
        double advanced = current - positionSeconds;
        if (!paused && playingTrack != null && listenedAt != 0 && advanced > 0 && advanced < 3) {
            double heard = Math.min(advanced, (tick - listenedAt) / 1e9);
            if (!playingTrack.equals(countedTrack)) {
                countedTrack = playingTrack;
                countedSeconds = 0;
            }
            // A play counts once, after 30 seconds of listening.
            boolean newPlay = countedSeconds < 30 && countedSeconds + heard >= 30;
            countedSeconds += heard;
            listening.add(playingTrack.title(), playingArtist, playingAlbum, heard, newPlay);
        }
        listenedAt = paused ? 0 : tick;
        positionSeconds = current;
        durationSeconds = total instanceof Number n ? n.doubleValue() : 0;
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
        pendingSpeed = null;
        if (current != null) current.stop();
        if (activeStream != null) {
            activeStream.close();
            activeStream = null;
        }
        playingTrack = null;
        if (resumeTrack == null) queue.select(-1);
        tracks.repaint();
        disc.show("Swara", null);
        updateProgress(null, null, true);
        nowTitle.setText("Nothing playing");
        nowSubtitle.setText("Select a song to play");
        status.setText("Playback stopped.");
        updateControls();
    }

    /** Keeps the queue cursor attached to an occurrence while its position changes. */
    static final class PlaybackQueue<T> {
        private final List<T> entries = new ArrayList<>();
        private int current = -1;

        int current() { return current; }
        int size() { return entries.size(); }
        boolean isEmpty() { return entries.isEmpty(); }
        T get(int index) { return entries.get(index); }
        int indexOf(T track) { return entries.indexOf(track); }
        List<T> snapshot() { return List.copyOf(entries); }

        boolean matches(int index, T track) {
            return index >= 0 && index < entries.size() && entries.get(index).equals(track);
        }

        void select(int index) {
            current = index >= 0 && index < entries.size() ? index : -1;
        }

        void replace(List<T> replacement, int selected) {
            entries.clear();
            entries.addAll(replacement);
            select(selected);
        }

        void restore(List<String> keys, java.util.Map<String, T> available, String selectedKey, int selectedIndex) {
            entries.clear();
            current = -1;
            int firstMatch = -1;
            for (int i = 0; i < keys.size(); i++) {
                String key = keys.get(i);
                T track = available.get(key);
                if (track == null) continue;
                if (key.equals(selectedKey)) {
                    if (firstMatch < 0) firstMatch = entries.size();
                    if (i == selectedIndex) current = entries.size();
                }
                entries.add(track);
            }
            if (current < 0) current = firstMatch;
        }

        void swap(int from, int to) {
            java.util.Collections.swap(entries, from, to);
            if (current == from) current = to;
            else if (current == to) current = from;
        }

        void remove(int index) {
            entries.remove(index);
            if (index == current) current = -1;
            else if (index < current) current--;
        }

        void playNext(T track) {
            int existing = -1;
            for (int i = 0; i < entries.size(); i++) {
                if (i != current && entries.get(i).equals(track)) {
                    existing = i;
                    break;
                }
            }
            if (existing >= 0) remove(existing);
            else if (matches(current, track)) return;
            entries.add(current + 1, track);
        }

        void appendIfAbsent(T track) {
            if (!entries.contains(track)) entries.add(track);
        }

        void shuffle() {
            T selected = current >= 0 ? entries.remove(current) : null;
            java.util.Collections.shuffle(entries);
            if (selected != null) {
                entries.add(0, selected);
                current = 0;
            }
        }

        int next(int step, boolean automatic, int repeatMode) {
            if (entries.isEmpty()) return -1;
            if (automatic && repeatMode == 1 && current >= 0) return current;
            int next = current >= 0 ? current + step : step > 0 ? 0 : -1;
            if (next >= 0 && next < entries.size()) return next;
            return repeatMode == 2 ? Math.floorMod(next, entries.size()) : -1;
        }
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
