// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.check;

import java.io.*;
import java.security.*;
import java.util.zip.GZIPInputStream;

/** Copy verified bytes of an installed APK into a new, independently verified file. */
final class Delta {
    private static final class Base {
        final String version,hash;
        final long size;
        Base(String v,long s,String h){version=v;size=s;hash=h;}
    }
    private static final Base[] BASES={
        new Base("1.1.0",400030797L,"219dca7c9e0a673e82dc4e9cbe97c934bb15044f909a861e15062e140010e98d"),
        new Base("1.1.1",400030821L,"317045f3740c0c2620355d870c85a84c3cee9225cb710b884af61b58e59f805c")
    };
    static boolean supported(long size) {
        for(Base base:BASES) if(base.size==size)return true;
        return false;
    }
    static final class WrongVersion extends IOException {}

    static String apply(File installed, InputStream changes, File output, long size,
                        String expected, Recovery.Progress progress)
            throws IOException, GeneralSecurityException {
        if (!supported(installed.length())) throw new WrongVersion();
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        byte[] buffer=new byte[256*1024];
        int last=-1;
        String version=null;
        try (RandomAccessFile src=new RandomAccessFile(installed,"r");
             DataInputStream delta=new DataInputStream(new BufferedInputStream(
                     new GZIPInputStream(changes,64*1024),64*1024))) {
            if (delta.readInt()!=0x54464432) throw new IOException("Format");
            long length=src.length(), count=0;
            for (int n;(n=src.read(buffer))!=-1;) {
                sha.update(buffer,0,n);
                count+=n;
                int percent=(int)(40*count/length);
                if (percent!=last) {last=percent;progress.set(percent);}
            }
            String hash=Recovery.hex(sha.digest());
            for (Base base:BASES)
                if (base.size==count && base.hash.equals(hash)) version=base.version;
            if (version==null) throw new WrongVersion();
            count=0;
            try (OutputStream out=new BufferedOutputStream(new FileOutputStream(output),buffer.length)) {
                while (count<size) {
                    int offset=delta.readInt(),remaining=delta.readInt();
                    if (remaining<=0 || remaining>size-count || offset< -1 ||
                            (offset>=0 && remaining>length-offset)) throw new IOException("Invalid span");
                    if (offset>=0) src.seek(offset);
                    while (remaining>0) {
                        int n=Math.min(buffer.length,remaining);
                        if (offset<0) delta.readFully(buffer,0,n);
                        else src.readFully(buffer,0,n);
                        sha.update(buffer,0,n);
                        out.write(buffer,0,n);
                        count+=n;remaining-=n;
                        int percent=40+(int)(60*count/size);
                        if (percent!=last) {last=percent;progress.set(percent);}
                    }
                }
                if (delta.read()!=-1) throw new IOException("Extra data");
            }
        }
        if (output.length()!=size || !expected.equals(Recovery.hex(sha.digest())))
            throw new IOException("Unexpected output");
        return version;
    }
}
