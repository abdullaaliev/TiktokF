// SPDX-License-Identifier: GPL-3.0-only
package app.morphe.extension.shared;
public class Utils {
    public static native android.app.Activity getVisibleActivity();
    public static native boolean isMainProcess();
    public static native void restartApp(android.content.Context context);
}
