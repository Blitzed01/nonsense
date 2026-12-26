package app.cyberdrop;

import android.app.PendingIntent;
import android.app.RemoteInput;
import android.graphics.drawable.Drawable;
import android.media.session.MediaSession;
import android.widget.RemoteViews;
import java.util.ArrayList;
import java.util.List;

/**
 * One notification as the panel shows it. It is filled once, off the main thread, from what the system hands over;
 * after that only its card touches it, on the main thread, and drawing never reaches into another app's data.
 */
final class Note implements Cloneable {
    /** Sections from top to bottom, as Android 11 orders them. */
    static final int MEDIA = 0, ONGOING = 1, PEOPLE = 2, ALERTING = 3, SILENT = 4;

    static final class Action {
        CharSequence title = "";
        PendingIntent intent;
        /** Set when the action asks for typed text. */
        RemoteInput input;
        RemoteInput[] inputs;
        /** Text colour the action asks for, 0 for the card's own. */
        int color;
    }

    static final class Message {
        CharSequence who = "", text = "";
    }

    String key = "", pkg = "", group = "", channel = "";
    int user, section = ALERTING, rank;
    CharSequence app = "", sub = "", title = "", text = "";
    /** Shown instead of the text when the card is open; null when there is nothing more to say. */
    CharSequence big;
    List<CharSequence> lines = new ArrayList<>();
    List<Message> messages = new ArrayList<>();
    Drawable icon, large, picture;
    /** A person's picture is cut round, other pictures keep their shape. */
    boolean largeRound;
    /** The app's colour, 0 for none; colorized fills the whole card with it. */
    int color;
    boolean colorized;
    long when;
    boolean showWhen, chronometer, countDown;
    int progress, progressMax;
    boolean progressUnknown;
    List<Action> actions = new ArrayList<>();
    PendingIntent open;
    boolean autoCancel, clearable = true, conversation, call, summary, hidden;
    MediaSession.Token media;
    /** The app's own layouts, for notifications that bring nothing else. */
    RemoteViews custom, customBig;
    /** Notifications bundled under this one, newest first. */
    List<Note> children = new ArrayList<>();
    /** The summary of a group of which only this one is left; it goes along when this one is removed. */
    Note head;
    /** What tells two states of the same notification apart, so unchanged cards are left alone. */
    long stamp;

    /** The same content under another section or rank. */
    Note copy() {
        try {
            return (Note) clone();
        } catch (CloneNotSupportedException e) {
            throw new AssertionError(e);
        }
    }

    boolean isGroup() { return children.size() > 1; }

    boolean dismissable() {
        if (!isGroup()) return clearable;
        for (int i = 0; i < children.size(); i++) if (children.get(i).clearable) return true;
        return false;
    }

    /** Nothing of it stays when it is swiped away. */
    boolean clears() {
        if (!isGroup()) return clearable;
        for (Note n : children) if (!n.clearable) return false;
        return true;
    }

    boolean opens() {
        return isGroup() || big != null || !lines.isEmpty() || messages.size() > 1 || picture != null || !actions.isEmpty() || customBig != null;
    }
}
