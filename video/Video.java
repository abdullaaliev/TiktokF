// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.video;

import android.app.*;
import android.content.*;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.*;
import android.widget.*;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class Video extends Activity {
    private static final int PICK=41, OPEN=42;
    private static final int BG=0xff0e1619, PANEL=0xff1a282b, MINT=0xff79ecd0,
            TEXT=0xfff2fbf9, MUTED=0xffb5c9cb, DARK=0xff0a3330;
    private static final String WA="com.whatsapp", WAB="com.whatsapp.w4b";
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private LinearLayout column;
    private boolean busy, quick, waiting, linkOnly, saved, fromPicker;
    private String link, notice, work;
    private Media video;
    private int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
    private boolean closed(){return isFinishing()||isDestroyed();}

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        Intent i=getIntent();
        quick=VideoTile.PICK.equals(i.getAction());
        if(state!=null){
            waiting=state.getBoolean("waiting");
            quick=state.getBoolean("quick");
            linkOnly=state.getBoolean("linkOnly");
            fromPicker=state.getBoolean("picker");
            link=TikTokLink.from(state.getString("link"));
            String previous=state.getString("sample");
            if(previous!=null && !waiting){quick=false;load(Uri.parse(previous));return;}
            render();return;
        }
        if(Intent.ACTION_SEND.equals(i.getAction())){
            Uri selected=null;
            try{
                if("text/plain".equals(i.getType())){
                    linkOnly=true;
                    CharSequence body=i.getCharSequenceExtra(Intent.EXTRA_TEXT);
                    if(body!=null && body.length()<=8192)link=TikTokLink.from(body.toString());
                }else if(i.getType()!=null && i.getType().startsWith("video/")){
                    selected=i.getParcelableExtra(Intent.EXTRA_STREAM);
                    if(selected==null && i.getClipData()!=null && i.getClipData().getItemCount()==1)
                        selected=i.getClipData().getItemAt(0).getUri();
                }
            }catch(RuntimeException invalid){selected=null;}
            if(Media.content(selected)){load(selected);return;}
            if(!linkOnly)notice="Не удалось получить видео. Выберите файл на телефоне.";
        }
        render();
        if(quick)pick();
    }
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);
        state.putBoolean("quick",quick);state.putBoolean("waiting",waiting);
        state.putBoolean("linkOnly",linkOnly);state.putBoolean("picker",fromPicker);
        state.putString("link",link);
        if(video!=null)state.putString("sample",video.uri.toString());
    }
    @Override public void onConfigurationChanged(Configuration config){
        super.onConfigurationChanged(config);render();
    }
    @Override protected void onDestroy(){io.shutdownNow();super.onDestroy();}
    private void pick(){
        if(waiting||busy)return;
        notice=null;
        if(Build.VERSION.SDK_INT>=33){
            try{
                waiting=true;
                startActivityForResult(new Intent(MediaStore.ACTION_PICK_IMAGES).setType("video/*")
                    .putExtra(Intent.EXTRA_LOCAL_ONLY,true),PICK);return;
            }catch(ActivityNotFoundException | SecurityException noPicker){waiting=false;}
        }
        files();
    }
    private void files(){
        if(waiting||busy)return;
        try{
            waiting=true;
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("video/*")
                .putExtra(Intent.EXTRA_LOCAL_ONLY,true).addCategory(Intent.CATEGORY_OPENABLE),OPEN);
        }catch(ActivityNotFoundException | SecurityException e){
            waiting=false;quick=false;notice="Откройте видео в галерее и выберите «Поделиться → TiktokF Видео».";render();
        }
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=PICK && request!=OPEN)return;
        waiting=false;
        if(result!=RESULT_OK || data==null){
            if(quick)finish();else render();
            return;
        }
        fromPicker=true;
        load(data.getData());
    }
    private void load(Uri uri){
        if(busy)return;
        busy=true;work="Открываю видео";notice=null;saved=false;video=null;render();
        io.execute(()->{
            Media value;
            try{value=Media.open(getContentResolver(),uri);}
            catch(IOException|RuntimeException invalid){value=null;}
            Media result=value;
            runOnUiThread(()->{
                if(closed())return;
                busy=false;video=result;
                boolean directly=quick;
                quick=false;
                if(video==null)notice="Не удалось прочитать ролик. Выберите доступный видеофайл на телефоне.";
                render();
                if(directly && video!=null)whatsApp(false);
            });
        });
    }
    private void save(){
        if(busy||video==null||saved)return;
        busy=true;work="Сохраняю копию";notice=null;
        Media current=video;
        render();
        io.execute(()->{
            boolean ok=true;
            try{current.save(getContentResolver());}catch(IOException|RuntimeException e){ok=false;}
            boolean done=ok;
            runOnUiThread(()->{
                if(closed())return;
                busy=false;saved=done;
                notice=saved?"Копия сохранена в «Видео → TiktokF».":"Не удалось сохранить копию. Проверьте память и доступ к видео.";
                render();
            });
        });
    }
    private boolean sendTo(String packageName,boolean document){
        try{startActivity(video.send(packageName,document));return true;}
        catch(ActivityNotFoundException | SecurityException unavailable){return false;}
    }
    private void whatsApp(boolean document){
        if(busy || video==null)return;
        if(!sendTo(WA,document) && !sendTo(WAB,document)){
            notice=document?"WhatsApp не принял документ. Попробуйте отправить как видео."
                    :"WhatsApp и WhatsApp Business недоступны. Выберите другое приложение.";
            render();
        }
    }
    private void more(){
        if(busy || video==null)return;
        try{startActivity(Intent.createChooser(video.send(null,false),"Отправить видео"));}
        catch(ActivityNotFoundException | SecurityException e){
            notice="Выберите видео ещё раз и проверьте приложения для отправки.";render();
        }
    }
    private void you(){
        if(link==null)return;
        try{
            startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(link))
                    .setPackage("com.zhiliaoapp.musically").addCategory(Intent.CATEGORY_BROWSABLE));
        }catch(ActivityNotFoundException | SecurityException unavailable){
            notice="Вернитесь к ролику в TikTok и нажмите «Поделиться → Сохранить видео».";render();
        }
    }
    private void tile(){
        if(Build.VERSION.SDK_INT>=33)try{
            StatusBarManager manager=getSystemService(StatusBarManager.class);
            manager.requestAddTileService(new ComponentName(this,VideoTile.class),getString(R.string.tile),
                Icon.createWithResource(this,R.drawable.plane),getMainExecutor(),result->{
                    if(closed())return;
                    if(result==StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ||
                            result==StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED)
                        notice="«Видео в WhatsApp» есть в быстрых настройках. Нажмите плитку после сохранения ролика.";
                    else notice="Плитку можно добавить через редактирование быстрых настроек Android.";
                    render();
                });
            return;
        }catch(RuntimeException unsupported){}
        notice="Откройте шторку, нажмите карандаш и добавьте «Видео в WhatsApp».";render();
    }

    private GradientDrawable shape(int color,int radius){
        GradientDrawable g=new GradientDrawable();
        g.setCornerRadius(dp(radius));g.setColor(color);return g;
    }
    private TextView text(LinearLayout parent,String title,int size,int color,int top,boolean bold){
        TextView t=new TextView(this);
        t.setText(title);t.setTextSize(size);t.setTextColor(color);
        t.setIncludeFontPadding(false);t.setLineSpacing(dp(2),1f);
        t.setTypeface(Typeface.create(bold?"sans-serif-medium":"sans-serif",Typeface.NORMAL));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin=dp(top);parent.addView(t,lp);return t;
    }
    private void button(String title,boolean primary,Runnable action){
        Button b=new Button(this);b.setText(title);b.setAllCaps(false);
        b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        b.setTextSize(16);b.setMinHeight(dp(54));b.setPadding(dp(14),dp(13),dp(14),dp(13));
        b.setTextColor(primary?DARK:MINT);b.setElevation(0);b.setStateListAnimator(null);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x388beed9),
                shape(primary?MINT:PANEL,18),null));
        b.setOnClickListener(v->action.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin=dp(primary?22:10);column.addView(b,lp);
    }
    private void linkButton(String title,Runnable action){
        Button b=new Button(this);b.setText(title);b.setTextSize(14);b.setAllCaps(false);
        b.setMinHeight(dp(48));b.setPadding(dp(8),dp(12),dp(8),dp(12));b.setElevation(0);
        b.setStateListAnimator(null);b.setTextColor(MUTED);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x248beed9),shape(0x00000000,16),null));
        b.setOnClickListener(v->action.run());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin=dp(4);column.addView(b,lp);
    }
    private void identity(){
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);
        column.addView(row,new LinearLayout.LayoutParams(-1,-2));
        ImageView mark=new ImageView(this);mark.setImageResource(R.drawable.plane);
        mark.setBackground(shape(0xff193d38,13));mark.setColorFilter(MINT);
        mark.setPadding(dp(9),dp(9),dp(9),dp(9));row.addView(mark,dp(39),dp(39));
        TextView name=text(row,"TiktokF   /   Видео",15,MINT,0,true);
        name.setPadding(dp(12),0,0,0);
    }
    private void preview(){
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12),dp(12),dp(12),dp(12));row.setBackground(shape(0xff162326,20));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(19);
        column.addView(row,lp);
        ImageView frame=new ImageView(this);
        frame.setBackground(shape(0xff24433f,12));frame.setClipToOutline(true);
        if(video.image!=null){
            frame.setImageBitmap(video.image);frame.setScaleType(ImageView.ScaleType.CENTER_CROP);
        }else{
            frame.setImageResource(R.drawable.plane);frame.setColorFilter(MINT);
            frame.setPadding(dp(15),dp(15),dp(15),dp(15));
        }
        row.addView(frame,dp(62),dp(82));
        LinearLayout meta=new LinearLayout(this);meta.setOrientation(LinearLayout.VERTICAL);
        meta.setPadding(dp(14),0,0,0);row.addView(meta,new LinearLayout.LayoutParams(0,-2,1));
        text(meta,video.mime.substring(6).toUpperCase(java.util.Locale.ROOT)+"   ·   Без перекодирования",13,MINT,0,true);
        text(meta,video.description,15,TEXT,8,true);
    }
    private void render(){
        if(closed())return;
        ScrollView root=new ScrollView(this);root.setFillViewport(true);root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),
                    i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());
            return i;
        });
        FrameLayout center=new FrameLayout(this);root.addView(center,new ScrollView.LayoutParams(-1,-2));
        column=new LinearLayout(this);column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(24),dp(26),dp(24),dp(24));
        int width=Math.min(dp(510),getResources().getDisplayMetrics().widthPixels);
        center.addView(column,new FrameLayout.LayoutParams(width,-2,Gravity.CENTER));
        identity();
        String title=busy?work:video!=null?"Куда отправить?":linkOnly?"Пришла ссылка":"Видео в WhatsApp";
        TextView heading=text(column,title,29,TEXT,18,true);
        heading.setLetterSpacing(-.025f);heading.setAccessibilityHeading(true);
        if(busy){
            ProgressBar p=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
            p.setIndeterminate(true);
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(10));lp.topMargin=dp(23);
            column.addView(p,lp);
        }else if(video==null){
            if(linkOnly)text(column,"В ссылке нет видеофайла. В TikTok You откройте «Поделиться → Сохранить видео», затем выберите ролик здесь.",16,MUTED,11,false);
            else text(column,"В TikTok You нажмите «Поделиться → Сохранить видео». Выберите качество и откройте здесь сохранённый ролик.",16,MUTED,11,false);
            if(notice!=null)text(column,notice,15,MINT,15,false);
            button("Выбрать видео",true,this::pick);
            if(link!=null)button("Открыть ролик в TikTok",false,this::you);
            if(Build.VERSION.SDK_INT>=33)linkButton("Выбрать из файлов",this::files);
            LinearLayout tileInfo=new LinearLayout(this);tileInfo.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams info=new LinearLayout.LayoutParams(-1,-2);info.topMargin=dp(12);
            tileInfo.setBackground(shape(0xff142224,18));
            tileInfo.setPadding(dp(17),dp(15),dp(17),dp(15));column.addView(tileInfo,info);
            text(tileInfo,"Быстрая отправка",16,TEXT,0,true);
            text(tileInfo,"Кнопка в шторке откроет выбор видео, а затем список чатов WhatsApp.",14,MUTED,6,false);
            button("Добавить в шторку",false,this::tile);
            text(column,"Доступ только к выбранному видео",13,MUTED,16,false).setGravity(Gravity.CENTER);
        }else{
            preview();
            if(notice!=null)text(column,notice,15,MINT,13,false);
            button("Отправить в WhatsApp",true,()->whatsApp(false));
            button("В WhatsApp как документ",false,()->whatsApp(true));
            if(!saved)button(fromPicker?"Сохранить копию в галерее":"Сохранить в галерее",false,this::save);
            button("Другие приложения",false,this::more);
            linkButton("Выбрать другое видео",this::pick);
            text(column,"Чат и отправку вы подтверждаете сами. WhatsApp может сжимать видео.",13,MUTED,7,false);
        }
        setContentView(root);
    }
}
