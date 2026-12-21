// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.button.test;

import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.MediaStore;
import android.view.*;
import android.widget.FrameLayout;
import android.widget.TextView;
import dev.tiktokf.you.YouButton;
import java.io.*;
import java.util.ArrayList;

/** Offline fixture. Only the file this activity creates is read or deleted. */
public final class Sample extends Activity implements YouButton.Clip {
    final YouButton.Quality hd = new YouButton.Quality("high","Исходное","1080p");
    final YouButton.Quality sd = new YouButton.Quality("medium","До 720p","Компактное");
    final ArrayList<Intent> sent = new ArrayList<>();
    boolean download = true, share = true, fallback;
    int saves, prepares;
    String saved, requested;
    FrameLayout layer;
    View search;
    YouButton control;
    CancellationSignal task;
    YouButton.Result callback;
    Uri uri;
    final ArrayList<Uri> owned = new ArrayList<>();
    private int px(int n) {return Math.round(getResources().getDisplayMetrics().density*n);}
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        layer = new FrameLayout(this);
        layer.setBackgroundColor(0xff101719);
        TextView header = new TextView(this);
        header.setText("Тестовый ролик");
        header.setTextSize(17);
        header.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams label = new FrameLayout.LayoutParams(-1,px(48),Gravity.TOP);
        label.topMargin = px(36);
        layer.addView(header,label);
        android.widget.ImageView glass = new android.widget.ImageView(this);
        glass.setImageResource(android.R.drawable.ic_menu_search);
        glass.setContentDescription("Поиск");
        glass.setPadding(px(7),px(7),px(7),px(7));
        search = glass;
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(px(48),px(48),Gravity.TOP|Gravity.RIGHT);
        p.topMargin = px(36);
        p.rightMargin = px(16);
        layer.addView(search,p);
        setContentView(layer);
    }
    void attach() {control = new YouButton(this,layer,search); bind();}
    void bind() {control.bind(this,hd,sd);}
    @Override public boolean canDownload() {return download;}
    @Override public boolean canShare() {return share;}
    @Override public void save(String key) {
        saved=key;
        saves++;
        // Simulate an existing gallery downloader using only a synthetic video.
        ContentValues values = new ContentValues();
        values.put(MediaStore.Video.Media.DISPLAY_NAME, "YouButtonFixture-"+System.nanoTime()+".mp4");
        values.put(MediaStore.Video.Media.MIME_TYPE,"video/mp4");
        values.put(MediaStore.Video.Media.RELATIVE_PATH,"Movies/TiktokF-test");
        values.put(MediaStore.Video.Media.IS_PENDING,1);
        ContentResolver resolver = getContentResolver();
        uri=resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),values);
        if (uri==null) throw new AssertionError("No MediaStore entry");
        owned.add(uri);
        try (InputStream in=getAssets().open(key+".mp4"); OutputStream out=resolver.openOutputStream(uri)) {
            byte[] b=new byte[16384]; int n;
            while ((n=in.read(b))!=-1) out.write(b,0,n);
        } catch (IOException e) { throw new AssertionError(e); }
        values.clear();
        values.put(MediaStore.Video.Media.IS_PENDING,0);
        if (resolver.update(uri,values,null,null)!=1) throw new AssertionError("MediaStore update");
    }
    @Override public void prepare(String key,CancellationSignal cancellation,YouButton.Result result) {
        prepares++; requested=key; task=cancellation; callback=result;
    }
    @Override public void startActivity(Intent request) {
        // Intercept before Android dispatch. A real messaging app must never be launched.
        if (!Intent.ACTION_SEND.equals(request.getAction())) throw new AssertionError("Unexpected intent");
        sent.add(request);
        if (fallback && "com.whatsapp".equals(request.getPackage())) throw new ActivityNotFoundException();
    }
    @Override protected void onDestroy() {
        if (control!=null) control.close();
        for (Uri created:owned) getContentResolver().delete(created,null,null);
        super.onDestroy();
    }
}
