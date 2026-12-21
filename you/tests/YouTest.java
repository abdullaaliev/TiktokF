// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.you;

import android.app.Instrumentation;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;

/** Disposable offline emulator only. No account, real posts or messaging apps involved. */
public final class YouTest extends Instrumentation {
    static final String MODEL="com.ss.android.ugc.aweme.feed.model.";
    static final String APP="com.ss.android.ugc.aweme.";
    final Bundle report=new Bundle();
    int checks;
    String stage="boot";
    final Fetch.Progress progress=new Fetch.Progress() {
        public void check() {}
        public void update(int n) { if(n>100 || n < -1) throw new AssertionError("progress"); }
    };
    private void status(String name) {
        stage=name;
        Bundle b=new Bundle();
        b.putString("stage",stage);
        sendStatus(1,b);
    }
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        status("boot");
        start();
    }
    private void check(boolean value) {
        if(!value) throw new AssertionError("check "+checks);
        checks++;
    }
    private ClassLoader models;
    private Object model(String name) throws Exception {
        return Class.forName(MODEL+name,true,models).getConstructor().newInstance();
    }
    private static void set(Object m,String method,Class<?> type,Object value) throws Exception {
        m.getClass().getMethod(method,type).invoke(m,value);
    }
    public static class Controller {
        Object item;
        public Object LLJJLIIIJLLLLLLLZ(){ return item; }
    }
    private void verifyApi() throws Exception {
        status("controller");
        PackageManager packages=getTargetContext().getPackageManager();
        check(packages.checkSignatures(getTargetContext().getPackageName(),"com.zhiliaoapp.musically")
                ==PackageManager.SIGNATURE_MATCH);
        String path=getTargetContext().getPackageManager()
                .getApplicationInfo("com.zhiliaoapp.musically",0).sourceDir;
        models=new dalvik.system.PathClassLoader(path,getTargetContext().getClassLoader());
        Class<?> p=Class.forName(APP+"feed.controller.PlayerController",false,models);
        check(p.getMethod(VideoSource.CURRENT).getReturnType().getName().equals(MODEL+"Aweme"));
        check(p.getField("activity").getType().equals(android.app.Activity.class));
        for(String method:new String[]{"isVisible","isResumed","getView"})
            check(p.getField("fragment").getType().getMethod(method)!=null);
        check(p.getMethod("onPlayProgressChange",String.class,long.class,long.class)!=null);
        check(p.getMethod("onPlaying",String.class)!=null);
        status("download model");
        Object item=model("Aweme"),file=Class.forName(APP+"base.model.UrlModel",true,models).getConstructor().newInstance();
        Object control=model("VideoControl"),status=model("AwemeStatus"),video=model("Video");
        set(status,"setAllowShare",boolean.class,true);
        set(file,"setWidth",int.class,1080);
        set(file,"setHeight",int.class,1920);
        set(file,"setSize",long.class,12345678L);
        set(file,"setUrlList",List.class,Collections.singletonList("https://fixture.tiktokcdn.com/sample.mp4"));
        set(video,"setDownloadAddr",file.getClass(),file);
        set(item,"setVideo",video.getClass(),video);
        set(item,"setStatus",status.getClass(),status);
        set(item,"setVideoControl",control.getClass(),control);
        set(item,"setAid",String.class,"test-1");
        Controller c=new Controller();
        c.item=item;
        check(VideoSource.current(c,"test-2")==null);
        check(VideoSource.current(c,"test-1")==item);
        control.getClass().getField("allowDownload").set(control,Boolean.TRUE);
        stage="permitted public download";
        check(VideoSource.allowed(item,true));
        VideoSource v=VideoSource.read(item);
        check(v!=null && v.urls.size()==1 && v.size==12345678L && v.width==1080 && v.height==1920);
        check(Arrays.equals(v.limits,new int[]{0,720,480}));
        set(status,"setAllowShare",boolean.class,false);
        check(!VideoSource.allowed(item,true) && VideoSource.allowed(item,false));
        control.getClass().getField("allowDownload").set(control,Boolean.FALSE);
        check(VideoSource.read(item)==null);
        report.putString("model","ok");
    }
    private byte[] hash(InputStream in) throws Exception {
        try {
            MessageDigest md=MessageDigest.getInstance("SHA-256");
            byte[] block=new byte[8192];
            int n;
            while((n=in.read(block))!=-1) md.update(block,0,n);
            return md.digest();
        } finally { in.close(); }
    }
    private void media(String name,int cap,int expected,boolean audio,boolean copy) throws Exception {
        status(name+"-"+cap);
        Context app=getTargetContext();
        File folder=VideoFile.folder(app),in=VideoFile.fresh(folder),out=VideoFile.fresh(folder);
        try {
            try(InputStream input=getContext().getAssets().open(name+".mp4");FileOutputStream dst=new FileOutputStream(in)) {
                Fetch.copy(input,dst,-1,progress);
            }
            File actual=Resize.prepare(in,out,cap,progress);
            check(actual.equals(in)==copy);
            VideoFile result=new VideoFile(actual);
            check(result.shortSide==expected && result.sound==audio && Math.abs(result.duration-2000)<175);
            stage="provider "+name+"-"+cap;
            Uri uri=VideoFile.forShare(app,actual);
            check(uri.getAuthority().equals(app.getPackageName()+".fileprovider"));
            byte[] disk=hash(new FileInputStream(actual));
            check(Arrays.equals(disk,hash(app.getContentResolver().openInputStream(uri))));
            if(copy) check(Arrays.equals(disk,hash(getContext().getAssets().open(name+".mp4"))));
            for(String dest:new String[]{"com.whatsapp","com.whatsapp.w4b"}) {
                Intent i=VideoFile.send(uri,dest);
                check(Intent.ACTION_SEND.equals(i.getAction()) && "video/mp4".equals(i.getType()));
                check(i.getPackage().equals(dest) && i.getFlags()==Intent.FLAG_GRANT_READ_URI_PERMISSION);
                check(i.getClipData().getItemCount()==1 && uri.equals(i.getClipData().getItemAt(0).getUri()));
                check(uri.equals(i.getParcelableExtra(Intent.EXTRA_STREAM)) && !i.hasExtra(Intent.EXTRA_TEXT));
            }
            stage="gallery "+name+"-"+cap;
            VideoFile.save(app,actual,progress);
            report.putString(name+"-"+cap,result.shortSide+"p, audio="+audio+", size="+actual.length());
        } finally { in.delete();out.delete(); }
    }
    @Override public void onStart() {
        try {
            media("1080x1920",0,1080,true,true);
            media("1080x1920",720,720,true,false);
            media("1080x1920",480,480,true,false);
            media("1280x720",480,480,true,false);
            media("360x640",720,360,true,true);
            media("silent",360,360,false,false);
            verifyApi();
            report.putString("tests","passed "+checks);
            finish(-1,report);
        } catch(Throwable failure) {
            report.putString("stage",stage);
            Throwable error=failure;
            while(error.getCause()!=null && error.getCause()!=error) error=error.getCause();
            report.putString("failure",error.getClass().getSimpleName()+" at "+checks);
            StringBuilder stack=new StringBuilder();
            for(StackTraceElement t:error.getStackTrace()) if(t.getClassName().startsWith("dev.tiktokf.you"))
                stack.append(t.getFileName()).append(" ").append(t.getLineNumber()).append(" / ");
            report.putString("where",stack.toString());
            finish(0,report);
        }
    }
}
