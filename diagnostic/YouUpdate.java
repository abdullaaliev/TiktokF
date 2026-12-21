// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.check;

import java.io.*;
import java.security.*;
import java.util.zip.GZIPInputStream;

/** Reconstruct the separately signed update. Both input streams are caller-owned. */
final class YouUpdate {
    private YouUpdate() {}
    static void apply(InputStream source,InputStream changes,File output,Recovery.Progress progress)
            throws IOException,GeneralSecurityException {
        final InstallProfile base=InstallProfile.YOU, target=InstallProfile.FIX;
        MessageDigest old=MessageDigest.getInstance("SHA-256"), updated=MessageDigest.getInstance("SHA-256");
        byte[] buffer=new byte[256*1024];
        boolean complete=false;
        try {
            try(DataInputStream patch=new DataInputStream(new GZIPInputStream(changes,65536));
                OutputStream out=new BufferedOutputStream(new FileOutputStream(output),buffer.length)){
                if(patch.readInt()!=0x54465931) throw new IOException("Unsupported delta");
                int last=-1,spans=0;
                long read=0,written=0;
                for(;;){
                    int op=patch.readUnsignedByte();
                    if(op==255)break;
                    int left=patch.readInt();
                    if(++spans>1024 || op>2 || left<=0 || (op!=0 && left>base.size-read)
                            || (op!=1 && left>target.size-written)) throw new IOException("Invalid span");
                    while(left>0){
                        int n=(op==0?patch:source).read(buffer,0,Math.min(left,buffer.length));
                        if(n<=0)throw new EOFException();
                        if(op!=0){old.update(buffer,0,n);read+=n;}
                        if(op!=1){out.write(buffer,0,n);updated.update(buffer,0,n);written+=n;}
                        left-=n;
                        int pct=(int)(written*100/target.size);
                        if(pct!=last){last=pct;progress.set(pct);}
                    }
                }
                if(source.read()!=-1 || !base.matches(read,Recovery.hex(old.digest())))
                    throw new Delta.WrongVersion();
                if(patch.read()!=-1 || !target.matches(written,Recovery.hex(updated.digest())))
                    throw new IOException("Release mismatch");
            }
            if(output.length()!=target.size)throw new IOException("Output length");
            complete=true;
        } finally {
            if(!complete)output.delete();
        }
    }
}
