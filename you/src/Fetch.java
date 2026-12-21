// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.you;

import java.io.*;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import javax.net.ssl.HttpsURLConnection;

/** Fetch only the HTTPS download file exported by the current feed item. */
final class Fetch {
    static final long MAX=1024L*1024*1024;
    interface Progress {
        void check() throws InterruptedIOException;
        void update(int value);
    }
    static final class Unavailable extends IOException {}
    static final class NoSpace extends IOException {}
    static final class TooLarge extends IOException {}
    private static final class Rejected extends IOException {}

    static void get(List<URI> links,File target,Progress progress) throws IOException {
        IOException failure=new Unavailable();
        for(URI link:links) {
            progress.check();
            try {
                fetch(link,target,progress);
                return;
            } catch(NoSpace | TooLarge fatal) { throw fatal; }
            catch(Rejected stop) { throw new Unavailable(); }
            catch(IOException error) {
                progress.check();
                failure=error;
                if(target.exists() && !target.delete()) throw error;
            }
        }
        throw failure;
    }
    private static void fetch(URI current,File file,Progress progress) throws IOException {
        for(int i=0;i<=4;i++) {
            progress.check();
            if(!VideoSource.safe(current)) throw new Unavailable();
            HttpsURLConnection c=(HttpsURLConnection)current.toURL().openConnection();
            try {
                c.setInstanceFollowRedirects(false);
                c.setUseCaches(false);
                c.setConnectTimeout(10000);
                c.setReadTimeout(18000);
                c.setRequestProperty("Accept-Encoding","identity");
                c.setRequestProperty("Accept","video/mp4,application/octet-stream,*/*");
                int status=c.getResponseCode();
                if(status==401 || status==403 || status==429 || status==451) throw new Rejected();
                if(status==301 || status==302 || status==303 || status==307 || status==308) {
                    String next=c.getHeaderField("Location");
                    if(next==null) throw new Unavailable();
                    try { current=current.resolve(next); }
                    catch(IllegalArgumentException invalid) { throw new Unavailable(); }
                    continue;
                }
                if(status!=200) throw new Unavailable();
                String mime=c.getContentType();
                if(mime!=null) {
                    String type=mime.toLowerCase(Locale.ROOT).split(";",2)[0].trim();
                    if(!type.equals("video/mp4") && !type.equals("application/octet-stream")
                            && !type.equals("binary/octet-stream") && !type.equals("video/mpeg4"))
                        throw new Unavailable();
                }
                long length=-1;
                String value=c.getHeaderField("Content-Length");
                if(value!=null) {
                    try { length=Long.parseLong(value); }
                    catch(NumberFormatException badHeader) { throw new Unavailable(); }
                    if(length<=0) throw new Unavailable();
                }
                if(length>MAX) throw new TooLarge();
                if(length>0 && file.getParentFile().getUsableSpace()<length+16777216) throw new NoSpace();
                try(InputStream in=c.getInputStream(); OutputStream out=new FileOutputStream(file)) {
                    copy(in,out,length,progress);
                }
                return;
            } finally { c.disconnect(); }
        }
        throw new Unavailable();
    }
    static void copy(InputStream in,OutputStream out,long length,Progress progress) throws IOException {
        byte[] buf=new byte[65536];
        long total=0;
        int n;
        while((n=in.read(buf))!=-1) {
            progress.check();
            total+=n;
            if(total>MAX) throw new TooLarge();
            if(length>0 && total>length) throw new Unavailable();
            out.write(buf,0,n);
            progress.update(length>0?(int)(100*total/length):-1);
        }
        progress.check();
        if(total==0 || (length>0 && length!=total)) throw new Unavailable();
        out.flush();
    }
}
