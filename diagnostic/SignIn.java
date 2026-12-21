// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.check;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Offline walkthrough. Only the chosen app handles sign-in. */
public final class SignIn extends Activity {
    private static final int PAPER=0xff101719, WHITE=0xfff3fbf9, MINT=0xff79ead3,
            MUTED=0xffb3c5c6, SELECTED=0xff1d3836, SECONDARY=0xff203032;
    private static final int FILL=ViewGroup.LayoutParams.MATCH_PARENT, WRAP=ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final String STATE="option";
    private final SignInOptions[] options=SignInOptions.values();
    private final View[] rows=new View[options.length];
    private SignInOptions selected=SignInOptions.FRIENDS;
    private ScrollView scroll;
    private LinearLayout list, layout, detail;
    private TextView error;
    private boolean wide, adjacent, expanded, requestedPair;
    private int width;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        if(saved!=null){
            selected=SignInOptions.restore(saved.getInt(STATE));
            expanded=saved.getBoolean("expanded");
            requestedPair=saved.getBoolean("pair");
        }
        render();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt(STATE,selected.ordinal());
        out.putBoolean("expanded",expanded);
        out.putBoolean("pair",requestedPair);
    }

    @Override public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        render();
    }

    @Override public void onMultiWindowModeChanged(boolean inMulti,Configuration c) {
        super.onMultiWindowModeChanged(inMulti,c);
        if(!inMulti)requestedPair=false;
        render();
    }

    private int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
    private LinearLayout box(int direction) {
        LinearLayout l=new LinearLayout(this);
        l.setOrientation(direction);
        return l;
    }
    private static LinearLayout.LayoutParams lp(int w,int h,int top) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(w,h);
        p.topMargin=top;
        return p;
    }
    private TextView type(String value,int sp,int color,boolean medium) {
        TextView t=new TextView(this);
        t.setText(value);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        t.setLineSpacing(dp(2),1);
        t.setTypeface(Typeface.create(medium?"sans-serif-medium":"sans-serif",Typeface.NORMAL));
        return t;
    }
    private TextView line(LinearLayout parent,String text,int sp,int color,int gap,boolean medium){
        TextView t=type(text,sp,color,medium);
        parent.addView(t,lp(FILL,WRAP,dp(gap)));
        return t;
    }
    private RippleDrawable surface(int color,int radius) {
        GradientDrawable bg=new GradientDrawable(),mask=new GradientDrawable();
        bg.setColor(color);bg.setCornerRadius(dp(radius));
        mask.setColor(0xffffffff);mask.setCornerRadius(dp(radius));
        return new RippleDrawable(ColorStateList.valueOf(0x3985bbac),bg,mask);
    }
    private void interact(View view,View.OnClickListener action){
        view.setOnClickListener(action);
        view.setFocusable(true);
        view.setAccessibilityDelegate(new View.AccessibilityDelegate(){
            @Override public void onInitializeAccessibilityNodeInfo(View v,AccessibilityNodeInfo info){
                super.onInitializeAccessibilityNodeInfo(v,info);
                info.setClassName(Button.class.getName());
            }
        });
    }
    private void button(String text,boolean primary,View.OnClickListener listener){
        TextView b=line(detail,text,16,primary?PAPER:MINT,primary?20:9,true);
        b.setMinHeight(dp(52));b.setGravity(Gravity.CENTER);
        b.setPadding(dp(13),dp(12),dp(13),dp(12));
        b.setBackground(surface(primary?MINT:SECONDARY,16));
        interact(b,listener);
    }

    private void render() {
        Configuration cfg=getResources().getConfiguration();
        width=cfg.screenWidthDp;
        wide=SignInOptions.wide(width,cfg.fontScale);
        if(wide)expanded=true;
        adjacent=SignInOptions.maySplit(Build.VERSION.SDK_INT,width,isInMultiWindowMode());
        scroll=new ScrollView(this);
        scroll.setFillViewport(true);scroll.setBackgroundColor(PAPER);
        scroll.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),
                    i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;
        });
        FrameLayout center=new FrameLayout(this);
        scroll.addView(center,new ScrollView.LayoutParams(FILL,WRAP));
        LinearLayout page=box(LinearLayout.VERTICAL);
        int side=dp(wide?32:width<360?14:22);
        page.setPadding(side,dp(wide?28:8),side,dp(22));
        center.addView(page,new FrameLayout.LayoutParams(FILL,WRAP,Gravity.CENTER_HORIZONTAL|Gravity.TOP));
        center.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            int w=Math.min(r-l,dp(wide?920:560));
            ViewGroup.LayoutParams p=page.getLayoutParams();
            if(w>0 && p.width!=w){p.width=w;page.setLayoutParams(p);}
        });
        LinearLayout top=box(LinearLayout.HORIZONTAL);top.setGravity(Gravity.CENTER_VERTICAL);
        top.setMinimumHeight(dp(48));top.setPadding(0,0,dp(10),0);
        top.addView(new Symbol(-1,MINT),dp(22),dp(22));
        TextView back=type("Проверка TiktokF",15,MINT,true);
        back.setPadding(dp(7),0,0,0);top.addView(back,WRAP,WRAP);
        top.setContentDescription("Назад к проверке TiktokF");
        top.setBackground(surface(0,12));
        interact(top,v->finish());
        page.addView(top,WRAP,WRAP);
        line(page,"Способы входа",wide?32:27,WHITE,wide?12:5,true).setAccessibilityHeading(true);
        line(page,"При ошибке «Слишком много попыток» сделайте паузу. Не запрашивайте коды подряд.",
                14,MUTED,8,false);
        layout=box(wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        page.addView(layout,lp(FILL,WRAP,dp(wide?28:14)));
        list=box(LinearLayout.VERTICAL);
        int listWidth=wide?dp(Math.min(332,Math.round(270*Math.max(1,cfg.fontScale)))):FILL;
        layout.addView(list,listWidth,WRAP);
        detail=null;
        for(SignInOptions option:options) {
            LinearLayout row=box(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(wide?60:52));row.setPadding(dp(13),dp(10),dp(13),dp(10));
            row.setContentDescription(option.name);
            interact(row,v->select(option,true));
            list.addView(row,lp(FILL,WRAP,dp(3)));
            rows[option.ordinal()]=row;
        }
        setContentView(scroll);
        select(selected,false);
    }

    private void select(SignInOptions option,boolean manual){
        if(manual){
            if(wide && option==selected && detail!=null)return;
            expanded=wide || option!=selected || !expanded;
        }
        selected=option;
        if(detail!=null)((ViewGroup)detail.getParent()).removeView(detail);
        detail=null;
        for(SignInOptions item:options) {
            LinearLayout row=(LinearLayout)rows[item.ordinal()];
            boolean on=expanded && item==option;
            row.removeAllViews();
            row.setSelected(on);
            row.setBackground(surface(on?SELECTED:0,15));
            int color=on?MINT:WHITE;
            row.addView(new Symbol(item.ordinal(),on?MINT:MUTED),dp(24),dp(24));
            LinearLayout label=box(LinearLayout.VERTICAL);
            label.setPadding(dp(13),0,dp(6),0);
            row.addView(label,new LinearLayout.LayoutParams(0,WRAP,1));
            line(label,item.name,16,color,0,true);
            if(!expanded)line(label,item.heading,14,MUTED,4,false);
            row.setContentDescription(expanded?item.name:item.name+". "+item.heading);
            row.addView(new Symbol(on?(wide?4:5):6,on?MINT:MUTED),dp(19),dp(19));
        }
        if(!expanded) {
            detail=box(LinearLayout.VERTICAL);
            list.addView(detail,FILL,WRAP);
            line(detail,"Утилита не запрашивает пароль или коды. Подтверждение проходит в TikTok.",14,MUTED,19,false);
            scroll.scrollTo(0,0);
            return;
        }
        detail=box(LinearLayout.VERTICAL);
        if(wide){
            detail.setPadding(dp(34),dp(4),0,0);
            layout.addView(detail,new LinearLayout.LayoutParams(0,WRAP,1));
        }else{
            detail.setPadding(dp(5),dp(15),dp(5),dp(14));
            list.addView(detail,option.ordinal()+1,new LinearLayout.LayoutParams(FILL,WRAP));
        }
        line(detail,option.heading,wide?23:19,WHITE,0,true).setAccessibilityHeading(true);
        line(detail,option.note,15,MUTED,7,false);
        for(int i=0;i<option.steps.length;i++) {
            LinearLayout step=box(LinearLayout.HORIZONTAL);
            detail.addView(step,lp(FILL,WRAP,dp(i==0?17:10)));
            TextView n=type(Integer.toString(i+1),15,MINT,true);
            n.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            step.addView(n,dp(26),WRAP);
            step.addView(type(option.steps[i],15,WHITE,false),new LinearLayout.LayoutParams(0,WRAP,1));
        }
        if(option==SignInOptions.EXTERNAL) {
            button("Открыть tiktok.com",true,v->openBrowser(false));
            button("TikTok Lite в Google Play",false,v->openLite());
        }else if(requestedPair && isInMultiWindowMode()){
            // Keep the second pane undisturbed when the user has started filling in a form.
            line(detail,"Знак «?» ищите в верхнем углу окна входа. Если видите «Регистрация», выберите «Уже есть аккаунт? Войти».",
                    14,MUTED,16,false);
        }else{
            button(adjacent?"Открыть TiktokF рядом":"Открыть TiktokF 1.3.0",true,v->launch(adjacent));
            if(adjacent)button("Открыть как обычно",false,v->launch(false));
        }
        error=line(detail,"",15,0xffffbfaa,11,false);
        error.setVisibility(View.GONE);
        error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        if(!wide && (manual || option!=SignInOptions.FRIENDS)){
            final ScrollView owner=scroll;
            final View active=rows[option.ordinal()];
            owner.post(()->{
                if(owner!=scroll || selected!=option)return;
                if(!expanded)return;
                int y=layout.getTop()+active.getTop();
                if(y+active.getHeight()+detail.getHeight()>owner.getHeight()-owner.getPaddingTop()-owner.getPaddingBottom())
                    owner.scrollTo(0,Math.max(0,y-dp(10)));
                else owner.scrollTo(0,0);
            });
        }
    }

    private void message(String text){
        error.setText(text);error.setVisibility(View.VISIBLE);
        // A newly visible TextView still has its previous height until the next layout pass.
        final ScrollView owner=scroll;
        final TextView message=error;
        owner.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener(){
            @Override public boolean onPreDraw(){
                if(owner.getViewTreeObserver().isAlive())owner.getViewTreeObserver().removeOnPreDrawListener(this);
                if(scroll==owner && error==message && message.isShown()){
                    android.graphics.Rect rect=new android.graphics.Rect();
                    message.getDrawingRect(rect);
                    owner.offsetDescendantRectToMyCoords(message,rect);
                    int target=rect.bottom+dp(16)+owner.getPaddingBottom()-owner.getHeight();
                    if(target>owner.getScrollY())owner.scrollTo(0,target);
                }
                return true;
            }
        });
    }

    private void launch(boolean split) {
        Intent target=Check.installedLaunch(this);
        if(target==null){
            message("Не удалось подтвердить, что установлена TiktokF 1.3.0. Вернитесь к проверке.");
            return;
        }
        error.setVisibility(View.GONE);
        requestedPair=split;
        if(split)target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT);
        try{ startActivity(target); }
        catch(ActivityNotFoundException | SecurityException | IllegalArgumentException unavailable){
            requestedPair=false;
            message(split?"Второе окно недоступно. Нажмите «Открыть как обычно».":"Откройте TiktokF с рабочего стола.");
        }
    }

    private static Intent view(String url){
        return new Intent(Intent.ACTION_VIEW,Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE);
    }
    private void openLite(){
        error.setVisibility(View.GONE);
        try{startActivity(view(SignInOptions.LITE).setPackage("com.android.vending"));}
        catch(ActivityNotFoundException | SecurityException unavailable){openBrowser(true);}
    }
    private void openBrowser(boolean store){
        error.setVisibility(View.GONE);
        // Resolve a general https browser first. Never send a web sign-in to an app-link handler.
        try{
            PackageManager pm=getPackageManager();
            ResolveInfo browser=pm.resolveActivity(view("https://"),PackageManager.MATCH_DEFAULT_ONLY);
            if(browser!=null && browser.activityInfo!=null && browser.activityInfo.exported){
                String name=browser.activityInfo.packageName;
                if(name!=null && !"android".equals(name) && !name.equals(getPackageName())
                        && pm.resolveActivity(new Intent(Intent.ACTION_MAIN)
                                .addCategory(Intent.CATEGORY_APP_BROWSER).setPackage(name),0)!=null){
                    startActivity(view(store?SignInOptions.LITE:SignInOptions.WEB).setPackage(name));
                    return;
                }
            }
        }catch(ActivityNotFoundException | SecurityException unavailable){ /* show manual option */ }
        message(store?"Откройте Google Play и найдите TikTok Lite от TikTok Pte. Ltd.":
                "Не удалось открыть браузер по умолчанию. Введите www.tiktok.com/login в своём браузере.");
    }

    /** Small line symbols with labels on their parent controls. */
    private final class Symbol extends View {
        final int kind;
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        Symbol(int kind,int color){
            super(SignIn.this);this.kind=kind;p.setColor(color);p.setStrokeWidth(1.8f);
            p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        @Override protected void onDraw(Canvas c) {
            c.scale(getWidth()/24f,getHeight()/24f);
            Path a=new Path();
            switch(kind) {
                case -1:
                    a.moveTo(10,5);a.lineTo(3,12);a.lineTo(10,19);c.drawLine(4,12,21,12,p);break;
                case 0:
                    c.drawCircle(9,8,3.8f,p);c.drawArc(2,14,16,25,180,180,false,p);
                    c.drawArc(11,4.2f,19,11.8f,-75,150,false,p);c.drawArc(10,14,22,25,-73,73,false,p);break;
                case 1:
                    c.drawRoundRect(5,2,19,22,3,3,p);c.drawLine(11,18.5f,13,18.5f,p);break;
                case 2:
                    c.drawRoundRect(2,4,22,17,2,2,p);c.drawLine(12,17,12,21,p);c.drawLine(8,21,16,21,p);break;
                case 3:
                    c.drawCircle(12,12,9.5f,p);c.drawOval(8,2.5f,16,21.5f,p);c.drawLine(3,12,21,12,p);break;
                case 4:a.moveTo(4,13);a.lineTo(10,18);a.lineTo(20,6);break;
                case 5:a.moveTo(5,9);a.lineTo(12,16);a.lineTo(19,9);break;
                default:a.moveTo(9,5);a.lineTo(16,12);a.lineTo(9,19);break;
            }
            c.drawPath(a,p);
        }
    }
}
