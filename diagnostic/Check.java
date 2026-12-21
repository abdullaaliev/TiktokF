// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.check;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageInstaller.Session;
import android.content.pm.PackageInstaller.SessionParams;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.lang.ref.WeakReference;
import java.security.MessageDigest;
import java.security.GeneralSecurityException;

/** Offline check for pinned APKs. No general-purpose install handler or network access. */
public final class Check extends Activity {
    private static final String APP = "com.zhiliaoapp.musically";
    private static volatile File verifiedApk;
    private InstallProfile release;
    private static final String ACTION = "dev.tiktokf.check.RESULT";
    private static final int LIGHT = 0xfff3fbf9, MINT = 0xff79ead3, DIM = 0xffb3c5c6, DARK = 0xff101719;
    private static WeakReference<Check> visible = new WeakReference<>(null);
    private static Intent confirmation;
    private static final int PICK = 42;
    private LinearLayout col;
    private TextView title, detail, note, action, again, copy, signIn;
    private ProgressBar progress;
    private Uri source;
    private boolean reading, checked, launchMode, recheck;
    private File restored, previous;
    private boolean updated;
    private String origin;
    private int repaired;
    private String code;
    private int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
    private static SharedPreferences state(Context c){return c.getSharedPreferences("check-19", MODE_PRIVATE);}
    private GradientDrawable box(int color) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(17));
        return bg;
    }
    private TextView label(String body,int sp,int color,int margin,boolean medium) {
        TextView t = new TextView(this);
        t.setText(body); t.setTextSize(sp); t.setTextColor(color); t.setIncludeFontPadding(false);
        t.setLineSpacing(dp(2),1);
        t.setTypeface(Typeface.create(medium?"sans-serif-medium":"sans-serif", Typeface.NORMAL));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1,-2); lp.topMargin=dp(margin);
        col.addView(t,lp); return t;
    }
    private TextView button(boolean main,View.OnClickListener click) {
        TextView b=label("",16,main?DARK:MINT,main?22:10,true);
        b.setGravity(Gravity.CENTER); b.setMinHeight(dp(54));
        b.setPadding(dp(16),dp(13),dp(16),dp(13));
        b.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x3985bbac),box(main?MINT:0xff1d2b2c),null));
        b.setOnClickListener(click); b.setFocusable(true);
        b.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View v,android.view.accessibility.AccessibilityNodeInfo info){
                super.onInitializeAccessibilityNodeInfo(v,info);info.setClassName(Button.class.getName());
            }
        });
        return b;
    }
    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        ScrollView root=new ScrollView(this); root.setFillViewport(true); root.setBackgroundColor(DARK);
        root.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),
                    i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;
        });
        FrameLayout center=new FrameLayout(this);
        root.addView(center,new ScrollView.LayoutParams(-1,-2));
        col=new LinearLayout(this);col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(24),dp(28),dp(24),dp(28));
        center.addView(col,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER)); resize();
        label("TiktokF   /   Проверка 1.9",15,MINT,0,true);
        title=label("",30,LIGHT,22,true);
        detail=label("",17,LIGHT,12,false);
        progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        LinearLayout.LayoutParams bar=new LinearLayout.LayoutParams(-1,dp(8));bar.topMargin=dp(18);
        col.addView(progress,bar);
        note=label("",14,DIM,18,false);
        action=button(true,v->next());
        signIn=button(false,v->startActivity(new Intent(this,SignIn.class)));
        signIn.setText("Способы входа");
        again=button(false,v->pick());again.setText("Выбрать другой файл");
        copy=button(false,v->{
            if(code==null)return;
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("TiktokF",code));
            Toast.makeText(this,"Код скопирован",Toast.LENGTH_SHORT).show();
        });
        copy.setText("Копировать код");
        label("Android "+Build.VERSION.RELEASE+"   ·   "+Build.SUPPORTED_ABIS[0]+"   ·   Без доступа к сети",13,DIM,23,false);
        // onResume chooses between a pending installer result and a fresh check.
        setContentView(root);
    }
    private void resize(){
        ViewGroup.LayoutParams lp=col.getLayoutParams();
        lp.width=Math.min(dp(510),getResources().getDisplayMetrics().widthPixels);
        col.setLayoutParams(lp);
    }
    @Override public void onConfigurationChanged(Configuration c){super.onConfigurationChanged(c);resize();}
    @Override protected void onStart(){super.onStart();visible=new WeakReference<>(this);}
    @Override protected void onStop(){if(visible.get()==this)visible.clear();super.onStop();}
    @Override protected void onDestroy(){discardCopy();super.onDestroy();}
    private void discardCopy(){
        if(restored!=null){restored.delete();restored=null;}
        repaired=0;updated=false;
    }
    @Override protected void onResume(){
        super.onResume();
        if(reading) return;
        if(confirmation!=null){confirm();return;}
        SharedPreferences p=state(this);
        if(p.contains("result")){showResult(p);return;}
        if(p.contains("session")){
            if(getPackageManager().getPackageInstaller().getSessionInfo(p.getInt("session",-1))!=null){
                pending();return;
            }
            p.edit().remove("session").apply();
        }
        if(checked)ready();
        else if(code==null)startScreen();
    }
    private void show(String head,String text,String extra,String primary){
        launchMode=false;recheck=false;
        title.setText(head);detail.setText(text);note.setText(extra);
        signIn.setVisibility(View.GONE);
        action.setText(primary); action.setVisibility(primary.isEmpty()?View.GONE:View.VISIBLE);
        progress.setVisibility(reading ? View.VISIBLE:View.GONE);
        again.setVisibility((checked||previous!=null)&&!reading&&!primary.isEmpty()?View.VISIBLE:View.GONE);
        again.setText(previous!=null?"Выбрать полный APK":"Выбрать другой файл");
        copy.setVisibility(code==null?View.GONE:View.VISIBLE);
    }
    private void startScreen(){
        checked=false;code=null;discardCopy();source=null;previous=null;release=null;
        if(installedLaunch(this)!=null){installedScreen();return;}
        File apk=installedApk(this);
        if(apk!=null && InstallProfile.forSize(apk.length())!=null){verifyInstalled(apk);return;}
        if(blocked(InstallProfile.FIX))return;
        try(android.content.res.AssetFileDescriptor asset=getAssets().openFd("delta.bin")){
            if(apk!=null && asset.getLength()>0 && Delta.supported(apk.length()) && apk.canRead()){
                previous=apk;
                show("Обновить TiktokF","1.3.0   →   1.3.1",
                    "Это обновление стабильной версии. Тест 1.3.2 основан на более старой версии TikTok и поверх 1.3.0 не установится.",
                    "Подготовить обновление");
                return;
            }
        }catch(IOException | SecurityException ignored){}
        show("Обновить TikTok You","Выберите уже скачанный TiktokF-You-1.0-47.9.3-arm64.apk (391 МБ).",
                "Подготовим 1.0.1 на телефоне. Исходный файл сохранится. Если Android откажет, здесь появится код ошибки.",
                "Выбрать APK из загрузок");
    }
    private void next(){
        if(reading)return;
        if(recheck){startScreen();return;}
        SharedPreferences p=state(this);
        if(launchMode) {
            Intent launch=installedLaunch(this);
            if(launch!=null) {
                try{startActivity(launch);return;}
                catch(ActivityNotFoundException | SecurityException unavailable){
                    p.edit().clear().apply();
                    problem("Не удалось открыть приложение","Откройте TiktokF с рабочего стола и проверьте версию в настройках.","LAUNCH_UNAVAILABLE");
                    return;
                }
            }
            p.edit().clear().apply();
            startScreen();
            return;
        }
        if(p.contains("result")) {
            p.edit().clear().apply();
            startScreen();
            return;
        }
        if(!checked && previous!=null){update(previous);return;}
        if(!checked){pick();return;}
        if(blocked(release))return;
        if(!getPackageManager().canRequestPackageInstalls()){
            try{startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));}
            catch(ActivityNotFoundException | SecurityException e){problem("Настройки недоступны","Не меняйте другие параметры защиты.","SOURCE_SETTINGS_UNAVAILABLE");}
            return;
        }
        inspect(true);
    }
    private void pick(){
        if(reading)return;
        state(this).edit().remove("result").remove("code").apply();
        code=null;source=null;release=null;checked=false;previous=null;discardCopy();
        try{
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                    .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_LOCAL_ONLY,true),PICK);
        }catch(ActivityNotFoundException e){problem("Нет выбора файлов","Системный файловый менеджер недоступен.","NO_PICKER");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=PICK)return;
        if(result==RESULT_OK && data!=null && data.getData()!=null){
            previous=null;source=data.getData();
            if("content".equals(source.getScheme()))inspect(false);
            else problem("Нет доступа к файлу","Выберите APK через «Загрузки».","READ_ERROR");
        }else startScreen();
    }
    /** Only inspect the visible package. Android decides conflicts outside this profile. */
    private boolean blocked(InstallProfile requested){
        PackageManager pm=getPackageManager();
        String reason;
        try {
            android.content.pm.PackageInfo info=pm.getPackageInfo(APP,0);
            reason=InstallProfile.conflict(
                pm.checkSignatures(getPackageName(),APP)==PackageManager.SIGNATURE_MATCH,
                info.getLongVersionCode(),requested);
            if(reason==null && info.applicationInfo!=null && !info.applicationInfo.enabled)reason="PACKAGE_DISABLED";
        } catch(PackageManager.NameNotFoundException missing) {return false;}
          catch(SecurityException unknown) {reason="PACKAGE_ACCESS_RESTRICTED";}
        if(reason==null)return false;
        String message=InstallProfile.explanation(reason),heading="Проверка установки";
        if("OTHER_SIGNER".equals(reason)){
            heading="Другая подпись";
            message="В этом профиле найден TikTok или другой мод с тем же именем пакета. У Android другая подпись для этого приложения. Сохраните рабочий вход и черновики.";
        }else if("NEWER_BASE".equals(reason))heading="База TikTok новее";
        else if("PACKAGE_DISABLED".equals(reason))message="В этом профиле есть отключённый TikTok. Проверьте его в настройках приложений.";
        else if(message==null)message="Android ограничил доступ к сведениям о пакете. Установка не запускалась.";
        code=reason;
        show(heading,message,"Код  ·  "+code,"Проверить ещё раз");
        recheck=true;
        again.setText("Проверить файл APK");
        again.setVisibility(View.VISIBLE);
        return true;
    }
    private void ready(){
        if(release==InstallProfile.YOU){
            prepareYou(source,restored);
            return;
        }
        if(blocked(release))return;
        String description=updated?"Собрано из TiktokF "+origin:restored==null?"TikTok "+release.base+"   ·   "+(release.size+500000)/1000000+" МБ":
                "Исправлено блоков — "+repaired;
        boolean allowed=getPackageManager().canRequestPackageInstalls();
        code=null;
        show("TiktokF "+release.version+" готов",description+"\nSHA-256 совпал с файлом релиза.",
                allowed?"Подтвердите установку в Android. После неё вернитесь сюда за результатом."
                :"Android запросит разрешение на установку для «Проверки TiktokF». Вернитесь сюда после выбора. Не отключайте защиту телефона.",
                allowed?"Установить TiktokF "+release.version:"Настройки этого источника");
    }
    private void prepareYou(Uri selected,File local){
        if(reading)return;
        checked=false;reading=true;code=null;progress.setIndeterminate(false);progress.setProgress(0);
        state(this).edit().clear().apply();
        show("Обновляем файл","TiktokF You 1.0   →   1.0.1",
                "Сверяем обе версии. Оставьте это окно открытым. Установку вы подтвердите отдельно.","");
        new Thread(()->{
            File temporary=null;
            try(InputStream patch=getAssets().open("you.bin");
                InputStream in=local==null?getContentResolver().openInputStream(selected):new FileInputStream(local)){
                if(in==null)throw new IOException();
                temporary=File.createTempFile("verified-",".bin",getCacheDir());
                YouUpdate.apply(in,patch,temporary,value->runOnUiThread(()->progress.setProgress(value)));
                File candidate=temporary;
                temporary=null;
                runOnUiThread(()->{
                    if(isDestroyed()||isFinishing()){candidate.delete();return;}
                    discardCopy();
                    release=InstallProfile.FIX;restored=candidate;source=null;origin=InstallProfile.YOU.version;
                    updated=true;reading=false;checked=true;ready();
                });
            }catch(Delta.WrongVersion e){
                runOnUiThread(()->problem("Файл изменился","Повторно выберите APK TiktokF You 1.0 или 1.0.1.","BASE_MISMATCH"));
            }catch(Exception e){
                runOnUiThread(()->problem("Не удалось обновить","Проверьте свободное место и доступ к файлу. Можно установить полный APK TiktokF You 1.0.1.","UPDATE_IO"));
            }finally{if(temporary!=null)temporary.delete();}
        },"TiktokF You local update").start();
    }
    private void problem(String head,String text,String reason){
        discardCopy();reading=false;checked=false;previous=null;code=reason;
        show(head,text,"Код  ·  "+reason,"Выбрать APK ещё раз");
    }
    private void update(File base){
        previous=null;source=null;reading=true;checked=false;code=null;progress.setProgress(0);
        state(this).edit().clear().apply();
        show("Подготовка APK","Собираем TiktokF 1.3.1 и сверяем файлы.",
             "Оставьте это окно открытым. Данные аккаунта не используются.","");
        new Thread(()->{
            File temporary=null;
            try(InputStream changes=getAssets().open("delta.bin")){
                temporary=File.createTempFile("verified-", ".bin",getCacheDir());
                String version=Delta.apply(base,changes,temporary,InstallProfile.STABLE.size,InstallProfile.STABLE.hash,
                    value->runOnUiThread(()->progress.setProgress(value)));
                File candidate=temporary;
                temporary=null;
                runOnUiThread(()->{
                    if(isDestroyed()||isFinishing()){candidate.delete();return;}
                    release=InstallProfile.STABLE;restored=candidate;origin=version;updated=true;reading=false;checked=true;ready();
                });
            }catch(Delta.WrongVersion e){
                runOnUiThread(()->problem("Другая версия TiktokF","Для этой версии нужен полный APK 1.3.1 из закрытого релиза. Установленное приложение не изменилось.","BASE_MISMATCH"));
            }catch(IOException | GeneralSecurityException | SecurityException e){
                runOnUiThread(()->problem("Не удалось собрать APK","Проверьте свободное место. Можно выбрать полный APK 1.3.1 из закрытого релиза.","UPDATE_IO"));
            }finally{
                if(temporary!=null)temporary.delete();
            }
        },"TiktokF offline preparation").start();
    }
    private boolean hasRepairData(InstallProfile target) {
        try(android.content.res.AssetFileDescriptor data=getAssets().openFd(target.blocks)){
            return data.getLength()>0;
        }catch(IOException absent){return false;}
    }
    private void recover(Uri chosen, String prefix, InstallProfile target) {
        runOnUiThread(()->{
            progress.setProgress(0);
            show("Проверка по блокам","Файл отличается. Восстанавливаем отдельную копию и проверяем её целиком.",
                    "Сохранённый в «Загрузках» файл не изменится. Оставьте это окно открытым.","");
        });
        File temporary=null;
        boolean readyForVerification=false;
        try(InputStream original=getContentResolver().openInputStream(chosen);
            InputStream data=getAssets().open(target.blocks)){
            if(original==null)throw new IOException();
            temporary=File.createTempFile("verified-", ".bin",getCacheDir());
            int corrected=Recovery.rebuild(original,data,temporary,target.size,target.hash,
                    value->runOnUiThread(()->progress.setProgress(value)));
            File candidate=temporary;
            readyForVerification=true;
            runOnUiThread(()->{
                if(isDestroyed()||isFinishing()){candidate.delete();return;}
                release=target;restored=candidate;repaired=corrected;reading=false;checked=true;ready();
            });
        }catch(Recovery.Damaged failed){
            runOnUiThread(()->problem("Нужна новая копия","Не удалось восстановить точный APK. Скачайте TiktokF "+(target==InstallProfile.YOU?InstallProfile.FIX:target).version+" из закрытого релиза.",
                    "SHA256_MISMATCH / "+prefix+" / BLOCKS_"+failed.count));
        }catch(Exception error){
            runOnUiThread(()->problem("Не удалось создать копию","Проверьте свободное место и доступ к файлу.",
                    "RECOVERY_IO / "+prefix));
        }finally{
            if(!readyForVerification&&temporary!=null)temporary.delete();
        }
    }
    private void inspect(boolean install){
        if((source==null && restored==null) || reading)return;
        final Uri chosen=source;
        final File local=restored;
        final InstallProfile selected=install?release:null;
        if(install && selected==null){startScreen();return;}
        final long limit=install?selected.size:InstallProfile.MAX_SIZE;
        reading=true;code=null;progress.setProgress(0);progress.setIndeterminate(false);
        show(install?"Подготовка APK":"Проверка файла",install?"Повторно сверяем файл при передаче в Android.":"Сверяем размер и SHA-256.",
                "Оставьте это окно открытым.","");
        new Thread(()->{
            PackageInstaller pi=getPackageManager().getPackageInstaller();
            int id=-1;
            boolean committed=false;
            try{
                if(install){
                    SessionParams params=new SessionParams(SessionParams.MODE_FULL_INSTALL);
                    params.setAppPackageName(APP);params.setSize(limit);
                    if(Build.VERSION.SDK_INT>=31)params.setRequireUserAction(SessionParams.USER_ACTION_REQUIRED);
                    if(Build.VERSION.SDK_INT>=33)params.setPackageSource(PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE);
                    id=pi.createSession(params);
                }
                try(Session session=install?pi.openSession(id):null){
                    MessageDigest hash=MessageDigest.getInstance("SHA-256");
                    long count=0;int last=-1;
                    try(InputStream input=local==null?getContentResolver().openInputStream(chosen):new FileInputStream(local);
                        OutputStream out=install?session.openWrite("base.apk",0,limit):null){
                        if(input==null)throw new IOException();
                        byte[] block=new byte[256*1024];int n;
                        while((n=input.read(block))!=-1){
                            count+=n;
                            if(count>limit)break;
                            hash.update(block,0,n);
                            if(install)out.write(block,0,n);
                            final int pct=(int)(count*100/limit);
                            if(pct!=last){last=pct;runOnUiThread(()->progress.setProgress(pct));}
                        }
                        if(install)session.fsync(out);
                    }
                    String hex=Recovery.hex(hash.digest());
                    InstallProfile target=install?selected:InstallProfile.forSize(count);
                    if(target==null || !target.matches(count,hex)){
                        if(!install && target!=null && hasRepairData(target)){recover(chosen,hex.substring(0,12),target);return;}
                        String why=target==null||count!=target.size?"FILE_SIZE_MISMATCH":"SHA256_MISMATCH / "+hex.substring(0,12);
                        runOnUiThread(()->problem("Файл отличается","Выберите TiktokF You 1.0 или 1.0.1 (391 МБ). Непроверенный файл не передан на установку.",why));return;
                    }
                    if(!install){runOnUiThread(()->{release=target;reading=false;checked=true;ready();});return;}
                    if(isFinishing() || isDestroyed())return;
                    Intent i=new Intent(this,Result.class).setAction(ACTION);
                    int flags=PendingIntent.FLAG_UPDATE_CURRENT;
                    if(Build.VERSION.SDK_INT>=31)flags|=PendingIntent.FLAG_MUTABLE;
                    PendingIntent receiver=PendingIntent.getBroadcast(this,id,i,flags);
                    state(this).edit().clear().putInt("session",id).commit();
                    runOnUiThread(()->{reading=false;pending();});
                    session.commit(receiver.getIntentSender());committed=true;
                }
            }catch(Exception e){
                String why=e instanceof SecurityException?"ACCESS_RESTRICTED":
                    e instanceof IOException?"IO_ERROR":"SESSION_ERROR";
                state(this).edit().remove("session").apply();
                runOnUiThread(()->problem("Проверка остановлена","Проверьте доступ к файлу и свободное место на телефоне.",why));
            }finally{
                if(id>=0&&!committed)try{pi.abandonSession(id);}catch(RuntimeException ignored){}
            }
        },"TiktokF local check").start();
    }
    private void pending(){
        discardCopy();checked=false;code=null;
        show("Ждём ответ Android","Подтвердите установку в системном окне, если хотите продолжить.",
                "Результат появится здесь. Защиту телефона отключать не нужно.","");
    }
    private void confirm(){
        Intent i=confirmation;
        if(i==null)return;
        confirmation=null;
        try{startActivity(i);}
        catch(RuntimeException e){
            int id=state(this).getInt("session",-1);
            if(id>=0)try{getPackageManager().getPackageInstaller().abandonSession(id);}catch(RuntimeException ignored){}
            problem("Окно не открылось","Android не смог показать запрос установки.","NO_CONFIRMATION");
        }
    }
    private static File installedApk(Context context){
        PackageManager pm=context.getPackageManager();
        try {
            android.content.pm.ApplicationInfo app=pm.getApplicationInfo(APP,0);
            if(!app.enabled || app.sourceDir==null ||
                    pm.checkSignatures(context.getPackageName(),APP)!=PackageManager.SIGNATURE_MATCH)return null;
            return new File(app.sourceDir);
        } catch(PackageManager.NameNotFoundException | SecurityException missing){return null;}
    }
    /** Two builds can share both a signer and the same page-aligned APK size. */
    private void verifyInstalled(File apk){
        final InstallProfile target=InstallProfile.forSize(apk.length());
        if(target==null){problem("Версия изменилась","Вернитесь к проверке.","APK_CHANGED");return;}
        reading=true;
        progress.setProgress(0);
        show("Проверяем версию","Сверяем установленный APK с выпуском "+target.version+".",
                "Данные аккаунта не используются.","");
        new Thread(()->{
            boolean ok=false;
            try(InputStream input=new FileInputStream(apk)) {
                MessageDigest digest=MessageDigest.getInstance("SHA-256");
                byte[] block=new byte[256*1024];
                int last=-1;
                long count=0;
                for(int n;(n=input.read(block))!=-1;){
                    count+=n;
                    if(count>target.size)break;
                    digest.update(block,0,n);
                    int pct=(int)(count*100/target.size);
                    if (pct!=last){last=pct;runOnUiThread(()->progress.setProgress(pct));}
                }
                ok=target.matches(count,Recovery.hex(digest.digest()));
            } catch(IOException | GeneralSecurityException | SecurityException unavailable) {}
            final boolean matches=ok;
            runOnUiThread(()->{
                if(isDestroyed()||isFinishing())return;
                reading=false;
                if(!apk.equals(installedApk(this))){startScreen();return;}
                if(matches){
                    verifiedApk=apk;
                    if(installedLaunch(this)!=null){installedScreen();return;}
                }
                problem("Версия не подтверждена","Установленный APK не удалось сверить с выпуском "+target.version+". Приложение не изменилось.",
                        "INSTALLED_APK_UNVERIFIED");
            });
        },"TiktokF installed release check").start();
    }

    /** A stored installation result can outlive the app. Never launch another build. */
    static Intent installedLaunch(Context context){
        PackageManager pm=context.getPackageManager();
        try {
            File app=installedApk(context);
            if(app==null || InstallProfile.forSize(app.length())==null || !app.equals(verifiedApk))return null;
            Intent launch=pm.getLaunchIntentForPackage(APP);
            if(launch==null || launch.getComponent()==null
                    || !APP.equals(launch.getComponent().getPackageName()))return null;
            return launch;
        }catch(SecurityException missing){return null;}
    }
    private void installedScreen(){
        code=null;previous=null;
        InstallProfile target=verifiedApk==null?null:InstallProfile.forSize(verifiedApk.length());
        if(target==null){startScreen();return;}
        if(target==InstallProfile.YOU){
            prepareYou(null,verifiedApk);
            return;
        }
        boolean you=target==InstallProfile.FIX;
        show("TiktokF "+target.version+" установлен","TikTok "+target.base+"   ·   Подпись и SHA-256 совпали.",
                you?"В ленте нажмите стрелку под лупой, выберите качество и отправьте видео в WhatsApp или сохраните в галерею.":
                "Если экран зависает, удерживайте значок TiktokF и выберите «Настройки» → «Приостановить дополнения». При сообщении о частых попытках не запрашивайте новые коды подряд.",
                "Открыть TiktokF "+target.version);
        launchMode=true;
        signIn.setVisibility(you?View.GONE:View.VISIBLE);
        again.setText("Проверить другой APK");
        again.setVisibility(View.VISIBLE);
    }
    private void showResult(SharedPreferences p){
        int status=p.getInt("result",-999);
        reading=false;checked=false;code=p.getString("code","STATUS_"+status);
        if(status==PackageInstaller.STATUS_SUCCESS){
            if(installedLaunch(this)==null){
                p.edit().clear().apply();
                startScreen();
                return;
            }
            installedScreen();
            return;
        }
        String text;
        switch(status){
            case PackageInstaller.STATUS_FAILURE_BLOCKED:text="Система заблокировала установку. Оставьте защиту включённой.";break;
            case PackageInstaller.STATUS_FAILURE_ABORTED:text="Установка прервана.";break;
            case PackageInstaller.STATUS_FAILURE_INVALID:text="Android отклонил пакет.";break;
            case PackageInstaller.STATUS_FAILURE_CONFLICT:text="Android обнаружил конфликт пакетов. Сохраните рабочий вход и черновики. Для проверки ничего удалять не нужно. TiktokF 1.2.1 устанавливается отдельно.";break;
            case PackageInstaller.STATUS_FAILURE_INCOMPATIBLE:text="Android сообщил о несовместимости пакета с телефоном.";break;
            case PackageInstaller.STATUS_FAILURE_STORAGE:text="Проверьте свободное место в памяти телефона.";break;
            default:text="Система не завершила установку.";
        }
        String hint=InstallProfile.explanation(code);
        show("Ответ Android",hint==null?text:hint,"Код  ·  "+code,"Повторить проверку");
    }
    public static final class Result extends BroadcastReceiver{
        @Override public void onReceive(Context context,Intent i){
            if(!ACTION.equals(i.getAction()))return;
            SharedPreferences p=state(context);
            int id=p.getInt("session",-1);
            if(id<0 || id!=i.getIntExtra(PackageInstaller.EXTRA_SESSION_ID,-2))return;
            int status=i.getIntExtra(PackageInstaller.EXTRA_STATUS,PackageInstaller.STATUS_FAILURE);
            Check a=visible.get();
            if(status==PackageInstaller.STATUS_PENDING_USER_ACTION){
                confirmation=i.getParcelableExtra(Intent.EXTRA_INTENT);
                if(a!=null && !a.isFinishing())a.confirm();
                return;
            }
            String msg=i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            int vr=i.getIntExtra("android.content.pm.extra.DEVELOPER_VERIFICATION_FAILURE_REASON",-1);
            String reason=InstallProfile.status(status,msg,vr);
            confirmation=null;
            p.edit().clear().putInt("result",status).putString("code",reason).apply();
            if(a!=null&&!a.isFinishing())a.showResult(p);
        }
    }
}
