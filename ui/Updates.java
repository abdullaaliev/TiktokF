// SPDX-License-Identifier: GPL-3.0-only
package app.morphe.extension.tiktok.download;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.Toast;

import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.URL;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.WeakHashMap;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** Release metadata is public. Private assets open in the user's browser, on explicit request. */
final class Updates {
    private Updates() {}
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final String STORE = "tiktokf_updates", AUTO = "auto", ATTEMPT = "attempt";
    private static final String SUCCESS = "success", VERSION = "latest", NOTES = "notes", SEEN = "seen";
    private static final String SHORTCUT = "tiktokf.settings";
    private static final ArrayList<WeakReference<Runnable>> watchers = new ArrayList<>();
    private static final WindowGate<Activity> homes = new WindowGate<>();
    private static WeakReference<View> notice = new WeakReference<>(null);
    private static boolean busy;
    private static boolean failed;
    private static boolean requestedManually;
    private static Lifecycle lifecycle;

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }
    static boolean enabled(Context context) { return prefs(context).getBoolean(AUTO,true); }
    static long checked(Context context) { return prefs(context).getLong(SUCCESS,0); }
    static String available(Context context) {
        String tag=prefs(context).getString(VERSION,"");
        return ReleaseInfo.newer(tag,ReleaseInfo.VERSION) ? tag : "";
    }
    static String summary(Context context) { return prefs(context).getString(NOTES,""); }
    static boolean checking() {return busy;}
    static boolean failed() {return failed;}
    static void enable(Context context, boolean value) {
        prefs(context).edit().putBoolean(AUTO,value).apply();
        refresh();
        if (value) check(context,false);
    }

    static void watch(Runnable listener, boolean add) {
        Iterator<WeakReference<Runnable>> iterator=watchers.iterator();
        while (iterator.hasNext()) {
            Runnable current=iterator.next().get();
            if (current==null || current==listener) iterator.remove();
        }
        if (add) watchers.add(new WeakReference<>(listener));
    }
    private static void refresh() {
        for (WeakReference<Runnable> ref : new ArrayList<>(watchers)) {
            Runnable listener=ref.get();
            if (listener!=null) listener.run();
        }
    }

    // The onboarding and login screens may be the only ones a new installation
    // ever visits. Register local shortcut maintenance independently of the feed.
    static void beforeHome(Context context) {
        Context app=context.getApplicationContext();
        if (!(app instanceof Application)) return;
        if (lifecycle==null) {
            lifecycle=new Lifecycle((Application)app);
            ((Application)app).registerActivityLifecycleCallbacks(lifecycle);
        }
        lifecycle.scheduleShortcut(1400);
    }

    static void onHome(Activity activity) {
        removeObsoleteSwitches(activity);
        homes.register(activity);
        beforeHome(activity);
    }

    /**
     * HushFeed persists non-default values across APK upgrades. These four patches'
     * settings are retired. Leave every other setting and all account stores alone.
     * No code in the new profile intercepts the device's region or SIM information.
     */
    static void removeObsoleteSwitches(Context context) {
        SharedPreferences options=context.getSharedPreferences("morphe_prefs",Context.MODE_PRIVATE);
        SharedPreferences.Editor removal=null;
        for (String key : new String[]{"simspoof","region_spoof","region_store_spoof","region_request_spoof"}) {
            if (!options.contains(key)) continue;
            if (removal==null) removal=options.edit();
            removal.remove(key);
        }
        if (removal!=null) removal.apply();
    }

    private static Activity activeHome() {
        Activity a=homes.current();
        return a!=null && !a.isFinishing() && !a.isDestroyed() && a.hasWindowFocus()
                && !ExtensionMode.pausedNow() ? a : null;
    }

    private static void removeNotice() {
        View line=notice.get();
        notice.clear();
        if (line!=null && line.getParent() instanceof ViewGroup)
            ((ViewGroup)line.getParent()).removeView(line);
    }

    /** A permission dialog or different activity must never inherit
     * a queued home check. The launcher shortcut is local and stays available before login. */
    private static final class Lifecycle implements Application.ActivityLifecycleCallbacks {
        private final WeakHashMap<Activity,ViewTreeObserver.OnWindowFocusChangeListener> listeners
                =new WeakHashMap<>();
        private final Runnable visit;
        private final Runnable shortcut;
        private int started;
        Lifecycle(Application app){
            visit=()->{
                if (activeHome()==null) return;
                check(app,false);
                if (!busy) notifyOnHome(app);
            };
            shortcut=()->{
                if (Build.VERSION.SDK_INT>=25)
                    new Thread(()->Shortcut.add(app),"TiktokF settings shortcut").start();
            };
        }
        private void changed(Activity previous) {
            Activity current=homes.current();
            if (previous==current) return;
            MAIN.removeCallbacks(visit);
            removeNotice();
            if (current!=null) MAIN.postDelayed(visit,2400);
        }
        private void focus(Activity a,boolean focused) {
            Activity previous=homes.current();
            homes.focus(a,focused);
            changed(previous);
        }
        void scheduleShortcut(long delay){
            MAIN.removeCallbacks(shortcut);
            MAIN.postDelayed(shortcut,delay);
        }
        public void onActivityStarted(Activity a){
            if (started++==0) scheduleShortcut(1400);
        }
        public void onActivityStopped(Activity a){
            detach(a);
            started=Math.max(0,started-1);
            if(started==0 && !a.isChangingConfigurations()) {
                // Some launchers rebuild their entire dynamic list after the home screen starts.
                scheduleShortcut(950);
            }
        }
        public void onActivityResumed(Activity a) {
            Activity previous=homes.current();
            if (!homes.resume(a)) {
                changed(previous);
                return;
            }
            if (!listeners.containsKey(a)) {
                WeakReference<Activity> owner=new WeakReference<>(a);
                ViewTreeObserver.OnWindowFocusChangeListener listener=focused->{
                    Activity window=owner.get();
                    if (window!=null) focus(window,focused);
                };
                a.getWindow().getDecorView().getViewTreeObserver()
                    .addOnWindowFocusChangeListener(listener);
                listeners.put(a,listener);
            }
            focus(a,a.hasWindowFocus());
        }
        private void detach(Activity a) {
            Activity previous=homes.current();
            homes.pause(a);
            changed(previous);
            ViewTreeObserver.OnWindowFocusChangeListener listener=listeners.remove(a);
            if (listener==null) return;
            View root=a.getWindow().peekDecorView();
            if (root==null) return;
            ViewTreeObserver observer=root.getViewTreeObserver();
            if (observer.isAlive()) observer.removeOnWindowFocusChangeListener(listener);
        }
        public void onActivityCreated(Activity a,Bundle b){}
        public void onActivityPaused(Activity a){detach(a);}
        public void onActivitySaveInstanceState(Activity a,Bundle b){}
        public void onActivityDestroyed(Activity a){detach(a); homes.destroy(a);}
    }

    static void check(Context context, boolean manual) {
        Context app=context.getApplicationContext();
        SharedPreferences p=prefs(app);
        long now=System.currentTimeMillis();
        if (!manual && !ReleaseInfo.due(enabled(app),p.getLong(ATTEMPT,0),now)) return;
        if (busy) {requestedManually |= manual;return;}
        busy=true;
        failed=false;
        requestedManually=manual;
        p.edit().putLong(ATTEMPT,now).apply();
        refresh();
        new Thread(()->{
            try {
                JSONObject json=fetch();
                String version=json.getString("version");
                String notes=json.optString("summary","").trim();
                if (json.getInt("schema")!=1 || !ReleaseInfo.valid(version)
                        || !ReleaseInfo.accepts(app.getPackageName(),json.optString("package",""))
                        || notes.length()>240 || notes.matches("(?s).*[\\p{Cc}\\p{Cf}].*"))
                    throw new IOException("Invalid update metadata");
                MAIN.post(()->complete(app,version,notes));
            } catch (Exception unavailable) {
                MAIN.post(()->complete(app,null,""));
            }
        },"TiktokF version check").start();
    }

    private static JSONObject fetch() throws Exception {
        HttpsURLConnection http=(HttpsURLConnection)new URL(ReleaseInfo.FEED).openConnection();
        try {
            http.setConnectTimeout(6000);
            http.setReadTimeout(6000);
            http.setUseCaches(false);
            http.setInstanceFollowRedirects(false);
            http.setRequestProperty("User-Agent","TiktokF update check");
            http.setRequestProperty("Accept","application/json, text/plain");
            http.setRequestProperty("Accept-Encoding","identity");
            if (http.getResponseCode()!=200 || http.getContentLength()>ReleaseInfo.LIMIT)
                throw new IOException("Metadata unavailable");
            try (InputStream input=http.getInputStream()) {
                return new JSONObject(ReleaseInfo.read(input));
            }
        } finally { http.disconnect(); }
    }

    private static void complete(Context app,String version,String notes) {
        busy=false;
        boolean manual=requestedManually;
        requestedManually=false;
        if (!manual && !enabled(app)) {refresh();return;}
        failed=version==null;
        if (!failed) {
            prefs(app).edit().putLong(SUCCESS,System.currentTimeMillis())
                .putString(VERSION,version).putString(NOTES,notes).apply();
        }
        refresh();
        if (!failed && !manual && !available(app).isEmpty()) notifyOnHome(app);
    }

    private static void notifyOnHome(Context app) {
        String version=available(app);
        Activity a=activeHome();
        if (version.isEmpty() || version.equals(prefs(app).getString(SEEN,"")) || !enabled(app)
                || a==null) return;
        removeNotice();
        View line=UpdateRow.notice(a,version,()->{
            if (a==activeHome()) open(a,version);
        });
        if (line!=null) {
            notice=new WeakReference<>(line);
            prefs(app).edit().putString(SEEN,version).apply();
        }
    }

    static void open(Context context,String version) {
        if (!version.equals(available(context)) || version.isEmpty()) return;
        Intent link=new Intent(Intent.ACTION_VIEW,Uri.parse(ReleaseInfo.link(version)));
        link.addCategory(Intent.CATEGORY_BROWSABLE);
        if (!(context instanceof Activity)) link.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {context.startActivity(link);}
        catch (RuntimeException missing) {
            Toast.makeText(context,"Не удалось открыть GitHub в браузере",Toast.LENGTH_LONG).show();
        }
    }

    /** A local version screen independent of the feed or any signed-in session. */
    @android.annotation.TargetApi(25)
    private static final class Shortcut {
        static void add(Context app) {
            try {
                ShortcutManager manager=app.getSystemService(ShortcutManager.class);
                if (manager==null) return;
                java.util.List<ShortcutInfo> dynamic=manager.getDynamicShortcuts();
                java.util.List<ShortcutInfo> fixed=manager.getManifestShortcuts();
                // Only retire our old dynamic entry when Android has published
                // the new static one. Never remove any unrelated shortcuts.
                for (ShortcutInfo item : fixed) if ("tiktokf.preferences".equals(item.getId()) && item.isEnabled()) {
                    for (ShortcutInfo old : dynamic) if (SHORTCUT.equals(old.getId()))
                        manager.removeDynamicShortcuts(java.util.Collections.singletonList(SHORTCUT));
                    return;
                }
                if (manager.isRateLimitingActive()) return;
                boolean exists=false;
                for (ShortcutInfo item : dynamic) if (SHORTCUT.equals(item.getId())) {
                    Intent old=item.getIntent();
                    if (old!=null && old.getComponent()!=null &&
                            VersionActivity.class.getName().equals(old.getComponent().getClassName()) &&
                            "Настройки".contentEquals(item.getShortLabel())) return;
                    exists=true;
                }
                if (!exists && dynamic.size()+fixed.size()>=manager.getMaxShortcutCountPerActivity()) return;
                Intent intent=new Intent(app,VersionActivity.class).setAction(Intent.ACTION_VIEW);
                ShortcutInfo shortcut=new ShortcutInfo.Builder(app,SHORTCUT)
                        .setShortLabel("Настройки").setLongLabel("Настройки")
                        .setIcon(Icon.createWithResource(app,app.getApplicationInfo().icon))
                        .setIntent(intent).setRank(0).build();
                if (!manager.addDynamicShortcuts(java.util.Collections.singletonList(shortcut)))
                    android.util.Log.w("TiktokF","Launcher declined the settings shortcut");
            } catch (RuntimeException notSupported) {
                android.util.Log.w("TiktokF","Settings shortcut unavailable: "+
                        notSupported.getClass().getSimpleName());
            }
        }
    }
}
