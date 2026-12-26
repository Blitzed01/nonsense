package app.cyberdrop;

import android.content.Context;
import android.media.AudioManager;
import android.util.Log;

/** What the volume bar asks the phone about its sound, and what it changes there. Each call may wait for the phone's sound service, so never on the main thread. */
final class VolumeSound {
    /** The volumes it shows. While somebody is on the phone CALL comes first. */
    static final int CALL = 0, MUSIC = 1, RING = 2, MESSAGE = 3, ALARM = 4, KINDS = 5;
    private static final int[] STREAM = {AudioManager.STREAM_VOICE_CALL, AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING, AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_ALARM};

    /** How it is at one moment. Never changed after it was read, so it can go from one thread to the other. */
    static final class Levels {
        final int[] now = new int[KINDS], min = new int[KINDS], max = new int[KINDS];
        /** 0 silent, 1 vibrate, 2 sound. */
        int ringer = 2;
        /** Do not disturb. */
        boolean quiet;

        /** How far up it stands, 0..1. A call and an alarm cannot be switched off: their lowest step is the foot of the bar, as in the phone's own. */
        float share(int kind) { return max[kind] <= min[kind] ? 0 : U.part(now[kind], min[kind], max[kind]); }
        float share(int kind, int level) { return max[kind] <= min[kind] ? 0 : U.part(level, min[kind], max[kind]); }
        int level(int kind, float share) { return Math.round(U.lerp(min[kind], max[kind], U.clamp01(share))); }
        /**
         * The phone keeps this one silent by itself: messages while it is on vibrate, and what "do not disturb" holds back. It would store another level all
         * the same, but not show it, and later it would be loud.
         */
        boolean muted(int kind) { return kind == MESSAGE && ringer != 2 || quiet && kind != CALL && now[kind] <= 0; }
        /** It cannot go any further in this direction. */
        boolean end(int kind, int way) { return way > 0 ? now[kind] >= max[kind] : now[kind] <= min[kind]; }

        /** Which volume is another one than before; the one of calls and of music count first, and the ring takes that of messages along. -1: none. */
        int moved(Levels before) {
            for (int i = 0; i < KINDS; i++) if (now[i] != before.now[i]) return i;
            return ringer != before.ringer ? RING : -1;
        }
    }

    private final Context context;
    private final AudioManager audio;

    VolumeSound(Context c) {
        context = c;
        audio = c.getSystemService(AudioManager.class);
    }

    Levels read() {
        Levels l = new Levels();
        for (int i = 0; i < KINDS; i++) {
            l.min[i] = audio.getStreamMinVolume(STREAM[i]);
            l.max[i] = audio.getStreamMaxVolume(STREAM[i]);
            l.now[i] = audio.getStreamVolume(STREAM[i]);
        }
        l.ringer = Tiles.ringer(context);
        l.quiet = Tiles.quiet(context);
        return l;
    }

    /** One step louder or quieter, without the phone's own panel. Which volume that is the phone decides, and it does so a moment later. */
    void step(int way) {
        try {
            audio.adjustVolume(way > 0 ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, 0);
        } catch (SecurityException e) {         // it would end "do not disturb", and that is not allowed
            Log.w("CyberDrop", "volume", e);
        }
    }

    void set(int kind, int level) {
        try {
            audio.setStreamVolume(STREAM[kind], level, 0);
        } catch (SecurityException e) {
            Log.w("CyberDrop", "volume", e);
        }
    }

    /**
     * Sound, vibrate, silent and back to sound, as far as the phone lets an app do it. Not while "do not disturb" is on: any change would end that.
     * Silent has no way of its own for an app, asking for it switches "do not disturb" on. So it gets there by one step down from vibrate, as with the
     * phone's keys, where the phone has it like this; where not, sound follows on vibrate.
     */
    void turn() {
        if (Tiles.quiet(context)) return;
        try {
            int now = Tiles.ringer(context);
            if (now == 1 && silent()) return;
            audio.setRingerMode(now == 2 ? AudioManager.RINGER_MODE_VIBRATE : AudioManager.RINGER_MODE_NORMAL);
        } catch (SecurityException e) {
            Log.w("CyberDrop", "sound mode", e);
        }
    }

    private boolean silent() {
        try {
            audio.adjustStreamVolume(AudioManager.STREAM_RING, AudioManager.ADJUST_SAME, 0);          // or the phone takes the next one for the same press going on
            audio.adjustStreamVolume(AudioManager.STREAM_RING, AudioManager.ADJUST_LOWER, 0);
        } catch (SecurityException e) {
            return false;
        }
        return Tiles.ringer(context) == 0 && !Tiles.quiet(context);
    }
}
