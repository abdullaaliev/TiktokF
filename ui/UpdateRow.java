// SPDX-License-Identifier: GPL-3.0-only
package app.morphe.extension.tiktok.download;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.preference.Preference;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import app.morphe.extension.tiktok.settings.preference.SettingsUi;

/** A single non-persisting Preference. The switch and the buttons are independent controls. */
@SuppressWarnings("deprecation")
final class UpdateRow extends Preference {
    private static final int MATCH=-1, WRAP=-2;
    private static final int MINT=0xff77ead2, INK=0xff0a2421, TEAL=0xff006857;

    UpdateRow(Context context) {
        super(context);
        setPersistent(false);
        setKey("tiktokf_release");
        setTitle("Обновления TiktokF");
        setSelectable(false);
        setOrder(-950);
    }

    private static int dp(Context c,int units) {
        return Math.round(c.getResources().getDisplayMetrics().density*units);
    }
    private static GradientDrawable background(Context c,int color,int radius) {
        GradientDrawable shape=new GradientDrawable();
        shape.setColor(color);shape.setCornerRadius(dp(c,radius));return shape;
    }
    private static TextView label(Context c,int size,int color,boolean bold) {
        TextView text=new TextView(c);
        text.setTextSize(size);text.setTextColor(color);text.setIncludeFontPadding(false);
        text.setTypeface(Typeface.create(bold?"sans-serif-medium":"sans-serif",Typeface.NORMAL));
        return text;
    }
    static Button button(Context c,boolean primary,boolean dark) {
        Button b=new Button(c,null,android.R.attr.borderlessButtonStyle);
        b.setAllCaps(false);b.setSingleLine(false);b.setTextSize(15);
        b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        b.setTextColor(primary?(dark?INK:0xffffffff):(dark?MINT:TEAL));
        b.setGravity(Gravity.CENTER);b.setMinHeight(dp(c,48));b.setMinWidth(0);
        b.setPadding(dp(c,12),dp(c,10),dp(c,12),dp(c,10));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x405dafa3),
                background(c,primary?(dark?MINT:TEAL):(dark?0xff263735:0xffe6f4f1),14),null));
        return b;
    }
    private static LinearLayout.LayoutParams above(Context c,int size) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(MATCH,WRAP);
        p.topMargin=dp(c,size);return p;
    }
    @Override protected View onCreateView(ViewGroup parent) {
        return new Panel(getContext(),SettingsUi.isDarkMode());
    }
    @Override protected void onBindView(View view) {
        if (view instanceof Panel) ((Panel)view).render();
    }

    static final class Panel extends LinearLayout {
        final TextView status,hint;
        final Switch daily;
        final Button manual,download;
        final Runnable refresh=this::render;
        final boolean dark;
        Panel(Context c,boolean dark) {
            super(c);this.dark=dark;
            setOrientation(VERTICAL);
            setPadding(dp(c,18),dp(c,6),dp(c,18),dp(c,10));
            setDescendantFocusability(FOCUS_AFTER_DESCENDANTS);
            LinearLayout body=new LinearLayout(c);
            body.setOrientation(VERTICAL);
            body.setPadding(dp(c,16),dp(c,14),dp(c,16),dp(c,8));
            body.setBackground(background(c,dark?0xff182522:0xfff0f8f6,20));
            addView(body,MATCH,WRAP);
            int primary=dark?0xfff4fcf9:0xff102b28;
            int secondary=dark?0xffb6ccc6:0xff405d57;
            TextView title=label(c,18,primary,true);
            title.setText("TiktokF  "+ReleaseInfo.VERSION);
            if (android.os.Build.VERSION.SDK_INT>=28) title.setAccessibilityHeading(true);
            body.addView(title,MATCH,WRAP);
            status=label(c,14,secondary,false);
            status.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
            body.addView(status,above(c,4));
            manual=button(c,true,dark);
            manual.setOnClickListener(v->Updates.check(c,true));
            body.addView(manual,above(c,12));
            download=button(c,false,dark);
            download.setOnClickListener(v->Updates.open(c,Updates.available(c)));
            body.addView(download,above(c,8));
            daily=new Switch(c);
            daily.setText("Автопроверка");
            daily.setTextSize(16);daily.setTextColor(primary);daily.setShowText(false);
            daily.setMinHeight(dp(c,48));daily.setSwitchPadding(dp(c,12));
            daily.setPadding(0,0,0,0);
            int[][] states={{android.R.attr.state_checked},{}};
            daily.setTrackTintList(new ColorStateList(states,new int[]{dark?MINT:TEAL,dark?0xff758680:0xff849690}));
            daily.setThumbTintList(new ColorStateList(states,new int[]{dark?MINT:TEAL,dark?0xffbac9c6:0xff596c68}));
            body.addView(daily,above(c,4));
            hint=label(c,13,secondary,false);
            hint.setPadding(0,0,0,dp(c,6));
            body.addView(hint,MATCH,WRAP);
            render();
        }
        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();Updates.watch(refresh,true);render();
        }
        @Override protected void onDetachedFromWindow() {
            Updates.watch(refresh,false);super.onDetachedFromWindow();
        }
        void render() {
            Context c=getContext();
            boolean busy=Updates.checking();
            String version=Updates.available(c);
            String note=Updates.summary(c);
            long last=Updates.checked(c);
            boolean auto=Updates.enabled(c);
            String body;
            if (busy) body="Проверяем версию на GitHub…";
            else if (Updates.failed()) body="Не удалось проверить версию. Повторите позже.";
            else if (!version.isEmpty()) body="Доступна версия "+version+(note.isEmpty()?"":"\n"+note);
            else if (last>0) body="Новых версий нет · "+DateUtils.formatDateTime(c,last,
                    DateUtils.FORMAT_SHOW_DATE|DateUtils.FORMAT_ABBREV_MONTH|DateUtils.FORMAT_SHOW_TIME);
            else body="Проверка версии на GitHub";
            status.setText(body);
            manual.setEnabled(!busy);manual.setAlpha(busy?0.65f:1f);
            manual.setText(busy?"Проверяем…":"Проверить обновления");
            download.setVisibility(version.isEmpty()?GONE:VISIBLE);
            download.setText("Открыть выпуск "+version+" на GitHub");
            daily.setOnCheckedChangeListener(null);
            daily.setChecked(auto);
            daily.setOnCheckedChangeListener((v,checked)->Updates.enable(c,checked));
            hint.setText(auto?"Раз в сутки на главном экране или в настройках. Установку подтверждаете вы.":"Проверять только по кнопке");
        }
    }

    /** Never cover the login activity. Show the link only inside a focused home window. */
    static View notice(Activity activity,String version,Runnable action) {
        View root=activity.findViewById(android.R.id.content);
        if (!(root instanceof FrameLayout)) return null;
        FrameLayout host=(FrameLayout)root;
        LinearLayout line=new LinearLayout(activity);
        line.setGravity(Gravity.CENTER_VERTICAL);line.setOrientation(LinearLayout.HORIZONTAL);
        line.setBackground(background(activity,0xff152622,22));
        line.setPadding(dp(activity,6),dp(activity,5),dp(activity,6),dp(activity,5));
        Button open=button(activity,true,true);
        open.setText("Обновить TiktokF до "+version);
        open.setOnClickListener(v->{host.removeView(line);action.run();});
        line.addView(open,new LinearLayout.LayoutParams(0,WRAP,1));
        Button close=button(activity,false,true);
        close.setText("×");close.setTextSize(21);close.setContentDescription("Закрыть уведомление");
        close.setOnClickListener(v->host.removeView(line));
        LinearLayout.LayoutParams end=new LinearLayout.LayoutParams(dp(activity,48),WRAP);
        end.setMarginStart(dp(activity,6));line.addView(close,end);
        int width=Math.min(dp(activity,448),host.getWidth()-dp(activity,32));
        if (width<dp(activity,170)) return null;
        FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(width,WRAP,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);
        p.bottomMargin=dp(activity,98);
        host.addView(line,p);
        line.postDelayed(()->{if (line.getParent()==host) host.removeView(line);},12000);
        return line;
    }
}
