// SPDX-License-Identifier: GPL-3.0-only
package app.morphe.extension.shared.settings;
public final class HushfeedPause {
    public enum Reason {NONE, SWITCH, CRASH_LOOP, MARKER_FILE}
    public static native Reason reason();
    public static native boolean pausesNextStart(android.content.Context context);
}
