package app.cyberdrop;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.provider.MediaStore;
import android.widget.LinearLayout;
import java.util.LinkedHashSet;
import java.util.Set;

/** The volume bar on the settings page. */
final class VolumeOptions extends Extras.One {
    /** LEFT or RIGHT; seconds; apps that get the volume keys themselves. */
    static final String SIDE = "volume_side", SECONDS = "volume_seconds", LEAVE = "volume_leave";
    static final int LEFT = 0, RIGHT = 1;

    VolumeOptions() { super("volume", "Volume", R.string.volume_name, R.string.volume_text, true, true); }

    @Override Surface make() { return new Volume(); }

    @Override void options(ExtrasPage page, LinearLayout into) {
        page.choice(into, R.string.volume_side, SIDE, RIGHT, R.string.volume_left, R.string.volume_right);
        page.bar(into, R.string.volume_seconds, 2, 8, SECONDS, 3);
        page.apps(into, R.string.volume_leave, R.string.volume_leave_more, LEAVE, cameras(page));
        page.know(into, id, R.string.volume_how, R.string.volume_others, R.string.volume_own, R.string.volume_slow);
    }

    /** All apps on this phone that take pictures or films: with them a volume key is the shutter. Asks the phone, so in the extras' process not on the main thread. */
    static String[] cameras(Context c) {
        Set<String> all = new LinkedHashSet<>();
        for (String a : new String[] {MediaStore.ACTION_IMAGE_CAPTURE, MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA, MediaStore.ACTION_VIDEO_CAPTURE, MediaStore.INTENT_ACTION_VIDEO_CAMERA})
            for (ResolveInfo r : c.getPackageManager().queryIntentActivities(new Intent(a), 0)) all.add(r.activityInfo.packageName);
        return all.toArray(new String[0]);
    }
}
