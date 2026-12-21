// SPDX-License-Identifier: GPL-3.0-only
package app.morphe.extension.tiktok.download;

import android.app.Activity;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.preference.Preference;
import android.preference.PreferenceGroup;
import android.text.format.Formatter;
import android.view.View;
import android.widget.Toast;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.tiktok.blockauthor.Reflect;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/** Only the extension's video button uses the custom panel. All other downloads keep their settings. */
public final class TiktokFBridge {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ThreadLocal<Route> ROUTE = new ThreadLocal<>();
    private static final class Route {
        final String key;
        final int action;
        final WeakReference<Activity> owner;
        Route(String id,int action,Activity owner) {
            this.key="video "+id;
            this.action=action;
            this.owner=new WeakReference<>(owner);
        }
    }

    private static void hint(Context context,String message) {
        Toast.makeText(context,message,Toast.LENGTH_SHORT).show();
    }

    public static void onContextReady(Context context) {
        MediaCache.reconcileAsync(context);
        if (context!=null && Build.VERSION.SDK_INT>=25 && Utils.isMainProcess())
            MAIN.post(()->Updates.beforeHome(context));
    }

    public static void onHome(Context context) {
        app.morphe.extension.tiktok.navigation.HomeTabSettingsShortcut.install(context);
        if (context instanceof Activity) Updates.onHome((Activity) context);
    }

    @SuppressWarnings("deprecation")
    public static boolean addHeader(PreferenceGroup root, Preference header) {
        boolean added = root.addPreference(header);
        if (added && "hushfeed_settings_header".equals(header.getKey()))
            root.addPreference(new UpdateRow(root.getContext()));
        return added;
    }

    public static void style(View button) {
        DownloadPanel.style(button);
    }

    private static boolean stillVisible(Activity a) {
        return a!=null && WindowGate.sameOwner(a,Utils.getVisibleActivity(),a.hasWindowFocus(),
                a.isFinishing() || a.isDestroyed());
    }

    public static boolean offer(Object post,Context context) {
        if(post==null || context==null ||
           Reflect.property(post,"getPhotoModeImageInfo","photoModeImageInfo")!=null) return false;
        if(Build.VERSION.SDK_INT<29 && context.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)!=0)
            return false;
        String id=Reflect.string(post,"getAid","aid");
        Object video=Reflect.property(post,"getVideo","video");
        if(id==null || video==null) return false;
        final Activity a=context instanceof Activity ? (Activity)context : Utils.getVisibleActivity();
        if (a==null) return false;
        MAIN.post(()->{
            if (!stillVisible(a)) return;
            try {
                choose(a,id,post,video);
            } catch(RuntimeException invalid) {
                hint(a,"Не удалось открыть список качества");
            }
        });
        return true;
    }

    private static void choose(Activity a,String id,Object post,Object video) {
        if(VideoDownloads.saving(id)) {hint(a,"Этот ролик уже загружается"); return;}
        List<Object> picks=new ArrayList<>();
        List<String> titles=new ArrayList<>(),details=new ArrayList<>();
        for(QualityChoice.Option opt:QualityChoice.options(video,a)) {
            if(opt.pick==VideoDownloads.AUTOMATIC) continue;
            int height=QualitySelector.heightOf(opt.pick);
            String codec=QualitySelector.codec(opt.pick)==1?"HEVC":"H.264";
            long size=QualitySelector.size(opt.pick);
            titles.add(height>0 ? height+"p" : "Видео");
            details.add(size>0 ? codec+"  ·  ≈ "+Formatter.formatShortFileSize(a,size) : codec);
            picks.add(opt.pick);
        }
        titles.add("Авто");
        details.add("Файл TikTok");
        picks.add(VideoDownloads.AUTOMATIC);
        DownloadPanel.show(a,titles.toArray(new String[0]),details.toArray(new String[0]),(index,action)->{
            if(VideoDownloads.saving(id)){hint(a,"Этот ролик уже загружается");return;}
            // Bind to the original post even if the feed advances underneath the dialog.
            ROUTE.set(new Route(id,action,a));
            try {
                if(!VideoDownloads.startPicked(post,a,picks.get(index)))
                    hint(a,"Скачивание недоступно для этого видео");
            } catch(RuntimeException failure) {
                hint(a,"Не удалось начать загрузку");
            } finally { ROUTE.remove(); }
        });
    }

    /** Capture the choice per job, never in global preferences. Jobs can finish out of order. */
    public static MediaJobScheduler.Job submit(String label,String key,int files,Runnable work,Runnable done) {
        Route selected=ROUTE.get();
        if(selected==null || !selected.key.equals(key))
            return MediaJobScheduler.submit(label,key,files,work,done);
        return MediaJobScheduler.submit(label,key,files,withRoute(selected,work),done);
    }

    /** The archive dialog can defer the second job until after the first worker exits. */
    public static void offer(MediaFileWriter.Saved saved,Runnable saveAgain,Runnable release) {
        Route selected=ROUTE.get();
        SavedVideoArchive.offer(saved,selected==null ? saveAgain : withRoute(selected,saveAgain),release);
    }

    private static Runnable withRoute(Route selected,Runnable work) {
        return ()->{
            Route previous=ROUTE.get();
            ROUTE.set(selected);
            try { work.run(); }
            finally {
                if(previous==null) ROUTE.remove(); else ROUTE.set(previous);
            }
        };
    }

    public static void savedVideo(String message, MediaFileWriter.Saved saved) {
        Route selected=ROUTE.get();
        if(selected==null) { SaveNotice.savedVideo(message,saved); return; }
        if(selected.action==DownloadPanel.SAVE || saved==null || saved.uri==null ||
                !"content".equals(saved.uri.getScheme())) {
            SaveNotice.saved(message,saved);
            return;
        }
        Uri uri=saved.uri;
        MediaJobScheduler.said(message);
        MAIN.postDelayed(()->{
            // A download can finish after the user opened an unrelated form. Keep
            // the local copy, but never start a chooser in the new window.
            Activity a=selected.owner.get();
            if(!stillVisible(a)){
                SaveNotice.saved(message,saved);
                return;
            }
            if(selected.action==DownloadPanel.WHATSAPP) {
                if(launch(a,uri,"com.whatsapp")||launch(a,uri,"com.whatsapp.w4b")) return;
                hint(a,"WhatsApp недоступен. Выберите приложение");
            }
            if(!launch(a,uri,null)) SaveNotice.saved(message,saved);
        },450);
    }

    private static boolean launch(Activity a,Uri uri,String target) {
        Intent send=new Intent(Intent.ACTION_SEND).setType("video/mp4")
                .putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newRawUri("Видео",uri));
        try {
            a.startActivity(target==null ? Intent.createChooser(send,"Поделиться видео") : send.setPackage(target));
            return true;
        } catch(RuntimeException unavailable) {
            return false;
        }
    }
}
