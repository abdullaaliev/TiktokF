// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.you;

import java.net.URI;
import java.util.*;

/** An immutable snapshot of the feed's download file, never the player stream. */
final class VideoSource {
    static final String CURRENT = "LLJJLIIIJLLLLLLLZ";
    private static final String[] HOSTS = {
        "tiktokcdn.com","tiktokcdn-us.com","tiktokcdn-eu.com","tiktokv.com",
        "tiktokv.us","tiktok.com","byteoversea.com","ibytedtos.com","tiktokcdn-in.com"
    };
    final String aid;
    final List<URI> urls;
    final int width, height;
    final long size;
    final int[] limits;

    private VideoSource(String id,List<URI> links,int w,int h,long bytes) {
        aid=id;
        urls=Collections.unmodifiableList(links);
        width=w;
        height=h;
        size=bytes;
        int edge=Math.min(w,h);
        // Only the first option is a straight file copy. Smaller sizes are
        // computed on this device and never enlarge the downloaded image.
        if(edge<=0 || edge>720) limits=new int[]{0,720,480};
        else if(edge>480) limits=new int[]{0,480,360};
        else if(edge>360) limits=new int[]{0,360};
        else limits=new int[]{0};
    }

    static Object call(Object instance,String method) throws ReflectiveOperationException {
        return instance==null ? null : instance.getClass().getMethod(method).invoke(instance);
    }
    static Object field(Object instance,String name) throws ReflectiveOperationException {
        return instance==null ? null : instance.getClass().getField(name).get(instance);
    }
    private static boolean yes(Object instance,String method) throws ReflectiveOperationException {
        return Boolean.TRUE.equals(call(instance,method));
    }
    static Object current(Object controller,String playingId) throws ReflectiveOperationException {
        if(playingId==null || playingId.length()==0) return null;
        Object item=call(controller,CURRENT);
        return playingId.equals(call(item,"getAid")) ? item : null;
    }
    static boolean video(Object item) throws ReflectiveOperationException {
        return item!=null && !yes(item,"isAd") && call(item,"getPhotoModeImageInfo")==null
                && call(item,"getVideo")!=null;
    }
    private static boolean permits(Object rule) throws ReflectiveOperationException {
        return rule==null || (Integer.valueOf(0).equals(call(rule,"getCode")) && !yes(rule,"getMute"));
    }
    static boolean allowed(Object item,boolean sharing) throws ReflectiveOperationException {
        if(!video(item) || yes(item,"isPreventDownload")
                || yes(item,"getPreventDownload$common_model_release")) return false;
        Object control=call(item,"getVideoControl");
        if(!Boolean.TRUE.equals(field(control,"allowDownload"))
                || !Integer.valueOf(0).equals(field(control,"preventDownloadType"))) return false;
        Object status=call(item,"getStatus");
        if(status==null || yes(status,"isPrivate") || yes(status,"isProhibited")
                || (sharing && !yes(status,"isAllowShare"))) return false;
        Object acl=call(item,"getAwemeACLShareInfo");
        return permits(call(acl,"getDownloadGeneral"))
                && (!sharing || permits(call(acl,"getDownloadSharePanel")));
    }
    static boolean safe(URI url) {
        if(url==null || !"https".equalsIgnoreCase(url.getScheme()) || url.getHost()==null
                || url.getRawUserInfo()!=null || url.getRawFragment()!=null
                || (url.getPort()!=-1 && url.getPort()!=443)
                || url.toString().length()>16384 || url.getRawPath()==null
                || url.getRawPath().toLowerCase(Locale.ROOT).endsWith(".m3u8")) return false;
        String domain=url.getHost().toLowerCase(Locale.ROOT);
        for(String host:HOSTS)
            if(domain.equals(host) || domain.endsWith("."+host)) return true;
        return false;
    }

    static VideoSource read(Object item) throws ReflectiveOperationException {
        if(!allowed(item,false)) return null;
        String id=(String) call(item,"getAid");
        if(id==null || id.isEmpty()) return null;
        Object video=call(item,"getVideo");
        VideoSource best=null;
        for(String getter:new String[]{"getDownloadAddr","getNewDownloadAddr"}) {
            Object file=call(video,getter);
            Object entries=call(file,"getUrlList");
            if(!(entries instanceof List)) continue;
            ArrayList<URI> links=new ArrayList<>();
            for(Object entry:(List<?>)entries) {
                if(!(entry instanceof String)) continue;
                try {
                    URI u=URI.create((String)entry);
                    if(safe(u) && !links.contains(u)) links.add(u);
                } catch(IllegalArgumentException ignored) { }
                if(links.size()==3) break;
            }
            if(links.isEmpty()) continue;
            int w=(Integer)call(file,"getWidth"),h=(Integer)call(file,"getHeight");
            long n=(Long)call(file,"getSize");
            if(best==null || (long)w*h>(long)best.width*best.height)
                best=new VideoSource(id,links,w,h,n);
        }
        return best;
    }
    String[] titles() {
        String[] names=new String[limits.length];
        names[0]="Исходное";
        for(int i=1;i<names.length;i++) names[i]="До "+limits[i]+"p";
        return names;
    }
    String[] descriptions() {
        String[] notes=new String[limits.length];
        String res=width>0 && height>0 ? Math.min(width,height)+"p" : "Без изменений";
        notes[0]=size<100000?res:String.format(new Locale("ru"),"%s · %.1f МБ",res,size/1000000.0);
        for(int i=1;i<limits.length;i++) notes[i]=limits[i]>=720?"Высокое":"Компактное";
        if(limits.length==3 && limits[1]<=480) notes[1]="Среднее";
        return notes;
    }
}
