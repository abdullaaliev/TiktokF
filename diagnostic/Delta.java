// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.check;

import java.io.*;
import java.security.*;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Copy verified bytes of an installed APK into a new, independently verified file. */
final class Delta {
    private static final class Base {
        final String version,hash;
        final long size;
        Base(String v,long s,String h){version=v;size=s;hash=h;}
    }
    private static final Base[] BASES={
        new Base("1.2.0",399408028L,"dd9a2668394e44fb9092f523290788c17271c8c261d1caa68e164588a9e79867")
    };
    static boolean supported(long size) {
        for(Base base:BASES) if(base.size==size)return true;
        return false;
    }
    static final class WrongVersion extends IOException {}

    /**
     * The old file has already passed SHA-256 verification. Recreate one raw
     * deflate stream at a time, keeping RAM bounded on the phone. A different
     * zlib implementation must fail closed at the size or final hash check.
     */
    private static byte[] rebuild(File apk, DataInputStream delta, int expected)
            throws IOException {
        int index=delta.readInt(), original=delta.readInt(), length=delta.readInt();
        final int max=24*1024*1024;
        if(index<1 || index>100 || original<256 || original>max ||
                length<256 || length>max || expected>max) throw new IOException("Entry bounds");
        String path=index==1?"classes.dex":"classes"+index+".dex";
        byte[] base=new byte[original];
        try(ZipFile zip=new ZipFile(apk)) {
            ZipEntry e=zip.getEntry(path);
            if(e==null || e.getSize()!=original) throw new IOException("Missing entry");
            try(DataInputStream bytes=new DataInputStream(zip.getInputStream(e))) {
                bytes.readFully(base);
                if(bytes.read()!=-1) throw new IOException("Entry longer than expected");
            }
        }
        byte[] encoded=new byte[expected];
        java.nio.ByteBuffer target=java.nio.ByteBuffer.wrap(encoded);
        OutputStream bounded=new OutputStream(){
            public void write(int v) throws IOException {
                if(!target.hasRemaining()) throw new IOException("Compression mismatch");
                target.put((byte)v);
            }
            public void write(byte[] b,int off,int n) throws IOException {
                if(n>target.remaining()) throw new IOException("Compression mismatch");
                target.put(b,off,n);
            }
        };
        Deflater codec=new Deflater(1,true);
        try(BufferedOutputStream writer=new BufferedOutputStream(
                new DeflaterOutputStream(bounded,codec,65536),65536)) {
            byte[] buf=new byte[256];
            long at=0;
            for(int pos=0;pos<length;pos+=buf.length) {
                int n=Math.min(buf.length,length-pos);
                at+=delta.readInt();
                if(at<0 || at>original-n) throw new IOException("Bad offset");
                delta.readFully(buf,0,n);
                for(int j=0;j<n;j++) buf[j]+=base[(int)at+j];
                writer.write(buf,0,n);
                at+=n;
            }
        } finally {codec.end();}
        if(target.hasRemaining()) throw new IOException("Compression mismatch");
        return encoded;
    }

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
            if (delta.readInt()!=0x54464433) throw new IOException("Format");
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
                    if (remaining<=0 || remaining>size-count || offset< -2 ||
                            (offset>=0 && remaining>length-offset)) throw new IOException("Invalid span");
                    if (offset==-2) {
                        byte[] payload=rebuild(installed,delta,remaining);
                        sha.update(payload);
                        out.write(payload);
                        count+=remaining;
                        int percent=40+(int)(60*count/size);
                        if (percent!=last) {last=percent;progress.set(percent);}
                        continue;
                    }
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
