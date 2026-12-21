// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.you;

import java.io.*;
import java.net.*;
import java.nio.file.Files;
import java.security.cert.Certificate;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;

/** No Android, login, DNS or sockets. All HTTPS responses are in-process fixtures. */
public final class OfflineTest {
    static int count, requests;
    static final byte[] bytes={9,2,3,4};
    static final URI base=URI.create("https://media.tiktokcdn.com/");
    static final Fetch.Progress progress=new Fetch.Progress() {
        public void check() {}
        public void update(int n) { require(n>=-1 && n<=100); }
    };
    static void require(boolean valid) {
        if(!valid) throw new AssertionError("Check "+count);
        count++;
    }
    public static final class PublicVideo {
        public Boolean allowDownload=true;
        public int preventDownloadType;
        boolean denied,restricted,ad,share=true;
        int width=1080;
        public Object LLJJLIIIJLLLLLLLZ(){return this;}
        public String getAid(){return "visible";}
        public Object getVideo(){return this;}
        public Object getVideoControl(){return this;}
        public Object getAwemeACLShareInfo(){return this;}
        public Object getDownloadGeneral(){return this;}
        public Object getDownloadSharePanel(){return this;}
        public int getCode(){return denied?1:0;}
        public boolean getMute(){return false;}
        public boolean isAd(){return ad;}
        public Object getPhotoModeImageInfo(){return null;}
        public boolean isPreventDownload(){return false;}
        public boolean getPreventDownload$common_model_release(){return false;}
        public boolean isAllowShare(){return share;}
        public Object getStatus(){return this;}
        public boolean isPrivate(){return restricted;}
        public boolean isProhibited(){return false;}
        public Object getDownloadAddr(){return this;}
        public Object getNewDownloadAddr(){return null;}
        public Object getPlayAddr(){throw new AssertionError("Playback is not a download source");}
        public int getWidth(){return width;}
        public int getHeight(){return 1920;}
        public long getSize(){return 1200000L;}
        public List<String> getUrlList(){
            return Arrays.asList("https://example.net/bad",base+"ok",base+"ok",null,"not a uri");
        }
    }
    static final class Local extends HttpsURLConnection {
        Local(URL u){super(u);requests++;}
        public void disconnect(){}
        public boolean usingProxy(){return false;}
        public void connect(){}
        public String getCipherSuite(){return null;}
        public Certificate[] getLocalCertificates(){return null;}
        public Certificate[] getServerCertificates(){return null;}
        public String getContentType(){return url.getPath().equals("/web")?"text/html":"video/mp4";}
        public int getResponseCode(){
            require(!getInstanceFollowRedirects());
            switch(url.getPath()){
                case "/move":case "/unsafe":case "/loop":return 302;
                case "/denied":return 403;
                case "/limit":return 429;
                case "/missing":return 404;
                default:return 200;
            }
        }
        public String getHeaderField(String name) {
            if(name.equals("Content-Length")){
                if(url.getPath().equals("/cut"))return "90";
                if(url.getPath().equals("/large"))return "2147483648";
                if(url.getPath().equals("/unknown"))return null;
                return "4";
            }
            if(name.equals("Location")){
                if(url.getPath().equals("/unsafe"))return "https://example.net/bad";
                if(url.getPath().equals("/loop"))return "/loop";
                return "ok";
            }
            return null;
        }
        public InputStream getInputStream(){return new ByteArrayInputStream(bytes);}
    }
    static void reject(File file,String path) throws Exception {
        try {
            Fetch.get(Collections.singletonList(base.resolve(path)),file,progress);
            throw new AssertionError("accepted "+path);
        } catch(IOException expected) { count++; }
    }
    public static void main(String[] args) throws Exception {
        PublicVideo v=new PublicVideo();
        require(VideoSource.current(v,"prefetched")==null);
        require(VideoSource.current(v,"visible")==v);
        require(VideoSource.current(v,null)==null);
        VideoSource s=VideoSource.read(v);
        require(s.urls.size()==1 && s.urls.get(0).equals(base.resolve("ok")));
        require(Arrays.equals(s.limits,new int[]{0,720,480}));
        v.width=720;
        require(Arrays.equals(VideoSource.read(v).limits,new int[]{0,480,360}));
        v.width=480;
        require(Arrays.equals(VideoSource.read(v).limits,new int[]{0,360}));
        v.width=360;
        require(Arrays.equals(VideoSource.read(v).limits,new int[]{0}));
        v.denied=true;require(VideoSource.read(v)==null);
        v.denied=false;v.share=false;require(!VideoSource.allowed(v,true) && VideoSource.allowed(v,false));
        v.share=true;v.restricted=true;require(VideoSource.read(v)==null);
        v.restricted=false;v.ad=true;require(VideoSource.read(v)==null);
        v.ad=false;v.preventDownloadType=1;require(VideoSource.read(v)==null);
        v.preventDownloadType=0;v.allowDownload=null;require(VideoSource.read(v)==null);
        v.allowDownload=false;require(VideoSource.read(v)==null);
        for(String invalid:new String[]{"http://tiktok.com/x","file:///sdcard/x","content://one",
                "https://tiktok.com@localhost/x","https://someone@tiktok.com/x","https://tiktok.com:1234/x",
                "https://a.tiktok.com.evil.invalid/x","https://eviltiktokcdn.com/x","https://[::1]/",
                "https://tiktok.com/video.m3u8","https://tiktok.com/v#part","https://127.0.0.1/file"})
            require(!VideoSource.safe(URI.create(invalid)));
        require(VideoSource.safe(URI.create("https://V16.TIKTOKCDN.COM:443/video?a=1")));
        URL.setURLStreamHandlerFactory(p->!"https".equals(p)?null:new URLStreamHandler(){
            public URLConnection openConnection(URL u){return new Local(u);}
        });
        File tmp=File.createTempFile("local-video-",".mp4");
        try {
            for(String path:new String[]{"ok","move","unknown","missing"}){
                Fetch.get(Arrays.asList(base.resolve(path),base.resolve("ok")),tmp,progress);
                require(Arrays.equals(Files.readAllBytes(tmp.toPath()),bytes));
            }
            for(String path:new String[]{"denied","limit"}){
                requests=0;
                try {
                    Fetch.get(Arrays.asList(base.resolve(path),base.resolve("ok")),tmp,progress);
                    throw new AssertionError("retried denial");
                } catch(IOException expected) { require(requests==1); }
            }
            for(String path:new String[]{"web","cut","large","unsafe","loop","missing"}) reject(tmp,path);
            try {
                Fetch.copy(new ByteArrayInputStream(bytes),new ByteArrayOutputStream(),-1,new Fetch.Progress(){
                    public void check() throws InterruptedIOException { throw new InterruptedIOException(); }
                    public void update(int n) { throw new AssertionError("cancelled"); }
                });
                throw new AssertionError("ignored cancel");
            } catch(InterruptedIOException cancelled) { count++; }
        } finally { tmp.delete(); }
        System.out.println(count+" offline checks passed");
    }
}
