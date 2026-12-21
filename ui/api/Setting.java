// SPDX-License-Identifier: GPL-3.0-only
// Compile-only declarations of the existing HushFeed 0.85.0 settings API.
package app.morphe.extension.shared.settings;
public abstract class Setting<T> {
    public static native boolean isPaused();
    public final native T savedValue();
    public final native boolean save(T value);
}
