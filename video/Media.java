// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.video;

import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;
import java.io.*;
import java.util.Locale;

/** Open only a picked or explicitly shared local video. No links or network requests. */
final class Media {
    final Uri uri;
    final String mime, description;
    final long bytes;
    final Bitmap image;
    private Media(Uri uri,String mime,String description,long bytes,Bitmap image) {
        this.uri=uri; this.mime=mime; this.description=description;
        this.bytes=bytes; this.image=image;
    }
    static boolean content(Uri uri){
        return uri!=null && "content".equals(uri.getScheme()) && uri.getAuthority()!=null &&
                !uri.getAuthority().isEmpty() && uri.getUserInfo()==null;
    }
    static Media open(ContentResolver resolver,Uri uri)throws IOException{
        if(!content(uri))throw new IOException();
        String mime=resolver.getType(uri);
        if(mime==null || !mime.matches("video/[a-zA-Z0-9.+_-]+"))throw new IOException();
        String label;
        long size;
        Bitmap frame=null;
        MediaMetadataRetriever reader=new MediaMetadataRetriever();
        try(AssetFileDescriptor file=resolver.openAssetFileDescriptor(uri,"r")){
            if(file==null)throw new IOException();
            size=file.getLength();
            if(size==0)throw new IOException();
            if(size>0)reader.setDataSource(file.getFileDescriptor(),file.getStartOffset(),size);
            else reader.setDataSource(file.getFileDescriptor());
            if(!"yes".equals(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)))
                throw new IOException();
            int w=number(reader,MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH);
            int h=number(reader,MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
            int rotation=number(reader,MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION);
            if(rotation==90||rotation==270){int t=w;w=h;h=t;}
            int seconds=number(reader,MediaMetadataRetriever.METADATA_KEY_DURATION)/1000;
            label=(w>0 && h>0?w+" × "+h:"Видео")+
                    (seconds>0?String.format(Locale.ROOT,"   ·   %d:%02d",seconds/60,seconds%60):"")+
                    (size>0?String.format(new Locale("ru"),"   ·   %.1f МБ",size/1000000.0):"");
            try{frame=reader.getScaledFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,420,420);}
            catch(RuntimeException ignored){}
        }finally{reader.release();}
        return new Media(uri,mime,label,size,frame);
    }
    private static int number(MediaMetadataRetriever reader,int key){
        try{return Integer.parseInt(reader.extractMetadata(key));}
        catch(NumberFormatException ignored){return 0;}
    }
    Intent send(String destination,boolean document){
        Intent i=new Intent(Intent.ACTION_SEND)
                .setType(document?"application/octet-stream":mime)
                .putExtra(Intent.EXTRA_STREAM,uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(ClipData.newRawUri("Видео",uri));
        if(destination!=null)i.setPackage(destination);
        return i;
    }
    void save(ContentResolver resolver)throws IOException{
        String ext=MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
        if(ext==null||!ext.matches("[A-Za-z0-9]{1,8}"))throw new IOException();
        ContentValues values=new ContentValues();
        values.put(MediaStore.Video.Media.DISPLAY_NAME,"TiktokF-"+System.currentTimeMillis()+"."+ext);
        values.put(MediaStore.Video.Media.MIME_TYPE,mime);
        values.put(MediaStore.Video.Media.RELATIVE_PATH,"Movies/TiktokF");
        values.put(MediaStore.Video.Media.IS_PENDING,1);
        Uri target=resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),values);
        if(target==null)throw new IOException();
        boolean published=false;
        try {
            long total=0;
            try(InputStream in=resolver.openInputStream(uri);
                OutputStream out=resolver.openOutputStream(target,"w")){
                if(in==null || out==null)throw new IOException();
                byte[] buf=new byte[128*1024]; int n;
                while((n=in.read(buf))!=-1){
                    if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                    if(n>0){out.write(buf,0,n);total+=n;}
                }
            }
            if(total==0 || (bytes>0 && total!=bytes))throw new IOException();
            values.clear();
            values.put(MediaStore.Video.Media.IS_PENDING,0);
            if(resolver.update(target,values,null,null)!=1)throw new IOException();
            published=true;
        }finally{
            if(!published)try{resolver.delete(target,null,null);}catch(RuntimeException ignored){}
        }
    }
}
