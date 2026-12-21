// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.you;

import android.app.Activity;
import android.content.*;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import java.io.*;
import java.util.UUID;

/** A share is a temporary read grant. A save is a separate MediaStore transaction. */
final class VideoFile {
    private static final String MIME="video/mp4";
    static final class Invalid extends IOException {}
    final int shortSide;
    final boolean sound;
    final long duration;
    VideoFile(File f) throws Invalid {
        MediaMetadataRetriever m=new MediaMetadataRetriever();
        try(FileInputStream in=new FileInputStream(f)) {
            byte[] header=new byte[12];
            if(in.read(header)!=12 || header[4]!='f' || header[5]!='t' || header[6]!='y' || header[7]!='p')
                throw new Invalid();
            m.setDataSource(f.getAbsolutePath());
            if(!"yes".equals(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO))) throw new Invalid();
            int w=Integer.parseInt(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
            int h=Integer.parseInt(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            shortSide=Math.min(w,h);
            duration=Long.parseLong(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            if(shortSide<=0 || duration<=0) throw new Invalid();
            sound="yes".equals(m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO));
        } catch(IOException | RuntimeException e) { throw new Invalid(); }
        finally { try { m.release(); } catch(Exception ignored) {} }
    }
    static File folder(Context ctx) throws IOException {
        File cache=ctx.getExternalCacheDir();
        if(cache==null) throw new Fetch.NoSpace();
        File dir=new File(cache,"tiktokf-you");
        if(!dir.isDirectory() && !dir.mkdirs()) throw new IOException();
        File[] files=dir.listFiles();
        long expire=System.currentTimeMillis()-86400000L;
        if(files!=null) for(File file:files)
            if(file.isFile() && file.getName().matches("You_[a-f0-9-]{36}\\.mp4")
                    && file.lastModified()<expire) file.delete();
        return dir;
    }
    static File fresh(File dir) { return new File(dir,"You_"+UUID.randomUUID()+".mp4"); }

    static void save(Context ctx,File source,Fetch.Progress progress) throws IOException {
        if(Build.VERSION.SDK_INT<29) throw new IOException();
        ContentResolver resolver=ctx.getContentResolver();
        ContentValues values=new ContentValues();
        values.put(MediaStore.Video.Media.DISPLAY_NAME,"TikTok_"+System.currentTimeMillis()+".mp4");
        values.put(MediaStore.Video.Media.MIME_TYPE,MIME);
        values.put(MediaStore.Video.Media.RELATIVE_PATH,Environment.DIRECTORY_MOVIES+"/TikTok");
        values.put(MediaStore.Video.Media.IS_PENDING,1);
        Uri dst=resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),values);
        if(dst==null) throw new IOException();
        boolean published=false;
        try {
            try(InputStream in=new FileInputStream(source);OutputStream out=resolver.openOutputStream(dst,"w")) {
                if(out==null) throw new IOException();
                Fetch.copy(in,out,source.length(),progress);
            }
            progress.check();
            values.clear();
            values.put(MediaStore.Video.Media.IS_PENDING,0);
            if(resolver.update(dst,values,null,null)!=1) throw new IOException();
            published=true;
        } finally {
            if(!published) try { resolver.delete(dst,null,null); } catch(RuntimeException ignored) {}
        }
    }
    static Uri forShare(Context ctx,File file) throws ReflectiveOperationException {
        Uri uri=(Uri)Class.forName("androidx.core.content.FileProvider")
                .getMethod("getUriForFile",Context.class,String.class,File.class)
                .invoke(null,ctx,ctx.getPackageName()+".fileprovider",file);
        if(uri==null || !"content".equals(uri.getScheme())
                || !(ctx.getPackageName()+".fileprovider").equals(uri.getAuthority()))
            throw new IllegalArgumentException();
        return uri;
    }
    static Intent send(Uri uri,String pkg) {
        Intent intent=new Intent(Intent.ACTION_SEND).setType(MIME).setPackage(pkg)
                .putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.setClipData(ClipData.newRawUri("TikTok",uri));
        return intent;
    }
    static boolean whatsapp(Activity a,File video) throws ReflectiveOperationException {
        Uri uri=forShare(a,video);
        for(String pkg:new String[]{"com.whatsapp","com.whatsapp.w4b"}) {
            try {
                a.startActivity(send(uri,pkg));
                return true;
            } catch(ActivityNotFoundException | SecurityException ignored) { }
        }
        return false;
    }
}
