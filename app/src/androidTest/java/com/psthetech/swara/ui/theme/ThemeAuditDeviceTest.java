package com.psthetech.swara.ui.theme;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.graphics.ColorUtils;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.navigation.fragment.NavHostFragment;
import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;

import com.psthetech.swara.R;
import com.psthetech.swara.data.preference.PlayerSkinPreferences;
import com.psthetech.swara.data.preference.ThemePreferences;
import com.psthetech.swara.domain.model.ColorTheme;
import com.psthetech.swara.domain.model.MorphismStyle;
import com.psthetech.swara.domain.model.ThemeMode;
import com.psthetech.swara.ui.MainActivity;
import com.psthetech.swara.ui.lyrics.LyricsDialogFragment;
import com.psthetech.swara.ui.nowplaying.AudioOutputBottomSheet;
import com.psthetech.swara.ui.nowplaying.EqualizerBottomSheet;
import com.psthetech.swara.ui.nowplaying.PlaybackControlsDialog;
import com.psthetech.swara.ui.nowplaying.PlaybackStatsDialog;
import com.psthetech.swara.ui.nowplaying.SleepTimerDialog;
import com.psthetech.swara.ui.nowplaying.VolumeBottomSheet;
import com.psthetech.swara.ui.settings.HttpsAudioDialog;
import com.psthetech.swara.ui.settings.ListenBrainzDialog;

import org.junit.Test;

