// SPDX-License-Identifier: GPL-3.0-only
package app.morphe.extension.tiktok.download;

import android.app.Activity;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.settings.BaseSettings;
import app.morphe.extension.shared.settings.HushfeedPause;
import app.morphe.extension.shared.settings.Setting;
import app.morphe.extension.tiktok.settings.Settings;
import app.morphe.extension.tiktok.wellbeing.SessionBudget;

/** Expose the mod's existing pause switch before the feed is available. The switch
 * is read by HushFeed at process startup. No application or account data is reset. */
final class ExtensionMode {
    private ExtensionMode() {}

    static boolean pausedNow() {
        try {return Setting.isPaused();}
        catch (LinkageError | RuntimeException missing) {return true;}
    }

    static PauseMode read(Activity a) {
        try {
            HushfeedPause.Reason reason=HushfeedPause.reason();
            boolean automatic=reason==HushfeedPause.Reason.CRASH_LOOP ||
                    reason==HushfeedPause.Reason.MARKER_FILE || BaseSettings.SAFE_MODE.savedValue();
            // Match HushFeed's built-in pause preference. Its independent recovery
            // mode, screen-time restrictions and application lock stay intact.
            boolean restricted=SessionBudget.lockedToday()
                    || Settings.SESSION_BUDGET_WAIT_TO_LOOSEN.savedValue();
            return PauseMode.resolve(Setting.isPaused(),BaseSettings.PAUSED.savedValue(),automatic,
                    HushfeedPause.pausesNextStart(a),restricted);
        } catch (LinkageError | RuntimeException missing) {return PauseMode.UNAVAILABLE;}
    }

    static boolean save(Activity a, PauseMode expected, boolean undoPending) {
        if (a.isFinishing() || a.isDestroyed() || !expected.accepts(read(a))
                || (undoPending && !expected.pending())) return false;
        boolean value=undoPending ? !expected.targetPaused() : expected.targetPaused();
        try {
            return (BaseSettings.PAUSED.savedValue()==value || BaseSettings.PAUSED.save(value))
                    && BaseSettings.PAUSED.savedValue()==value
                    && HushfeedPause.pausesNextStart(a)==value;
        } catch (LinkageError | RuntimeException failed) {return false;}
    }

    static void restart(Activity a) {
        // Called only by the explicit confirmation button, after the preference is committed.
        Utils.restartApp(a);
    }
}
