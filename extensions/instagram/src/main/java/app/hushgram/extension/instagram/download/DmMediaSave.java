/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 *
 * Save in a chat photo or video's long-press menu, saved by Instagram's own chat media saver, is
 * jizzy002's, from PR #1040:
 * https://github.com/SysAdminDoc/HushGram/pull/1040
 */
package app.hushgram.extension.instagram.download;

import android.content.Context;

import app.hushgram.extension.instagram.settings.FamilyNames;
import app.hushgram.extension.instagram.settings.Settings;
import app.hushgram.extension.shared.L10n;
import app.hushgram.extension.shared.Utils;
import app.hushgram.extension.shared.diagnostics.HookStatus;

/**
 * Save chat photos and videos: Save in the menu you get by holding a photo or video in a chat.
 *
 * <p>Instagram works out once per message which actions that menu may show, and for Save asks the
 * message's kind whether it can be saved. When {@link Settings#SAVE_DM_MEDIA} is on, {@link #offer}
 * turns a no into a yes for any chat photo or video: plain gallery media, media kept in chat,
 * replayable media, and view-once media.
 *
 * <p>When Save is tapped, {@link #save} saves visual media (view-once, replayable, or kept in
 * chat) directly through HushGram's {@link MediaSave} whenever {@link Settings#SAVE_DM_MEDIA} is
 * on, so Instagram's own {@code DirectThreadMediaSaver} never rejects it. Plain media keeps
 * Instagram's own saver unless a folder was picked for chat photos or chat videos: then {@link
 * #save} saves it there (#1264).
 */
public final class DmMediaSave {
    private DmMediaSave() {
    }

    /** Instagram's reads, each one native field read, and what kind of media a photo or video is. */
    interface Native {
        /** Whether [message] holds a plain chat photo or video, the kind sent from the gallery. */
        boolean hasPlainMedia(Object message);

        /** The visual media [message] holds, the kind sent to be viewed once, replayed or kept, or null. */
        Object visualMedia(Object message);

        /** The plain chat photo or video [message] holds, Instagram's media model, or null. */
        Object plainMedia(Object message);

        /** The underlying Instagram media model inside [visualMedia], or null. */
        Object visualMediaPicture(Object visualMedia);

        /** Whether [media] is a video: it lists video files or a manifest. */
        boolean isVideo(Object media);
    }

    /** HushGram's own save of a chat photo or video, [video] or not. */
    interface Save {
        boolean media(Context context, Object media, boolean video, PostDetails details);
    }

    private static final Native NATIVE = new Native() {
        @Override
        public boolean hasPlainMedia(Object message) {
            return DmMediaSave.hasPlainMedia(message);
        }

        @Override
        public Object visualMedia(Object message) {
            return DmMediaSave.visualMedia(message);
        }

        @Override
        public Object plainMedia(Object message) {
            return DmMediaSave.plainMedia(message);
        }

        @Override
        public Object visualMediaPicture(Object visualMedia) {
            return DmMediaSave.visualMediaPicture(visualMedia);
        }

        @Override
        public boolean isVideo(Object media) {
            return !ReelDownload.renditions(media).isEmpty() || InstagramMedia.dashManifest(media) != null;
        }
    };

    private static final Save SAVE = DmMediaSave::saveMedia;

    // What the diagnostic report counts. Fixed text: nothing read from the message goes in.
    static final String OFFERED = "Save offered";
    static final String TAKEN = "Save taken to a chat folder";
    static final String TAKEN_VISUAL = "Save taken for visual media";

    /**
     * Whether a message's menu may offer Save: [allowed] (non-zero when Instagram already allows
     * it), or any chat photo or video (plain, kept in chat, replayable, or view-once) while {@link
     * Settings#SAVE_DM_MEDIA} is on. Never throws.
     */
    public static boolean offer(int allowed, Object message) {
        return offer(allowed != 0, message, NATIVE);
    }

