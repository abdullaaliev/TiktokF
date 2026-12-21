// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.you;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Build;
import android.view.*;
import android.view.animation.DecelerateInterpolator;
import android.widget.*;
import java.util.ArrayList;

/** Self-contained download UI. The host supplies only choices actually available for the video. */
public final class DownloadPanel {
    interface Choice { void choose(int index, int action); }
    static final int SAVE = 0, WHATSAPP = 1;
    private static final int MINT=0xff77ead2, INK=0xff0a2421, TEXT=0xfff8fbfb, MUTED=0xffbdc4ca;
    private static final int X=0, DOWNLOAD=1, CHAT=2, CHECK=3;
    private static final int MATCH=-1, WRAP=-2;
    private final Activity host;
    private final Dialog dialog;
    private final ArrayList<LinearLayout> rows=new ArrayList<>();
    private final Choice choice;
    private int selected;
    private boolean committed;

    private DownloadPanel(Activity a, Choice c) {
        host=a;
        choice=c;
        dialog=new Dialog(a, android.R.style.Theme_Material_Dialog_NoActionBar);
    }

    private static int px(Context c,float dp) {
        return Math.round(c.getResources().getDisplayMetrics().density*dp);
    }

    /** Anchor the 48dp hit area below search, respecting display cutouts and the new width after a fold. */
    public static void style(View button) {
        button.setContentDescription("Скачать видео");
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x55ffffff),
                new Glyph(DOWNLOAD,Color.WHITE,true),null));
        button.setFocusable(true);
        button.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> anchor(v));
        button.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            final View.OnLayoutChangeListener resize=(v,l,t,r,b,ol,ot,or,ob)->button.post(()->anchor(button));
            View parent;
            public void onViewAttachedToWindow(View v) {
                if (v.getParent() instanceof View) {
                    parent=(View)v.getParent();
                    parent.addOnLayoutChangeListener(resize);
                }
                v.post(()->anchor(v));
            }
            public void onViewDetachedFromWindow(View v){
                if(parent!=null) parent.removeOnLayoutChangeListener(resize);
                parent=null;
            }
        });
    }

    @SuppressWarnings("deprecation")
    private static void anchor(View v) {
        if(!(v.getParent() instanceof View) || v.getWidth()==0) return;
        View parent=(View)v.getParent();
        int[] origin=new int[2];
        parent.getLocationInWindow(origin);
        WindowInsets safe=parent.getRootWindowInsets();
        int top=0, right=0;
        if(safe!=null) {
            top=safe.getSystemWindowInsetTop();
            right=safe.getSystemWindowInsetRight();
            if(Build.VERSION.SDK_INT>=28 && safe.getDisplayCutout()!=null){
                top=Math.max(top,safe.getDisplayCutout().getSafeInsetTop());
                right=Math.max(right,safe.getDisplayCutout().getSafeInsetRight());
            }
        }
        int x=parent.getWidth()-Math.max(0,right)-v.getWidth()-px(v.getContext(),5);
        int y=Math.max(0,top-origin[1])+px(v.getContext(),55);
        // Prefer the actual search control when the host exposes an accessibility label.
        // Look only during layout of the control, never on a timer or on every video frame.
        ArrayList<View> matches=new ArrayList<>();
        View root=parent.getRootView();
        for(String word:new String[]{"Поиск","Search"}){
            root.findViewsWithText(matches,word,View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            if(!matches.isEmpty()) break;
        }
        for(View search:matches) {
            if(!search.isShown()||search.getWidth()<=0||search.getWidth()>px(v.getContext(),76)) continue;
            int[] where=new int[2];
            search.getLocationInWindow(where);
            int center=where[0]-origin[0]+search.getWidth()/2;
            int mid=where[1]-origin[1]+search.getHeight()/2;
            if(center<parent.getWidth()*.77f || mid<0 || mid>px(v.getContext(),115)) continue;
            x=Math.min(parent.getWidth()-v.getWidth()-right,center-v.getWidth()/2);
            y=Math.max(Math.max(0,top-origin[1]),mid+Math.max(px(v.getContext(),52),(search.getHeight()+v.getHeight())/2+px(v.getContext(),3))-v.getHeight()/2);
            break;
        }
        v.setX(Math.max(0,x));
        v.setY(Math.max(0,Math.min(y,parent.getHeight()-v.getHeight())));
    }

    public static Dialog show(Activity a,String[] titles,String[] details,Choice choice){
        if(a.isFinishing()||a.isDestroyed()||titles.length==0||details.length!=titles.length) return null;
        DownloadPanel panel=new DownloadPanel(a,choice);
        panel.open(titles,details);
        return panel.dialog;
    }

    private int dp(float d){return px(host,d);}
    private LinearLayout group(int orientation) {
        LinearLayout l=new LinearLayout(host);
        l.setOrientation(orientation);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    private TextView label(String text,int size,int color,boolean bold){
        TextView t=new TextView(host);
        t.setText(text);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setTypeface(Typeface.create(bold?"sans-serif-medium":"sans-serif",Typeface.NORMAL));
        t.setLetterSpacing(size>=20?-.028f:0f);
        return t;
    }
    private GradientDrawable box(int color,int radius,int border){
        GradientDrawable g=new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        if(border!=0) g.setStroke(Math.max(1,dp(.65f)),border);
        return g;
    }
    private Drawable touch(int color,int radius,int border){
        return new RippleDrawable(ColorStateList.valueOf(color==MINT?0x30000000:0x26ffffff),
                box(color,radius,border),box(Color.WHITE,radius,0));
    }
    private ImageView icon(int which,int color){
        ImageView i=new ImageView(host);
        i.setImageDrawable(new Glyph(which,color,false));
        i.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return i;
    }
    private LinearLayout.LayoutParams space(int w,int h,float weight,int start,int top){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(w,h,weight);
        p.setMargins(dp(start),dp(top),0,0);
        return p;
    }
    private void select(int value) {
        selected=value;
        for(int i=0;i<rows.size();i++){
            LinearLayout row=rows.get(i);
            boolean on=i==value;
            row.setSelected(on);
            row.setBackground(touch(on?0x253edead:0x0affffff,17,on?0x9e76e5cb:0));
            ((TextView)((LinearLayout)row.getChildAt(0)).getChildAt(0)).setTextColor(on?MINT:TEXT);
            row.getChildAt(1).setVisibility(on?View.VISIBLE:View.INVISIBLE);
        }
    }

    private LinearLayout action(int type, String text, int glyph, int tint){
        boolean primary=type==WHATSAPP;
        LinearLayout button=group(LinearLayout.HORIZONTAL);
        button.setGravity(Gravity.CENTER);
        button.setMinimumHeight(dp(54));
        button.setPadding(dp(8),dp(10),dp(8),dp(10));
        button.setBackground(touch(primary?MINT:0x19ffffff,20,primary?0:0x17ffffff));
        button.addView(icon(glyph,tint),dp(22),dp(22));
        TextView title=label(text,primary?17:16,primary?INK:TEXT,true);
        title.setGravity(Gravity.CENTER);
        button.addView(title,space(WRAP,WRAP,0,8,0));
        button.setFocusable(true);
        button.setContentDescription(text);
        button.setOnClickListener(v->{
            if(committed) return;
            committed=true;
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            dialog.dismiss();
            choice.choose(selected,type);
        });
        return button;
    }

    /** Keep the panel clear of the centre fold and follow an already open window. */
    static void present(Activity a,Dialog dialog,boolean actions) {
        View decor=a.getWindow().getDecorView();
        Window window=dialog.getWindow();
        Runnable fit=()->{
            if(!dialog.isShowing() || a.isFinishing() || a.isDestroyed()) return;
            int width=decor.getWidth();
            if(width<=0) return;
            boolean right=width>=px(a,840);
            WindowManager.LayoutParams p=window.getAttributes();
            int free=right ? width/2-px(a,26) : width-px(a,18);
            p.width=Math.max(1,Math.min(px(a,actions?474:380),free));
            p.height=WRAP;
            p.x=right ? px(a,12) : 0;
            p.gravity=right ? Gravity.CENTER_VERTICAL|Gravity.RIGHT
                    : actions && width<px(a,600) ? Gravity.CENTER_HORIZONTAL|Gravity.BOTTOM : Gravity.CENTER;
            window.setAttributes(p);
        };
        View.OnLayoutChangeListener resize=(v,l,t,r,b,ol,ot,or,ob)->{
            if(r-l!=or-ol || b-t!=ob-ot) decor.post(fit);
        };
        View.OnAttachStateChangeListener lifetime=new View.OnAttachStateChangeListener(){
            public void onViewAttachedToWindow(View ignored){}
            public void onViewDetachedFromWindow(View ignored){ dialog.dismiss(); }
        };
        dialog.setOnDismissListener(ignored->{
            decor.removeOnLayoutChangeListener(resize);
            decor.removeOnAttachStateChangeListener(lifetime);
            decor.removeCallbacks(fit);
        });
        dialog.show();
        decor.addOnAttachStateChangeListener(lifetime);
        decor.addOnLayoutChangeListener(resize);
        fit.run();
    }

    private void open(String[] labels,String[] details){
        boolean wide=host.getResources().getConfiguration().screenWidthDp>=600;
        Window w=dialog.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.setDimAmount(.42f);
        w.setGravity(wide?Gravity.CENTER:Gravity.BOTTOM);
        w.setWindowAnimations(0);
        dialog.setCanceledOnTouchOutside(true);
        dialog.setTitle("Скачать видео");
        LinearLayout card=group(LinearLayout.VERTICAL);
        card.setBackground(box(0xff191d23,28,0x33ffffff));
        card.setPadding(dp(18),dp(12),dp(18),dp(18));
        LinearLayout head=group(LinearLayout.HORIZONTAL);
        TextView title=label("Скачать видео",23,TEXT,true);
        title.setPadding(dp(3),dp(6),0,dp(6));
        head.addView(title,space(0,WRAP,1,0,0));
        ImageView close=icon(X,TEXT);
        close.setContentDescription("Закрыть");
        close.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        close.setPadding(dp(13),dp(13),dp(13),dp(13));
        close.setFocusable(true);
        close.setBackground(new InsetDrawable(touch(0x18ffffff,19,0),dp(6)));
        close.setOnClickListener(v->dialog.cancel());
        head.addView(close,dp(48),dp(48));
        card.addView(head,MATCH,WRAP);
        card.addView(label("Качество",14,MUTED,true),space(MATCH,WRAP,0,3,7));

        LinearLayout list=group(LinearLayout.VERTICAL);
        for(int i=0;i<labels.length;i++){
            int index=i;
            LinearLayout row=group(LinearLayout.HORIZONTAL);
            row.setMinimumHeight(dp(54));
            row.setPadding(dp(15),dp(10),dp(14),dp(10));
            TextView res=label(labels[i],17,TEXT,true);
            TextView hint=label(details[i],13,MUTED,false);
            LinearLayout text=new LinearLayout(host) {
                @Override protected void onMeasure(int w,int h) {
                    boolean wrap=res.getPaint().measureText(res.getText().toString())
                            +hint.getPaint().measureText(hint.getText().toString())+dp(15)>MeasureSpec.getSize(w);
                    int direction=wrap?VERTICAL:HORIZONTAL;
                    if(getOrientation()!=direction || hint.getLayoutParams().width==WRAP) {
                        setOrientation(direction);
                        hint.setGravity(wrap?Gravity.START:Gravity.END|Gravity.CENTER_VERTICAL);
                        hint.setLayoutParams(space(wrap?MATCH:0,WRAP,wrap?0:1,wrap?0:10,wrap?3:0));
                    }
                    super.onMeasure(w,h);
                }
            };
            text.setGravity(Gravity.CENTER_VERTICAL);
            text.addView(res,WRAP,WRAP);
            text.addView(hint,WRAP,WRAP);
            row.addView(text,space(0,WRAP,1,0,0));
            row.addView(icon(CHECK,MINT), space(dp(22),dp(22),0,10,0));
            row.setFocusable(true);
            row.setContentDescription(labels[i]+", "+details[i]);
            row.setOnClickListener(v->{
                if(selected!=index) v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                select(index);
            });
            rows.add(row);
            list.addView(row,space(MATCH,WRAP,0,0,i==0?0:6));
        }
        select(0);
        card.addView(list,space(MATCH,WRAP,0,0,10));
        card.addView(action(WHATSAPP,"Отправить в WhatsApp",CHAT,INK),space(MATCH,WRAP,0,0,18));
        card.addView(action(SAVE,"Сохранить в галерею",DOWNLOAD,MINT),space(MATCH,WRAP,0,0,10));
        ScrollView container=new ScrollView(host);
        container.setVerticalScrollBarEnabled(false);
        container.setClipToPadding(false);
        container.setPadding(dp(5),dp(12),dp(5),dp(14));
        container.addView(card,new ScrollView.LayoutParams(MATCH,WRAP));
        dialog.setContentView(container);
        present(host,dialog,true);
        if(Build.VERSION.SDK_INT>=31 && host.getWindowManager().isCrossWindowBlurEnabled()){
            w.setBackgroundDrawable(box(0x01000000,28,0));
            w.setBackgroundBlurRadius(dp(24));
            card.setBackground(box(0xfa191d23,28,0x40ffffff));
        }
        if(Build.VERSION.SDK_INT<26 || ValueAnimator.areAnimatorsEnabled()){
            card.setAlpha(.45f);
            card.setTranslationY(dp(wide?6:20));
            card.animate().alpha(1).translationY(0).setDuration(210)
                    .setInterpolator(new DecelerateInterpolator(1.7f)).start();
        }
    }

    private static final class Glyph extends Drawable {
        final int shape,color;
        final boolean disc;
        final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        Glyph(int s,int c,boolean d){shape=s;color=c;disc=d;}
        public void draw(Canvas c) {
            Rect r=getBounds();
            float k=Math.min(r.width(),r.height())/(disc?48f:24f);
            c.save();
            c.translate(r.exactCenterX(),r.exactCenterY());
            c.scale(k,k);
            pen.setStrokeJoin(Paint.Join.ROUND);
            pen.setStrokeCap(Paint.Cap.ROUND);
            if(disc){
                pen.setStyle(Paint.Style.FILL); pen.setColor(0x990c1219);
                c.drawCircle(0,0,20,pen);
                pen.setStyle(Paint.Style.STROKE); pen.setColor(0x50ffffff); pen.setStrokeWidth(.8f);
                c.drawCircle(0,0,20,pen);
            }
            c.translate(-12,-12);
            pen.setStyle(Paint.Style.STROKE);
            pen.setColor(color); pen.setStrokeWidth(disc?2.2f:2);
            Path p=new Path();
            switch(shape){
                case DOWNLOAD:
                    c.drawLine(12,3,12,15,pen);
                    p.moveTo(6.5f,10); p.lineTo(12,15.5f); p.lineTo(17.5f,10);
                    p.moveTo(3,16);p.lineTo(3,18);p.quadTo(3,21,6,21);p.lineTo(18,21);p.quadTo(21,21,21,18);p.lineTo(21,16);break;
                case X: c.drawLine(6,6,18,18,pen);c.drawLine(6,18,18,6,pen);break;
                case CHECK: p.moveTo(4,12);p.lineTo(9.5f,17.5f);p.lineTo(20,6);pen.setStrokeWidth(2.6f);break;
                case CHAT:
                    p.moveTo(3,21);p.lineTo(4.2f,16.3f);p.cubicTo(.2f,8,7.3f,1,14,2.7f);
                    p.cubicTo(25,5,23,21.5f,11.8f,21);p.quadTo(9,21,7.5f,19.8f);p.close();
                    p.moveTo(8,8.5f);p.quadTo(8.7f,14,15.5f,16);p.lineTo(17,14.4f);
                    p.moveTo(8,8.5f);p.lineTo(9.5f,7);break;
            }
            c.drawPath(p,pen);
            c.restore();
        }
        public void setAlpha(int a){pen.setAlpha(a);}
        public void setColorFilter(ColorFilter f){pen.setColorFilter(f);}
        public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
}
