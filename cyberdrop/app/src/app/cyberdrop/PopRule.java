package app.cyberdrop;

/** Which message comes as a pop-up: what the phone would have popped up, had we not taken that from it. Nothing of what a message says, and no look at the phone, so a table can test it. */
final class PopRule {
    /** The same message says nothing new for so long, ms. */
    static final long AGAIN = 10000;
    /** What happened longer ago is no news any more; the phone does not pop it up either. */
    static final long OLD = 24 * 3600000L;

    /** Its kind is one of ours: chosen by the owner, and the phone does not pop it up any more. */
    boolean ours;
    /** Held back by Do not disturb, or the phone has some other reason; it rings, or is about music. */
    boolean held, urgent;
    /** How loud it is; who of a bundle calls: Notification.GROUP_ALERT_... */
    int importance, alerts;
    boolean child, summary;
    /** A new version of one that was there; only its first version calls; the phone has just made a sound or buzzed for it; it says how far something is. */
    boolean known, once, heard, counts;
    /** It says the same as when it was last shown, and so long ago that was, ms. */
    boolean same;
    long since = Long.MAX_VALUE;
    /** So long ago it happened, as its app says, ms. */
    long age;

    boolean pops() {
        if (!ours || held || urgent || importance < PopChannels.QUIET || age >= OLD) return false;
        if (child && alerts == android.app.Notification.GROUP_ALERT_SUMMARY || summary && alerts == android.app.Notification.GROUP_ALERT_CHILDREN) return false;
        if (heard) return true;
        if (known && (once || counts)) return false;
        return !same || since >= AGAIN;
    }
}
