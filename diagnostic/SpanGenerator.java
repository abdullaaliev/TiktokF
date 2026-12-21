// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.check;

import java.io.*;
import java.util.Arrays;
import java.util.zip.*;

/** Build-time only. Find nearby equal runs in unpacked files and encode byte differences. */
public final class SpanGenerator {
    static final int BLOCK=256, BITS=22;
    final int[] index=new int[1<<BITS];
    private static int hash(byte[] a, int i) {
        long w=0;
        for(int k=0;k<8;k++)w=w*256+(a[i+k]&255);
        return (int)((w*0x9E3779B97F4A7C15L) >>> (64-BITS));
    }
    private static int score(byte[] a, int start, byte[] b, int pos, int n) {
        if(start<0 || start>a.length-n)return -1;
        int count=0;
        for (int i=0;i<n;i+=3) if(a[start+i]==b[pos+i]) count++;
        return count;
    }
    void encode(byte[] a,byte[] b,DataOutputStream out) throws IOException {
        Arrays.fill(index,-1);
        for(int i=0;i<=a.length-8;i+=2)index[hash(a,i)]=i;
        int at=0;
        byte[] diff=new byte[BLOCK];
        for(int pos=0;pos<b.length;pos+=BLOCK){
            int n=Math.min(BLOCK,b.length-pos);
            int best=at,quality=score(a,at,b,pos,n);
            if(quality<(n+2)/3){
                int limit=(n+2)/3;
                for(int k=0;k<=n-8;k+=12) {
                    int candidate=index[hash(b,pos+k)]-k;
                    if(candidate==best || candidate<0)continue;
                    int match=score(a,candidate,b,pos,n);
                    if(match>quality) {quality=match;best=candidate;}
                    if(match==limit)break;
                }
            }
            if(quality<0)best=0;
            out.writeInt(best-at);
            for(int j=0;j<n;j++)diff[j]=(byte)(b[pos+j]-a[best+j]);
            out.write(diff,0,n);
            at=best+n;
        }
    }
    public static void main(String[] args) throws Exception {
        SpanGenerator g=new SpanGenerator();
        try(ZipFile a=new ZipFile(args[0]);ZipFile b=new ZipFile(args[1])) {
            for(int i=3;i<args.length;i++) {
                String name=args[i];
                if(!name.matches("classes[0-9]*\\.dex")) throw new IOException("Unexpected entry");
                try(InputStream old=a.getInputStream(a.getEntry(name));
                    InputStream current=b.getInputStream(b.getEntry(name));
                    DataOutputStream d=new DataOutputStream(new BufferedOutputStream(
                        new FileOutputStream(new File(args[2],name+".diff")),65536))) {
                    g.encode(old.readAllBytes(),current.readAllBytes(),d);
                }
            }
        }
    }
}
