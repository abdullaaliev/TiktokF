// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.check;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.*;
import java.util.Arrays;

/** Recover missing blocks in a private copy. No changes to the selected file. */
final class Recovery {
    static final int BLOCK=16384, A=127, B=193;
    interface Progress { void set(int percent); }
    static final class Damaged extends IOException {
        final int count;
        Damaged(int n){super("Damaged blocks: "+n);count=n;}
    }
    static String hex(byte[] value) {
        String digits="0123456789abcdef";
        StringBuilder text=new StringBuilder(value.length*2);
        for(byte b:value)text.append(digits.charAt((b&255)>>>4)).append(digits.charAt(b&15));
        return text.toString();
    }
    private static void xor(long[] group,long[] data){
        for(int i=0;i<group.length;i++)group[i]^=data[i];
    }
    private static int bytesFor(int index,long size){
        return (int)Math.min(BLOCK,size-(long)index*BLOCK);
    }
    private static boolean valid(byte[] hashes,int idx,byte[] block,int length,MessageDigest sha){
        sha.update(block,0,length);
        byte[] actual=sha.digest();
        for(int i=0;i<actual.length;i++)if(actual[i]!=hashes[idx*32+i])return false;
        return true;
    }

    /** Two independent groups per block. A group can repair exactly one unknown block. */
    static int rebuild(InputStream source,InputStream data,File copy,long size,String expected,Progress progress)
            throws IOException,GeneralSecurityException {
        int n=(int)((size+BLOCK-1)/BLOCK);
        if(n<1||n>A*B)throw new IOException("Outside profile");
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        long[][] groups=new long[A+B][BLOCK/8];
        int[] lost=new int[A+B], remainingIndex=new int[A+B];
        boolean[] missing=new boolean[n];
        byte[] hashes=new byte[n*32], chunk=new byte[BLOCK];
        long[] words=new long[BLOCK/8];
        ByteBuffer view=ByteBuffer.wrap(chunk).order(ByteOrder.nativeOrder());
        int count=0;
        DataInputStream backup=new DataInputStream(new BufferedInputStream(data,256*1024));
        backup.readFully(hashes);
        for(long[] group:groups) {
            backup.readFully(chunk);
            view.asLongBuffer().get(group);
        }
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(source,256*1024));
            BufferedOutputStream out=new BufferedOutputStream(new FileOutputStream(copy),256*1024)){
            for(int i=0;i<n;i++){
                int length=bytesFor(i,size), x=i%A,y=A+i%B;
                in.readFully(chunk,0,length);
                if(length<BLOCK)Arrays.fill(chunk,length,BLOCK,(byte)0);
                if(valid(hashes,i,chunk,length,sha)){
                    view.asLongBuffer().get(words);
                    xor(groups[x],words);xor(groups[y],words);
                }else{
                    missing[i]=true;count++;
                    lost[x]++;lost[y]++;remainingIndex[x]^=i;remainingIndex[y]^=i;
                    if(count>=groups.length)throw new Damaged(count);
                }
                out.write(chunk,0,length);
                if(i%128==0)progress.set((int)(i*75L/n));
            }
            if(in.read()!=-1)throw new IOException("Length changed");
        }
        try(RandomAccessFile out=new RandomAccessFile(copy,"rw")){
            int left=count;
            while(left>0){
                int before=left;
                for(int g=0;g<groups.length;g++){
                    if(lost[g]!=1)continue;
                    int i=remainingIndex[g],length=bytesFor(i,size);
                    if(!missing[i])throw new Damaged(count);
                    view.asLongBuffer().put(groups[g]);
                    if(!valid(hashes,i,chunk,length,sha))throw new Damaged(count);
                    out.seek((long)i*BLOCK);out.write(chunk,0,length);
                    missing[i]=false;left--;
                    int other=g<A?A+i%B:i%A;
                    xor(groups[other],groups[g]);
                    lost[g]=0;lost[other]--;remainingIndex[other]^=i;
                }
                if(before==left)throw new Damaged(count);
            }
        }
        byte[] buf=new byte[256*1024];
        long bytes=0;
        try(InputStream in=new FileInputStream(copy)){
            for(int k;(k=in.read(buf))!=-1;){
                sha.update(buf,0,k);bytes+=k;
                if((bytes%(8*1024*1024))==0)progress.set(75+(int)(25*bytes/size));
            }
        }
        if(bytes!=size||!expected.equals(hex(sha.digest())))throw new Damaged(count);
        progress.set(100);
        return count;
    }
}
