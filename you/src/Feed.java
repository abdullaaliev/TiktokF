// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.you;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.*;
import android.widget.FrameLayout;
import android.widget.Toast;
import java.lang.ref.WeakReference;
import static dev.tiktokf.you.VideoSource.call;
import static dev.tiktokf.you.VideoSource.field;

/** The two player entry points only schedule work on the Android main thread. */
public final class Feed {
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static WeakReference<Slot> active=new WeakReference<>(null);
    private static WeakReference<Object> lastPlayer=new WeakReference<>(null);
    private static String lastId;
    private static long checked;

    public static synchronized void playing(Object player,String id) {
        if(player==null || id==null || id.isEmpty()) return;
        long now=SystemClock.uptimeMillis();
        if(lastPlayer.get()==player && id.equals(lastId) && now-checked<900) return;
        lastPlayer=new WeakReference<>(player);
        lastId=id;
        checked=now;
        main.post(()->update(player,id));
    }
    public static synchronized void pause(Object player) {
        if(lastPlayer.get()==player) {
            lastPlayer.clear();
            lastId=null;
        }
        main.post(()->remove(player));
    }
    private static void remove(Object player) {
        Slot s=active.get();
        if(s!=null && s.player==player) s.close();
    }
    private static void update(Object player,String id) {
        try {
            synchronized(Feed.class) {
                if(lastPlayer.get()!=player || !id.equals(lastId)) return;
            }
            Activity a=(Activity)field(player,"activity");
            Object fragment=field(player,"fragment");
            if(a==null || a.isFinishing() || a.isDestroyed() || !isFeed(a)
                    || !visible(fragment)) { remove(player); return; }
            Slot current=active.get();
            if(current!=null && current.player==player && current.a==a && current.id.equals(id)
                    && current.button.isAttachedToWindow()) return;
            Object item=VideoSource.current(player,id);
            if(!VideoSource.video(item)) { remove(player); return; }
            View content=a.findViewById(android.R.id.content);
            if(!(content instanceof FrameLayout) || !content.isShown() || !content.hasWindowFocus()) return;
            if(current!=null) current.close();
            Slot s=new Slot(player,a,id,fragment);
            active=new WeakReference<>(s);
            s.attach((FrameLayout)content);
        } catch(ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            remove(player);
        }
    }
    private static boolean isFeed(Activity a) {
        String name=a.getClass().getName();
        return name.equals("com.ss.android.ugc.aweme.main.MainActivity")
                || name.equals("com.ss.android.ugc.aweme.detail.ui.DetailActivity");
    }
    private static boolean visible(Object fragment) throws ReflectiveOperationException {
        if(fragment==null || !Boolean.TRUE.equals(call(fragment,"isVisible"))
                || !Boolean.TRUE.equals(call(fragment,"isResumed"))) return false;
        View page=(View)call(fragment,"getView");
        Rect r=new Rect();
        return page!=null && page.isShown() && page.getGlobalVisibleRect(r)
                && r.width()>=page.getWidth()/2 && r.height()>=page.getHeight()/2;
    }
    private static void notify(Activity a,String text) {
        if(!a.isDestroyed() && !a.isFinishing()) Toast.makeText(a,text,Toast.LENGTH_SHORT).show();
    }
    private static final class Slot implements View.OnAttachStateChangeListener {
        final Object player,fragment;
        final Activity a;
        final String id;
        final View button;
        final ViewTreeObserver.OnGlobalLayoutListener guard=this::guard;
        Dialog panel;
        boolean closed;
        Slot(Object controller,Activity activity,String aid,Object page) {
            a=activity;
            player=controller;
            id=aid;
            fragment=page;
            button=new View(a);
        }
        void attach(FrameLayout root) {
            int size=Math.round(48*a.getResources().getDisplayMetrics().density);
            DownloadPanel.style(button);
            button.setOnClickListener(v->choose());
            button.addOnAttachStateChangeListener(this);
            button.setElevation(8*a.getResources().getDisplayMetrics().density);
            root.addView(button,new FrameLayout.LayoutParams(size,size,Gravity.TOP|Gravity.LEFT));
        }
        public void onViewAttachedToWindow(View v) {
            v.getViewTreeObserver().addOnGlobalLayoutListener(guard);
        }
        public void onViewDetachedFromWindow(View v) {
            if(v.getViewTreeObserver().isAlive()) v.getViewTreeObserver().removeOnGlobalLayoutListener(guard);
            dismiss();
            if(active.get()==this) active.clear();
        }
        void guard() {
            if(closed) return;
            try {
                if(a.isDestroyed() || a.isFinishing() || !visible(fragment)) button.post(this::close);
            } catch(ReflectiveOperationException | RuntimeException ignored) { button.post(this::close); }
        }
        void dismiss() {
            if(panel!=null && panel.isShowing()) panel.dismiss();
            panel=null;
        }
        void close() {
            closed=true;
            if(active.get()==this) active.clear();
            dismiss();
            if(button.getParent() instanceof ViewGroup) ((ViewGroup)button.getParent()).removeView(button);
        }
        Object item() throws ReflectiveOperationException {
            // A new progress event may already be queued behind this touch event.
            synchronized(Feed.class) {
                if(player!=lastPlayer.get() || !id.equals(lastId)) return null;
            }
            return !closed && active.get()==this && visible(fragment)
                    ? VideoSource.current(player,id) : null;
        }
        void choose() {
            if(panel!=null && panel.isShowing()) return;
            try {
                Object item=item();
                if(item==null) { changed(); return; }
                VideoSource source=VideoSource.read(item);
                if(source==null) {
                    Feed.notify(a,"Для этого видео скачивание недоступно");
                    return;
                }
                button.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                panel=DownloadPanel.show(a,source.titles(),source.descriptions(),
                        (i,action)->start(source,i,action));
            } catch(ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                Feed.notify(a,"Не удалось открыть варианты загрузки");
            }
        }
        void changed() {
            Feed.notify(a,"Ролик сменился. Нажмите стрелку ещё раз");
            close();
        }
        void start(VideoSource source,int index,int action) {
            try {
                Object current=item();
                if(current==null || !id.equals(source.aid)) { changed(); return; }
                boolean share=action==DownloadPanel.WHATSAPP;
                if(!VideoSource.allowed(current,share)) {
                    Feed.notify(a,share?"У этого видео ограничена отправка":"Скачивание недоступно");
                    return;
                }
                Transfer.start(a,source,source.limits[index],share);
            } catch(ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                Feed.notify(a,"Не удалось начать загрузку");
            }
        }
    }
}
