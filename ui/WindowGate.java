// SPDX-License-Identifier: GPL-3.0-only
package app.morphe.extension.tiktok.download;

import java.lang.ref.WeakReference;
import java.util.WeakHashMap;

/** Main-thread policy. Only windows registered by the home-screen integration are eligible.
 * A Fold can have two resumed windows, or recreate the background one last. */
final class WindowGate<T> {
    private final WeakHashMap<T,Boolean> homes=new WeakHashMap<>();
    private WeakReference<T> front=new WeakReference<>(null);

    void register(T window) {
        if (window!=null && !homes.containsKey(window)) homes.put(window,false);
    }

    boolean resume(T window) {
        if (!homes.containsKey(window)) {
            front.clear();
            return false;
        }
        homes.put(window,true);
        return true;
    }

    void focus(T window,boolean focused) {
        if (focused && Boolean.TRUE.equals(homes.get(window))) front=new WeakReference<>(window);
        if (!focused && window==front.get()) front.clear();
    }

    void pause(T window) {
        if (homes.containsKey(window)) homes.put(window,false);
        focus(window,false);
    }

    void destroy(T window) {
        pause(window);
        homes.remove(window);
    }

    T current() {return front.get();}

    static boolean sameOwner(Object origin,Object visible,boolean focused,boolean closing) {
        return origin!=null && origin==visible && focused && !closing;
    }
}
