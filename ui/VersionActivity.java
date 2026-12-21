// SPDX-License-Identifier: GPL-3.0-only
package app.morphe.extension.tiktok.download;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** TiktokF-only launcher shortcut. No WebView, external intents from callers, or account state. */
public final class VersionActivity extends Activity {
    private static final int MATCH=-1, WRAP=-2;
    private int main, hint, accent;
    private boolean dark;
    private TextView report;
    private final String appVersion="TiktokF "+ReleaseInfo.VERSION;

    private int dp(int n) {return Math.round(getResources().getDisplayMetrics().density*n);}
    private static LinearLayout.LayoutParams row() {return new LinearLayout.LayoutParams(MATCH,WRAP);}
    private TextView line(LinearLayout group,String value,int size,int color,int space,boolean title) {
        TextView t=new TextView(this);
        t.setText(value);
        t.setTextSize(size);t.setTextColor(color);t.setLineSpacing(dp(2),1);
        t.setTypeface(Typeface.create(title?"sans-serif-medium":"sans-serif",Typeface.NORMAL));
        t.setPadding(0,dp(space),0,0);
        if (title && Build.VERSION.SDK_INT>=28) t.setAccessibilityHeading(true);
        group.addView(t,row());
        return t;
    }

    private Button action(LinearLayout group,String text,View.OnClickListener click) {
        Button b=UpdateRow.button(this,false,dark);b.setText(text);b.setOnClickListener(click);
        LinearLayout.LayoutParams lp=row();lp.topMargin=dp(12);group.addView(b,lp);
        return b;
    }

    @SuppressWarnings("deprecation")
    @Override public void onCreate(Bundle state) {
        dark=(getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        setTheme(dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(state);
        Updates.removeObsoleteSwitches(this);
        main=dark?0xffeefbf8:0xff102b28;
        hint=dark?0xffb6ccc6:0xff485c59;
        accent=dark?0xff77ead2:0xff006857;
        int background=dark?0xff0f1818:Color.WHITE;
        getWindow().setStatusBarColor(background);
        getWindow().setNavigationBarColor(background);
        int flags=dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if(!dark && Build.VERSION.SDK_INT>=26) flags|=View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        getWindow().getDecorView().setSystemUiVisibility(flags);
        ScrollView scroll=new ScrollView(this);
        scroll.setBackgroundColor(background);
        scroll.setFillViewport(true);
        if (Build.VERSION.SDK_INT>=30) {
            getWindow().setDecorFitsSystemWindows(false);
            scroll.setOnApplyWindowInsetsListener((view,insets)->{
                android.graphics.Insets in=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                view.setPadding(in.left,in.top,in.right,in.bottom);
                return insets;
            });
        }
        LinearLayout space=new LinearLayout(this);
        space.setOrientation(LinearLayout.VERTICAL);space.setGravity(Gravity.CENTER_HORIZONTAL);
        space.setPadding(0,dp(16),0,dp(28));
        scroll.addView(space,new FrameLayout.LayoutParams(MATCH,WRAP));
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        space.addView(root,row());
        space.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,orr,ob)->{
            int width=Math.min(dp(554),r-l);
            if(width>0 && root.getLayoutParams().width!=width) {
                LinearLayout.LayoutParams params=row();params.width=width;root.setLayoutParams(params);
            }
        });
        LinearLayout header=new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);header.setPadding(dp(22),0,dp(20),dp(10));
        TextView title=line(header,"Настройки",26,main,0,true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0,WRAP,1));
        Button done=UpdateRow.button(this,false,dark);
        done.setText("Готово");done.setOnClickListener(v->finish());
        header.addView(done,WRAP,WRAP);root.addView(header,row());
        root.addView(new UpdateRow.Panel(this,dark),row());
        LinearLayout content=new LinearLayout(this);content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(22),0,dp(22),0);root.addView(content,row());
        action(content,"Открыть настройки Metra",v->openMetra());
        line(content,"Вместо оригинального TikTok",19,main,24,true);
        line(content,"У этой сборки тот же пакет, что у TikTok, и своя подпись. Если при входе появляется «Слишком много попыток», сделайте паузу.",15,hint,6,false);
        Button inspect=action(content,"Проверить на устройстве",null);
        report=line(content,"",15,accent,12,false);
        report.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        report.setVisibility(View.GONE);
        Button copy=action(content,"Скопировать результат",v->copy());
        copy.setVisibility(View.GONE);
        inspect.setOnClickListener(v->{
            report.setText(localReport());
            report.setVisibility(View.VISIBLE);copy.setVisibility(View.VISIBLE);
            inspect.setText("Проверить ещё раз");
            copy.post(()->scroll.smoothScrollTo(0,space.getHeight()));
        });
        line(content,"Проверка показывает состояние Android и локальных настроек. Она не отправляет запрос входа и не определяет, разрешит ли TikTok авторизацию.",13,hint,10,false);
        setContentView(scroll);
        Updates.check(this,false);
    }

    private void openMetra() {
        Intent link=new Intent("morphe_settings").setClassName(this,
                "com.bytedance.ies.ugc.aweme.commercialize.compliance.personalization.AdPersonalizationActivity")
                .putExtra("morphe",true);
        try {startActivity(link);}
        catch (RuntimeException unavailable) {
            Toast.makeText(this,"Откройте Metra из настроек TikTok",Toast.LENGTH_LONG).show();
        }
    }

    private String localReport() {
        String network="нет данных",provider="нет данных";
        try {
            ConnectivityManager cm=(ConnectivityManager)getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkCapabilities n=cm.getNetworkCapabilities(cm.getActiveNetwork());
            if(n==null) network="нет подключения";
            else if(n.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)) network="сеть требует входа";
            else if(n.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) network="Android видит интернет";
            else network="Android не подтвердил доступ";
        } catch (RuntimeException ignored) {}
        try {
            ProviderInfo settings=getPackageManager().resolveContentProvider("com.ss.android.common.multiprocess.SHARE_PROVIDER_AUTHORITY1233",0);
            provider=settings!=null && settings.enabled && getPackageName().equals(settings.packageName)
                ?"доступны":"не найдены";
        } catch (RuntimeException ignored) {}
        return appVersion+"  ·  Android "+Build.VERSION.RELEASE+" (API "+Build.VERSION.SDK_INT+")\nПакет  ·  "+getPackageName()+"\nСеть  ·  "+network+
                "\nНастройки TiktokF  ·  "+provider+"\nПодмена SIM и региона  ·  отключена";
    }

    private void copy() {
        if (report.getVisibility()!=View.VISIBLE) return;
        try {
            ClipboardManager clip=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
            clip.setPrimaryClip(ClipData.newPlainText("TiktokF",report.getText()));
            if (Build.VERSION.SDK_INT<33) Toast.makeText(this,"Результат скопирован",Toast.LENGTH_SHORT).show();
        } catch (RuntimeException ignored) {Toast.makeText(this,"Не удалось скопировать",Toast.LENGTH_SHORT).show();}
    }
}
