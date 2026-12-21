// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.you;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.concurrent.*;

/** Foreground transfer started only after selecting a destination. */
final class Transfer implements Fetch.Progress,View.OnAttachStateChangeListener {
    private static final ExecutorService io=Executors.newSingleThreadExecutor();
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static Transfer running;
    private final Activity a;
    private final VideoSource video;
    private final int cap;
    private final boolean share;
    private final Dialog dialog;
    private final TextView title;
    private final ProgressBar bar;
    private final View decor;
    private volatile boolean cancelled;
    private volatile Thread worker;
    private String phase;
    private int last=-2;

    static void start(Activity a,VideoSource video,int cap,boolean share) {
        if(a.isFinishing() || a.isDestroyed()) return;
        if(running!=null) {
            Toast.makeText(a,"Загрузка уже идёт",Toast.LENGTH_SHORT).show();
            return;
        }
        if(!share && Build.VERSION.SDK_INT<29) {
            Toast.makeText(a,"Для сохранения в галерею нужен Android 10 или новее",Toast.LENGTH_LONG).show();
            return;
        }
        Transfer task=new Transfer(a,video,cap,share);
        DownloadPanel.present(a,task.dialog,false);
        task.decor.addOnAttachStateChangeListener(task);
        running=task;
        io.execute(task::execute);
    }
    private int dp(int n) { return Math.round(n*a.getResources().getDisplayMetrics().density); }
    private Transfer(Activity host,VideoSource source,int shortEdge,boolean toChat) {
        a=host;
        video=source;
        cap=shortEdge;
        share=toChat;
        decor=a.getWindow().getDecorView();
        dialog=new Dialog(a,android.R.style.Theme_Material_Dialog_NoActionBar);
        dialog.setCanceledOnTouchOutside(false);
        dialog.setOnCancelListener(ignored->cancel());
        dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        dialog.getWindow().setDimAmount(.4f);
        LinearLayout card=new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(24),dp(22),dp(24),dp(10));
        GradientDrawable bg=new GradientDrawable();
        bg.setCornerRadius(dp(24));
        bg.setColor(0xff1b1e24);
        card.setBackground(bg);
        title=new TextView(a);
        title.setText("Скачиваем видео");
        title.setTextColor(Color.WHITE);
        title.setTextSize(18);
        title.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        card.addView(title,-1,-2);
        bar=new ProgressBar(a,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setIndeterminate(true);
        ColorStateList mint=ColorStateList.valueOf(0xff77ead2);
        bar.setProgressTintList(mint);
        bar.setIndeterminateTintList(mint);
        card.addView(bar,-1,dp(36));
        TextView cancel=new TextView(a);
        cancel.setText("Отменить");
        cancel.setTextColor(mint);
        cancel.setTextSize(16);
        cancel.setMinHeight(dp(48));
        cancel.setFocusable(true);
        cancel.setGravity(Gravity.CENTER);
        cancel.setOnClickListener(v->dialog.cancel());
        card.addView(cancel,-1,-2);
        dialog.setContentView(card);
    }
    public void onViewAttachedToWindow(View v) {}
    public void onViewDetachedFromWindow(View v) { cancel(); }
    private void cancel() {
        cancelled=true;
        Thread w=worker;
        if(w!=null) w.interrupt();
        releaseUi();
    }
    private void releaseUi() {
        if(running==this) running=null;
        decor.removeOnAttachStateChangeListener(this);
        if(dialog.isShowing()) dialog.dismiss();
    }
    @Override public void check() throws InterruptedIOException {
        if(cancelled || Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }
    private void phase(String label) {
        phase=label;
        last=-2;
        update(-1);
    }
    @Override public void update(int value) {
        if(last==value) return;
        last=value;
        String name=phase;
        main.post(()->{
            if(cancelled || running!=this) return;
            title.setText(value<0?name:name+"  ·  "+value+"%");
            bar.setIndeterminate(value<0);
            if(value>=0) bar.setProgress(value);
        });
    }
    private void execute() {
        worker=Thread.currentThread();
        File original=null,smaller=null,keep=null;
        String problem="Не удалось скачать видео. Проверьте соединение";
        try {
            check();
            Context app=a.getApplicationContext();
            File dir=VideoFile.folder(app);
            original=VideoFile.fresh(dir);
            smaller=VideoFile.fresh(dir);
            phase("Скачиваем видео");
            Fetch.get(video.urls,original,this);
            check();
            problem="Не удалось изменить размер. Выберите «Исходное»";
            phase(cap==0?"Проверяем видео":"Готовим видео до "+cap+"p");
            File selected=Resize.prepare(original,smaller,cap,this);
            check();
            if(share) keep=selected;
            else {
                problem="Не удалось сохранить файл в галерее";
                phase("Сохраняем в галерею");
                VideoFile.save(app,selected,this);
            }
            problem=null;
        } catch(Fetch.NoSpace space) { problem="Освободите место на телефоне"; }
        catch(Fetch.TooLarge size) { problem="Файл больше 1 ГБ"; }
        catch(Fetch.Unavailable | VideoFile.Invalid denied) {
            problem="Файл недоступен. Откройте ролик заново";
        } catch(Exception | LinkageError failure) { /* Show only the safe phase description. */ }
        finally {
            worker=null;
            if(original!=null && original!=keep) original.delete();
            if(smaller!=null && smaller!=keep) smaller.delete();
            File file=keep;
            String message=problem;
            main.post(()->finish(file,message));
        }
    }
    private void finish(File file,String problem) {
        boolean visible=dialog.isShowing() && dialog.getWindow().getDecorView().hasWindowFocus();
        releaseUi();
        if(cancelled || a.isDestroyed() || a.isFinishing() || !decor.isAttachedToWindow()) {
            if(file!=null) file.delete();
            return;
        }
        String note=problem;
        if(problem==null && file!=null) {
            if(!visible) {
                file.delete();
                Toast.makeText(a,"Чтобы открыть WhatsApp, оставьте видео на экране",Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                if(VideoFile.whatsapp(a,file)) return;
                note="WhatsApp не найден. Можно сохранить видео в галерею";
            } catch(ReflectiveOperationException | RuntimeException | LinkageError failure) {
                note="Не удалось открыть WhatsApp";
            }
            file.delete();
        }
        Toast.makeText(a,note==null?"Видео сохранено в галерее · TikTok":note,Toast.LENGTH_LONG).show();
    }
}
