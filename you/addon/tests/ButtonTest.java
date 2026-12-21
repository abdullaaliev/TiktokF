// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.button.test;

import android.app.Dialog;
import android.app.Instrumentation;
import android.content.Intent;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import dev.tiktokf.you.YouButton;
import java.util.concurrent.atomic.AtomicReference;

public final class ButtonTest extends Instrumentation {
    private Sample host;
    private View arrow;
    private int count;
    private void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        count++;
    }
    @Override public void onCreate(Bundle arguments) {super.onCreate(arguments); start();}
    private void ui(Runnable run) {
        AtomicReference<Throwable> problem = new AtomicReference<>();
        runOnMainSync(() -> {try {run.run();} catch (Throwable t) {problem.set(t);}});
        waitForIdleSync();
        if(problem.get()!=null) throw new AssertionError(problem.get());
    }
    private static View find(View root,String name) {
        if (name.equals(root.getContentDescription())) return root;
        if (root instanceof ViewGroup) {
            ViewGroup parent=(ViewGroup)root;
            for(int i=0;i<parent.getChildCount();i++){
                View child=find(parent.getChildAt(i),name);
                if(child!=null)return child;
            }
        }
        return null;
    }
    private Dialog panel() {
        try {
            java.lang.reflect.Field field=YouButton.class.getDeclaredField("dialog");
            field.setAccessible(true);
            return (Dialog)field.get(host.control);
        } catch (ReflectiveOperationException e) {throw new AssertionError(e);}
    }
    private void open() {
        ui(()->check(arrow.isShown() && arrow.performClick(),"Open"));
        ui(()->check(panel()!=null && panel().isShowing(),"Panel visible"));
    }
    private void press(String label) {
        ui(()->{
            View item=find(panel().getWindow().getDecorView(),label);
            check(item!=null && item.performClick(),label);
        });
    }
    private void share() {open(); press("До 720p, Компактное"); press("Отправить в WhatsApp");}
    private void checkGalleryWidth(String expected) throws Exception {
        MediaMetadataRetriever meta = new MediaMetadataRetriever();
        try {
            meta.setDataSource(host,host.uri);
            check(expected.equals(meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)),"Saved MP4");
        } finally {meta.release();}
    }
    private void position(){
        int[] top=new int[2], bottom=new int[2];
        host.search.getLocationInWindow(top);arrow.getLocationInWindow(bottom);
        check(Math.abs(top[0]+host.search.getWidth()/2-bottom[0]-arrow.getWidth()/2)<=1,"Search centre");
        check(bottom[1]>top[1]+host.search.getHeight(),"Below search");
    }
    private void scenario() throws Exception {
        ui(()->host.attach());
        ui(()->{
            arrow=find(host.layer,"Скачать видео");
            check(arrow!=null && arrow.isShown(),"Button attached");
            position();
            host.search.setTranslationX(-32);
        });
        ui(()->position());
        open(); press("До 720p, Компактное"); press("Сохранить в галерею");
        check(host.saves==1 && "medium".equals(host.saved) && host.sent.isEmpty(),"Single save");
        checkGalleryWidth("720");
        share();
        check(host.prepares==1 && "medium".equals(host.requested),"Share selected quality");
        host.callback.ready(host.uri); host.callback.ready(host.uri);
        waitForIdleSync();
        check(host.sent.size()==1 && host.saves==1,"One intent for duplicate callback");
        Intent send=host.sent.get(0);
        check("com.whatsapp".equals(send.getPackage()) && "video/mp4".equals(send.getType()),"MP4 to WhatsApp");
        check(send.getFlags()==Intent.FLAG_GRANT_READ_URI_PERMISSION && !send.hasExtra(Intent.EXTRA_TEXT),"Read only");
        check(host.uri.equals(send.getParcelableExtra(Intent.EXTRA_STREAM))
            && host.uri.equals(send.getClipData().getItemAt(0).getUri()),"Stream and ClipData");
        host.fallback=true;
        share(); host.callback.ready(host.uri);waitForIdleSync();
        check(host.sent.size()==3 && "com.whatsapp.w4b".equals(host.sent.get(2).getPackage()),"Business fallback");
        share(); YouButton.Result stale=host.callback;
        ui(()->host.bind());
        check(host.task.isCanceled(),"Old item cancelled");
        stale.ready(host.uri);waitForIdleSync();
        check(host.sent.size()==3,"Stale video rejected");
        share(); host.callback.ready(Uri.parse("https://example.invalid/x.mp4"));waitForIdleSync();
        check(host.sent.size()==3,"Remote URL rejected");
        share(); ui(()->host.share=false);host.callback.ready(host.uri);waitForIdleSync();
        check(host.sent.size()==3,"Share permission withdrawn");
        int n=host.prepares;
        share();check(host.prepares==n,"No preparation when sharing is disabled");
        open(); ui(()->host.download=false); press("Сохранить в галерею");
        check(host.saves==1,"Download permission withdrawn");
        ui(()->{host.bind();check(!arrow.isShown(),"Hidden when forbidden");host.download=true;host.bind();});
        ui(()->host.search.setVisibility(View.INVISIBLE));
        ui(()->check(!arrow.isShown(),"Search hidden"));
        ui(()->host.search.setVisibility(View.VISIBLE));
        open(); ui(()->host.control.clear());
        ui(()->check(panel()==null && !arrow.isShown(),"Pause dismisses panel"));
        ui(()->{host.share=true; host.bind();});
        open(); press("Сохранить в галерею");
        check(host.saves==2 && "high".equals(host.saved),"Original is selected by default");
        checkGalleryWidth("1080");
        share();
        check(host.prepares==n+1 && !host.task.isCanceled(),"Share in progress at close");
        ui(()->{host.control.close();host.control.close();});
        host.callback.ready(host.uri);waitForIdleSync();
        check(host.sent.size()==3 && host.task.isCanceled(),"Closed screen rejects result");
        ui(()->check(find(host.layer,"Скачать видео")==null,"Button removed"));
    }
    @Override public void onStart() {
        Bundle result = new Bundle();
        int code=0;
        try {
            host=(Sample)startActivitySync(new Intent(getTargetContext(),Sample.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            waitForIdleSync();
            scenario();
            result.putString("button","passed "+count);
            code=-1;
        } catch (Throwable problem) {result.putString("problem",android.util.Log.getStackTraceString(problem));}
        finally {
            if(host!=null)ui(()->host.finish());
            finish(code,result);
        }
    }
}
