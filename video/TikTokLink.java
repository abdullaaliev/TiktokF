// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.video;

import java.net.URI;
import java.util.Locale;
import java.util.regex.*;

/** Keep only a public video path, with no tracking parameters. Never resolve links here. */
final class TikTokLink {
    private static final Pattern URL=Pattern.compile("https://[^\\s<>\\\"']{1,2048}",Pattern.CASE_INSENSITIVE);
    static String from(String text){
        if(text==null || text.length()>8192)return null;
        Matcher m=URL.matcher(text);
        while(m.find())try{
            URI u=URI.create(m.group());
            if(u.getHost()==null || u.getUserInfo()!=null || u.getPort()!=-1)continue;
            String host=u.getHost().toLowerCase(Locale.ROOT), path=u.getRawPath();
            boolean shortLink=(host.equals("vt.tiktok.com")||host.equals("vm.tiktok.com"))
                    && path.matches("/[A-Za-z0-9_-]{3,64}/?");
            boolean video=(host.equals("tiktok.com")||host.equals("www.tiktok.com")||host.equals("m.tiktok.com"))
                    && path.matches("/(?:@[A-Za-z0-9._-]{1,64}/video/[0-9]{5,25}|t/[a-zA-Z0-9_-]{3,64}|v/[0-9]{5,25}(?:\\.html)?)/?");
            if(shortLink||video)return "https://"+host+path;
        }catch(IllegalArgumentException ignored){}
        return null;
    }
}
