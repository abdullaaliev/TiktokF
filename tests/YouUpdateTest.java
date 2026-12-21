// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.check;

import java.io.*;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.zip.*;

/** Use the bytes shipped in the helper. Never alter a real input file. */
public final class YouUpdateTest {
    private static void reject(InputStream in, InputStream patch, File output) throws Exception {
        try(InputStream src=in; InputStream delta=patch) {
            YouUpdate.apply(src,delta,output,pct->{});
            throw new AssertionError("Unexpected update accepted");
        }catch(IOException expected) {
            if(output.exists())throw new AssertionError("Failed update left a file");
        }
    }
    private static void same(File expected, File actual) throws IOException {
        if(expected.length()!=actual.length()) throw new AssertionError("Unexpected output size");
        try(DataInputStream a=new DataInputStream(new FileInputStream(expected));
            DataInputStream b=new DataInputStream(new FileInputStream(actual))){
            byte[] left=new byte[65536], right=new byte[left.length];
            for(long remaining=actual.length();remaining>0;remaining-=left.length){
                int n=(int)Math.min(remaining,left.length);
                a.readFully(left,0,n);
                b.readFully(right,0,n);
                if(!Arrays.equals(left,right))throw new AssertionError("Rebuilt file differs");
            }
        }
    }
    public static void main(String[] args) throws Exception {
        File original=new File(args[0]), expected=new File(args[1]);
        File output=File.createTempFile("verified-update-", ".tmp");
        try(ZipFile helper=new ZipFile(args[2])){
            ZipEntry changes=helper.getEntry("assets/you.bin");
            if(changes==null || changes.getSize()>6*1024*1024)throw new AssertionError("Delta missing or too large");
            int[] progress={0};
            try(InputStream source=new FileInputStream(original);InputStream delta=helper.getInputStream(changes)){
                YouUpdate.apply(source,delta,output,value->{
                    if(value<progress[0] || value>100)throw new AssertionError("Invalid progress");
                    progress[0]=value;
                });
            }
            if(progress[0]!=100)throw new AssertionError("Update incomplete");
            same(expected,output);
            Files.delete(output.toPath());
            reject(new ByteArrayInputStream(new byte[55]),helper.getInputStream(changes),output);
            reject(new FileInputStream(expected),helper.getInputStream(changes),output);
            reject(new FileInputStream(original),new ByteArrayInputStream(new byte[8]),output);
            reject(new FilterInputStream(new FileInputStream(original)){
                boolean changed;
                public int read(byte[] b,int pos,int count) throws IOException {
                    int n=super.read(b,pos,count);
                    if(!changed && n>0){b[pos]^=1;changed=true;}
                    return n;
                }
            },helper.getInputStream(changes),output);
            byte[] patch=new byte[(int)changes.getSize()];
            try(DataInputStream s=new DataInputStream(helper.getInputStream(changes))){s.readFully(patch);}
            patch[patch.length-6]^=1;
            reject(new FileInputStream(original),new ByteArrayInputStream(patch),output);
            System.out.println("You 1.0.1 verified byte for byte, 5 invalid updates rejected and cleaned");
        } finally { Files.deleteIfExists(output.toPath()); }
    }
}
