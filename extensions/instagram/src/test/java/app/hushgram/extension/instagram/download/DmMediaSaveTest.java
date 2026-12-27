/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 *
 * These tests started as jizzy002's, from PR #1040:
 * https://github.com/SysAdminDoc/HushGram/pull/1040
 */
package app.hushgram.extension.instagram.download;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import app.hushgram.extension.instagram.direct.KeepInChat;
import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.PatchFamily;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.SettingsContextRule;
import app.hushgram.extension.shared.diagnostics.HookStatus;
import app.hushgram.extension.shared.settings.BaseSettings;
import app.hushgram.extension.shared.settings.BooleanSetting;
import app.hushgram.extension.shared.settings.HushgramPause;
import app.hushgram.extension.shared.settings.PauseForTests;

/** Save chat photos and videos: its switch, plain photos and videos, keep in chat, replayable, and view-once media. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class DmMediaSaveTest {
    @Rule public final SettingsContextRule settings = new SettingsContextRule();
    private final Object message = new Object();
    private final Object visual = new Object();
    private final FakeNative reads = new FakeNative();

    @Before public void enable() {
        RuntimeEnvironment.getApplication().getApplicationInfo().targetSdkVersion = 30;
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        BaseSettings.SAFE_MODE.save(false);
        Settings.SAVE_DM_MEDIA.save(true);
        HookStatus.clear();
    }

    @After public void restore() {
        Settings.SAVE_DM_MEDIA.resetToDefault();
        Settings.KEEP_IN_CHAT.resetToDefault();
        Settings.DOWNLOAD_VOICE_MESSAGES.resetToDefault();
        Settings.CHAT_PHOTO_SAVE_TREE.resetToDefault();
        Settings.CHAT_VIDEO_SAVE_TREE.resetToDefault();
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        HookStatus.clear();
    }

    /** Like every HushGram switch, it starts off: a plain chat photo gets no Save until it's turned on. */
    @Test public void startsOff() {
        Settings.SAVE_DM_MEDIA.resetToDefault();
        assertEquals(Boolean.FALSE, Settings.SAVE_DM_MEDIA.defaultValue);
        assertFalse(Settings.SAVE_DM_MEDIA.get());
        reads.plainMedia = true;
        assertFalse(DmMediaSave.offer(false, message, reads));
    }

    /**
     * When Save chat photos and videos is on, view-once and replayable media get Save under any
     * combination of Keep in chat and voice settings, including kept media and copies. When it is
     * off, HushGram never offers Save for them.
     */
    @Test public void viewOnceAndReplayableMediaGetSaveOnlyWhenSwitchIsOn() {
        List<String> wrong = new ArrayList<>();
        for (List<String> on : everySwitchCombination()) {
            boolean expectOffer = Settings.SAVE_DM_MEDIA.get();
            for (String mode : EPHEMERAL) {
                for (boolean plainToo : new boolean[] {false, true}) {
                    Object media = new Object();
                    KeepInChat.viewMode(mode, media);
                    for (Object seen : new Object[] {media, new Object()}) {
                        reads.plainMedia = plainToo;
                        reads.visual = seen;
                        if (menuOffers(false) != expectOffer) {
                            wrong.add(mode + (seen == media ? "" : " copy") + (plainToo ? " with a plain photo" : "") + " " + on);
                        }
                    }
                }
            }
        }
        assertEquals(Collections.emptyList(), wrong);
    }

    /**
     * When Save chat photos and videos is off, Instagram's own Save stays off media Keep in chat
     * kept. When it is on, Save is offered for that media too.
     */
    @Test public void keptMediaFollowsSaveDmMediaSwitch() {
        List<String> wrong = new ArrayList<>();
        for (List<String> on : everySwitchCombination()) {
            if (!Settings.KEEP_IN_CHAT.get()) continue;
            boolean expectOffer = Settings.SAVE_DM_MEDIA.get();
            for (String mode : EPHEMERAL) {
                Object media = new Object();
                assertEquals("permanent", KeepInChat.viewMode(mode, media));
                reads.visual = media;
                if (menuOffers(true) != expectOffer) wrong.add(mode + " " + on);
            }
        }
        assertEquals(Collections.emptyList(), wrong);
    }

    /** Plain and visual media both get Save when the switch is on, and Instagram's own yes still stands. */
    @Test public void plainPhotosAndVideosStillGetSave() {
        reads.plainMedia = true;
        assertTrue(menuOffers(false));
        reads.plainMedia = false;
        reads.visual = visual;
        assertTrue("Instagram's own yes for media Keep in chat never touched", menuOffers(true));
        assertTrue("visual media gets Save when the switch is on", menuOffers(false));
    }

    private static final String[] EPHEMERAL = {"once", "replayable"};

    /** Whether the long-press menu ends up with Save, given Instagram's own answer for the message. */
    private boolean menuOffers(boolean instagramSays) {
        return DirectSaveMenu.offer(instagramSays, message, m -> KeepInChat.keptMedia(reads.visual),
                m -> VoiceMessage.offer(false, m, NO_VOICE), m -> DmMediaSave.offer(false, m, reads));
    }

    private static final VoiceMessage.Native NO_VOICE = new VoiceMessage.Native() {
        @Override public String audio(Object message) { return null; }
        @Override public String viewMode(Object message) { return null; }
    };

    /** Every switch that bears on a chat message's Save: the patch's own, Keep in chat and Download voice messages. */
    private static List<BooleanSetting> chatSaveSwitches() {
        List<BooleanSetting> switches = new ArrayList<>(PatchFamily.DM_MEDIA.switches);
        switches.add(Settings.KEEP_IN_CHAT);
        switches.add(Settings.DOWNLOAD_VOICE_MESSAGES);
        return switches;
    }

    /** Each combination of {@link #chatSaveSwitches}, as the keys it turns on; the switches are set as each one is read. */
    private static Iterable<List<String>> everySwitchCombination() {
        List<BooleanSetting> switches = chatSaveSwitches();
        List<List<String>> combinations = new ArrayList<>();
        for (int combination = 0; combination < 1 << switches.size(); combination++) {
            List<String> on = new ArrayList<>();
            for (int i = 0; i < switches.size(); i++) if ((combination & 1 << i) != 0) on.add(switches.get(i).key);
            combinations.add(on);
        }
        return () -> new java.util.Iterator<List<String>>() {
            private int next;

            @Override public boolean hasNext() { return next < combinations.size(); }

            @Override public List<String> next() {
                List<String> on = combinations.get(next++);
                for (BooleanSetting setting : switches) setting.save(on.contains(setting.key));
                return on;
            }
        };
    }

    @Test public void instagramsYesStandsWithoutReadingMessage() {
        Settings.SAVE_DM_MEDIA.save(false);
        assertTrue(DmMediaSave.offer(true, message, reads));
        assertTrue(DmMediaSave.offer(1, message));
        assertEquals(0, reads.calls);
    }

    @Test public void offPausedOrUnreadyKeepsInstagramsNo() {
        Settings.SAVE_DM_MEDIA.save(false);
        assertFalse(DmMediaSave.offer(false, message, reads));

        Settings.SAVE_DM_MEDIA.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse(DmMediaSave.offer(false, message, reads));

        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        SettingsContextRule.withoutContext(() -> assertFalse(DmMediaSave.offer(false, message, reads)));
        assertEquals(0, reads.calls);
    }

    @Test public void plainChatPhotoOrVideoGetsSave() {
        reads.plainMedia = true;
        assertTrue(DmMediaSave.offer(false, message, reads));
        assertTrue(DmMediaSave.offer(false, message, reads));
        assertEquals(Collections.singletonList(FamilyNames.DM_MEDIA
                + ": invoked 2, 0 found, 0 missing. Counted: Save offered 2"), HookStatus.report());
    }

    /** Visual media gets Save when the switch is on, whether or not a plain photo is present. */
    @Test public void visualMediaGetsSaveWhenSwitchIsOn() {
        reads.visual = visual;
        assertTrue(DmMediaSave.offer(false, message, reads));
        reads.plainMedia = true;
        assertTrue("a plain photo beside visual media", DmMediaSave.offer(false, message, reads));
        assertEquals(Collections.singletonList(FamilyNames.DM_MEDIA
                + ": invoked 2, 0 found, 0 missing. Counted: " + DmMediaSave.OFFERED + " 2"),
                HookStatus.report());
    }

    @Test public void nonMediaMessageKeepsInstagramsNoUncounted() {
        reads.plainMedia = false;
        reads.visual = null;
        assertFalse(DmMediaSave.offer(false, message, reads));
        assertFalse(DmMediaSave.offer(false, null, reads));
        assertTrue(HookStatus.report().isEmpty());
    }

    @Test public void throwingReadFailsClosed() {
        reads.broken = true;
        assertFalse(DmMediaSave.offer(false, message, reads));
        assertTrue(String.valueOf(HookStatus.report()), HookStatus.report().get(0).contains("chat media menu"));
    }

    /**
     * #1264: a tap on Save for a plain chat photo or video is HushGram's when a folder was picked for
     * that kind, so it goes there and Instagram's saver never sees it. Unpicked, it stays Instagram's.
     */
    @Test public void aPickedChatFolderTakesThePlainPhotoOrVideoTapped() {
        List<String> saved = new ArrayList<>();
        DmMediaSave.Save save = (context, media, video, details) -> {
            assertSame(reads.media, media);
            assertTrue("a chat save forgot it's from a chat", details.chat);
            assertFalse(details.comment);
            saved.add(video ? "video" : "photo");
            return true;
        };
        reads.plainMedia = true;
        assertFalse("nothing was picked", DmMediaSave.save(null, message, reads, save));
        Settings.CHAT_VIDEO_SAVE_TREE.save("content://com.android.externalstorage.documents/tree/primary%3AMovies");
        assertFalse("a photo went to the chat videos folder", DmMediaSave.save(null, message, reads, save));
        reads.video = true;
        assertTrue(DmMediaSave.save(null, message, reads, save));
        Settings.CHAT_PHOTO_SAVE_TREE.save("content://com.android.externalstorage.documents/tree/primary%3APictures");
        reads.video = false;
        assertTrue(DmMediaSave.save(null, message, reads, save));
        assertEquals(Arrays.asList("video", "photo"), saved);
        assertTrue(String.valueOf(HookStatus.report()),
                HookStatus.report().get(0).endsWith("Counted: " + DmMediaSave.TAKEN + " 2"));

        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused, a picked folder still took the save", DmMediaSave.save(null, message, reads, save));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        assertEquals(2, saved.size());
    }

    /** Visual media is saved directly through HushGram when the switch is on, even without a picked folder. */
    @Test public void visualMediaIsSavedDirectlyWhenSwitchIsOn() {
        List<String> saved = new ArrayList<>();
        DmMediaSave.Save save = (context, media, video, details) -> {
            assertSame(reads.visualPicture, media);
            assertTrue("a visual media save forgot it's from a chat", details.chat);
            assertFalse(details.comment);
            saved.add(video ? "video" : "photo");
            return true;
        };
        reads.visual = visual;
        reads.video = false;
        assertTrue(DmMediaSave.save(null, message, reads, save));
        reads.video = true;
        assertTrue(DmMediaSave.save(null, message, reads, save));
        assertEquals(Arrays.asList("photo", "video"), saved);
        assertTrue(String.valueOf(HookStatus.report()),
                HookStatus.report().get(0).endsWith("Counted: " + DmMediaSave.TAKEN_VISUAL + " 2"));

        Settings.SAVE_DM_MEDIA.save(false);
        assertFalse("off, visual media was still taken", DmMediaSave.save(null, message, reads, save));
        Settings.SAVE_DM_MEDIA.save(true);
        BaseSettings.PAUSED.save(true);
        PauseForTests.pause(HushgramPause.Reason.SWITCH);
        assertFalse("paused, visual media was still taken", DmMediaSave.save(null, message, reads, save));
        BaseSettings.PAUSED.save(false);
        PauseForTests.resume();
        reads.visualPicture = null;
        assertFalse("missing visual media picture", DmMediaSave.save(null, message, reads, save));
        assertEquals(2, saved.size());
    }

    /** A message without media, visual media with the switch off, a read that throws and a failed save behave cleanly. */
    @Test public void failedAndInvalidSavesAreHandledCleanly() {
        Settings.CHAT_PHOTO_SAVE_TREE.save("content://com.android.externalstorage.documents/tree/primary%3APictures");
        DmMediaSave.Save failing = (context, media, video, details) -> false;
        DmMediaSave.Save never = (context, media, video, details) -> {
            throw new AssertionError("saved " + media);
        };
        assertFalse(DmMediaSave.save(null, null, reads, never));
        assertFalse("a message without media", DmMediaSave.save(null, message, reads, never));
        reads.plainMedia = true;
        reads.visual = visual;
        Settings.SAVE_DM_MEDIA.save(false);
        assertFalse("switch off, visual media was taken", DmMediaSave.save(null, message, reads, never));
        Settings.SAVE_DM_MEDIA.save(true);
        reads.visual = null;
        reads.media = null;
        assertFalse("no media to save", DmMediaSave.save(null, message, reads, never));
        reads.media = new Object();
        assertTrue("a save that failed went on to Instagram's saver too", DmMediaSave.save(null, message, reads, failing));
        reads.broken = true;
        assertFalse(DmMediaSave.save(null, message, reads, never));
        assertTrue(String.valueOf(HookStatus.report()), String.valueOf(HookStatus.report()).contains("chat media save check"));
    }

    @Test public void unpatchedStubsReturnNothing() {
        assertFalse(DmMediaSave.offer(0, message));
        assertFalse(DmMediaSave.hasPlainMedia(message));
        assertNull(DmMediaSave.visualMedia(message));
        assertNull(DmMediaSave.plainMedia(message));
        assertNull(DmMediaSave.visualMediaPicture(visual));
        assertFalse("an unpatched build took a chat save", DmMediaSave.save(null, message));
        assertTrue(HookStatus.report().isEmpty());
    }

    private static final class FakeNative implements DmMediaSave.Native {
        boolean plainMedia;
        Object visual;
        Object media = new Object();
        Object visualPicture = new Object();
        boolean video;
        boolean broken;
        int calls;

        @Override public boolean hasPlainMedia(Object message) {
            calls++;
            if (broken) throw new ClassCastException("not a message");
            return plainMedia;
        }

        @Override public Object visualMedia(Object message) {
            calls++;
            if (broken) throw new ClassCastException("not a message");
            return visual;
        }

        @Override public Object plainMedia(Object message) {
            calls++;
            return media;
        }

        @Override public Object visualMediaPicture(Object visualMedia) {
            calls++;
            return visualPicture;
        }

        @Override public boolean isVideo(Object media) {
            return video;
        }
    }
}