public class ThemeAuditDeviceTest {
    @Test
    public void everyPaletteHasReadableAccentAndButtonText() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        for (ColorTheme palette : ColorTheme.values()) {
            for (boolean dark : new boolean[]{false, true}) {
                DesignTokens tokens = new DesignTokens(context, palette, MorphismStyle.LIQUID_GLASS, dark);
                String description = palette.name() + (dark ? " dark" : " light");
                int surface = dark ? tokens.getSurfaceElevatedColor() : tokens.getSurfaceVariantColor();
                assertTrue(description, ColorUtils.calculateContrast(tokens.getReadableAccentColor(), surface) >= 4.5);
                assertTrue(description, ColorUtils.calculateContrast(tokens.getOnAccentColor(), tokens.getAccentColor()) >= 4.5);
            }
        }
    }

    @Test
    public void allNavigationDestinationsInflateInLightAndDark() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        ThemePreferences preferences = new ThemePreferences(context);
        ColorTheme originalPalette = preferences.getColorTheme();
        ThemeMode originalMode = preferences.getThemeMode();
        boolean originalSkin = PlayerSkinPreferences.deckEnabled(context);
        try {
            smokeTestPages(context, ThemeMode.LIGHT, ColorTheme.CHAMPAGNE, false);
            smokeTestPages(context, ThemeMode.DARK, ColorTheme.MIDNIGHT, true);
        } finally {
            PlayerSkinPreferences.setDeckEnabled(context, originalSkin);
            setTheme(context, originalMode, originalPalette);
        }
    }

    private static void setTheme(Context context, ThemeMode mode, ColorTheme palette) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            MorphismThemeManager themes = MorphismThemeManager.getInstance();
            themes.init(context);
            themes.setThemeMode(context, mode);
            themes.setColorTheme(context, palette);
        });
    }

    private static void smokeTestPages(Context context, ThemeMode mode, ColorTheme palette, boolean deck) {
        PlayerSkinPreferences.setDeckEnabled(context, deck);
        setTheme(context, mode, palette);
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.recreate();
            int[] destinations = {R.id.homeFragment, R.id.libraryFragment, R.id.albumDetailFragment,
                    R.id.artistDetailFragment, R.id.searchFragment, R.id.favoritesFragment,
                    R.id.playlistsFragment, R.id.playlistImportFragment, R.id.playlistDetailFragment,
                    R.id.settingsFragment, R.id.statsFragment, R.id.nowPlayingFragment, R.id.queueFragment};
            for (int destination : destinations) {
                scenario.onActivity(activity -> {
                    NavHostFragment host = (NavHostFragment) activity.getSupportFragmentManager()
                            .findFragmentById(R.id.nav_host_fragment);
                    assertNotNull(host);
                    assertTrue("Navigation host must be running", !host.getChildFragmentManager().isStateSaved());
                    int current = host.getNavController().getCurrentDestination().getId();
                    if (current != destination) {
                        Bundle arguments = null;
                        if (destination == R.id.albumDetailFragment || destination == R.id.artistDetailFragment
                                || destination == R.id.playlistDetailFragment) {
                            arguments = new Bundle();
                        }
                        if (destination == R.id.albumDetailFragment) {
                            arguments.putLong("albumId", Long.MAX_VALUE);
                            arguments.putString("albumTitle", "Theme audit album");
                        } else if (destination == R.id.artistDetailFragment) {
                            arguments.putString("artistName", "Theme audit artist");
                        } else if (destination == R.id.playlistDetailFragment) {
                            arguments.putLong("playlistId", Long.MAX_VALUE);
                            arguments.putString("playlistName", "Theme audit playlist");
                        }
                        host.getNavController().popBackStack(R.id.homeFragment, false);
                        host.getNavController().navigate(destination, arguments);
                    }
                    assertEquals("Navigate to " + activity.getResources().getResourceEntryName(destination),
                            destination, host.getNavController().getCurrentDestination().getId());
                });
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                scenario.onActivity(activity -> {
                    NavHostFragment host = (NavHostFragment) activity.getSupportFragmentManager()
                            .findFragmentById(R.id.nav_host_fragment);
                    assertNotNull(host);
                    assertEquals("Stay on " + activity.getResources().getResourceEntryName(destination),
                            destination, host.getNavController().getCurrentDestination().getId());
                    FragmentManager child = host.getChildFragmentManager();
                    Fragment page = child.getPrimaryNavigationFragment();
                    if (destination == R.id.queueFragment || destination == R.id.nowPlayingFragment) {
                        for (Fragment candidate : child.getFragments()) {
                            if (candidate instanceof DialogFragment && candidate.isVisible()) page = candidate;
                        }
                    }
                    assertNotNull(activity.getResources().getResourceEntryName(destination), page);
                    assertNotNull(page.getView());
                    assertEquals(View.VISIBLE, page.getView().getVisibility());
                    if (destination == R.id.nowPlayingFragment) {
                        assertEquals(deck, page.getView().findViewById(R.id.deckReel) != null);
                    }
                });
                if (destination == R.id.libraryFragment) {
                    for (int tab = 0; tab < 3; tab++) {
                        int index = tab;
                        scenario.onActivity(activity -> {
                            androidx.viewpager2.widget.ViewPager2 pager = activity.findViewById(R.id.viewPager);
                            assertNotNull(pager);
                            pager.setCurrentItem(index, false);
                            assertEquals(index, pager.getCurrentItem());
                        });
                        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                    }
                }
            }
            scenario.onActivity(activity -> {
                FragmentManager fm = activity.getSupportFragmentManager();
                LyricsDialogFragment.show(fm);
                fm.executePendingTransactions();
                DialogFragment lyrics = null;
                for (Fragment candidate : fm.getFragments()) {
                    if (candidate instanceof LyricsDialogFragment) lyrics = (DialogFragment) candidate;
                }
                assertNotNull(lyrics);
                assertNotNull(lyrics.getView());
                lyrics.dismissNow();
                for (DialogFragment sheet : new DialogFragment[]{
                        PlaybackControlsDialog.newInstance(), PlaybackStatsDialog.newInstance(),
                        SleepTimerDialog.newInstance(), EqualizerBottomSheet.newInstance(),
                        VolumeBottomSheet.newInstance(), AudioOutputBottomSheet.newInstance(),
                        new HttpsAudioDialog(), new ListenBrainzDialog()}) {
                    sheet.showNow(fm, sheet.getClass().getSimpleName());
                    assertNotNull(sheet.getClass().getSimpleName(), sheet.getView());
                    sheet.dismissNow();
                }
            });
            AlertDialog[] dialog = new AlertDialog[1];
            scenario.onActivity(activity -> dialog[0] = MorphismThemeManager.createDialogBuilder(activity)
                    .setTitle("Theme audit").setMessage("Dialog colors").setPositiveButton("Done", null).show());
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(activity -> {
                DesignTokens tokens = MorphismThemeManager.getInstance().getCurrentTokens();
                assertNotNull(tokens);
                TextView message = dialog[0].findViewById(android.R.id.message);
                assertNotNull(message);
                assertEquals(tokens.getTextSecondaryColor(), message.getCurrentTextColor());
                assertEquals(tokens.getReadableAccentColor(), dialog[0].getButton(AlertDialog.BUTTON_POSITIVE)
                        .getCurrentTextColor());
                dialog[0].dismiss();
            });
        }
    }
}