    static boolean offer(boolean allowed, Object message, Native reads) {
        if (allowed) return true;
        try {
            if (message == null || !on()) return false;
            boolean hasPlain = reads.hasPlainMedia(message);
            boolean hasVisual = !hasPlain && reads.visualMedia(message) != null;
            if (!hasPlain && !hasVisual) return false;
            HookStatus.invoked(FamilyNames.DM_MEDIA);
            HookStatus.counted(FamilyNames.DM_MEDIA, OFFERED);
            return true;
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.DM_MEDIA, "chat media menu", failure);
            return false;
        }
    }

    static boolean on() {
        try {
            return Utils.settingsReady() && Settings.SAVE_DM_MEDIA.get();
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.DM_MEDIA, "chat media switch", t);
            return false;
        }
    }

    /**
     * Takes a tap on Save for [message] when it holds visual media (view-once, replayable, or kept
     * in chat) and {@link Settings#SAVE_DM_MEDIA} is on, or when it holds a plain chat photo or
     * video and a folder was picked for that kind of chat save (#1264): HushGram's own save puts it
     * there, and Instagram's saver never sees it. Answers whether it took it. Anything else goes on
     * to Instagram's own save, which saves where it always has. [context] is the chat's. Never
     * throws.
     */
    public static boolean save(Context context, Object message) {
        return save(context, message, NATIVE, SAVE);
    }

    static boolean save(Context context, Object message, Native reads, Save save) {
        Object media;
        boolean video;
        boolean visual = false;
        try {
            if (message == null) return false;
            Object visualMedia = reads.visualMedia(message);
            if (visualMedia != null) {
                if (!on()) return false;
                media = reads.visualMediaPicture(visualMedia);
                if (media == null) return false;
                video = reads.isVideo(media);
                visual = true;
            } else {
                if (!reads.hasPlainMedia(message)) return false;
                media = reads.plainMedia(message);
                if (media == null) return false;
                video = reads.isVideo(media);
                if (!SaveTree.picked(SaveTree.chatPlace(false, video))) return false;
            }
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.DM_MEDIA, "chat media save check", failure);
            return false;
        }
        HookStatus.counted(FamilyNames.DM_MEDIA, visual ? TAKEN_VISUAL : TAKEN);
        try {
            if (!save.media(context, media, video, details(media))) failed(context);
        } catch (Throwable failure) {
            HookStatus.threw(FamilyNames.DM_MEDIA, "save chat media", failure);
            failed(context);
        }
        return true;
    }

    /**
     * What a chat photo or video's save knows: the poster and the time as its media says them, no
     * public post to link to, filed under Other, and from a chat.
     */
    static PostDetails details(Object media) {
        return ReelDownload.details(media).withPostId(null).withFrom(SaveLog.Kind.OTHER).fromChat();
    }

    /** Saves [media]: its video, or its picture at the largest size listed. */
    private static boolean saveMedia(Context context, Object media, boolean video, PostDetails details) {
        return video
                ? MediaSave.saveVideo(context, ReelDownload.renditions(media), InstagramMedia.dashManifest(media), details)
                : MediaSave.savePhoto(context, StoryDownload.pictures(media), details);
    }

    /** Download failed, in the phone's language. Never throws. */
    private static void failed(Context context) {
        try {
            Context application = context == null ? null : context.getApplicationContext();
            if (application != null) Feedback.show(application, L10n.t(application, "Download failed"), true);
        } catch (Throwable t) {
            HookStatus.threw(FamilyNames.DM_MEDIA, "save feedback", t);
        }
    }

    /** Rewritten by the Save chat photos and videos patch. */
    @SuppressWarnings({"unused", "SameReturnValue"})
    public static boolean hasPlainMedia(Object message) {
        return false;
    }

    /** Rewritten by the Save chat photos and videos patch. */
    @SuppressWarnings({"unused", "SameReturnValue"})
    public static Object visualMedia(Object message) {
        return null;
    }

    /** Rewritten by the Save chat photos and videos patch. */
    @SuppressWarnings({"unused", "SameReturnValue"})
    public static Object plainMedia(Object message) {
        return null;
    }

    /** Rewritten by the Save chat photos and videos patch. */
    @SuppressWarnings({"unused", "SameReturnValue"})
    public static Object visualMediaPicture(Object visualMedia) {
        return null;
    }
}
