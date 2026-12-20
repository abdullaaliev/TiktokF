// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.check;

import java.io.*;
import java.nio.file.Files;
import java.security.*;
import java.util.Arrays;

public final class DeltaTest {
    private static String hash(File file) throws Exception {
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        try (InputStream input=new FileInputStream(file)) {
            byte[] buf=new byte[512*1024];
            for(int n;(n=input.read(buf))!=-1;)sha.update(buf,0,n);
        }
        return Recovery.hex(sha.digest());
    }
    public static void main(String[] args) throws Exception {
        byte[] delta=Files.readAllBytes(new File(args[0]).toPath());
        File target=new File(args[1]);
        String expected=hash(target);
        File tmp=File.createTempFile("delta-test-",".apk");
        try {
            for (int i=2;i<args.length;i++) {
                File source=new File(args[i]);
                int[] progress={0};
                String version=Delta.apply(source,new ByteArrayInputStream(delta),tmp,target.length(),expected,p->{
                    if (p<progress[0] || p>100)throw new AssertionError("progress");
                    progress[0]=p;
                });
                if (!expected.equals(hash(tmp)) || progress[0]!=100)throw new AssertionError("output");
                System.out.println(version+" verified against "+expected);
            }
            try(RandomAccessFile invalid=new RandomAccessFile(tmp,"rw")){
                invalid.setLength(new File(args[2]).length());
            }
            File bogus=File.createTempFile("missing-",".apk");
            try {
                try {Delta.apply(tmp,new ByteArrayInputStream(delta),bogus,target.length(),expected,p->{});
                    throw new AssertionError("Accepted foreign base");}
                catch(Delta.WrongVersion ok){System.out.println("Foreign base rejected");}
                if (bogus.length()!=0) throw new AssertionError("Unexpected write");
                try {Delta.apply(new File(args[2]),new ByteArrayInputStream(Arrays.copyOf(delta,delta.length/2)),
                            bogus,target.length(),expected,p->{});
                    throw new AssertionError("Accepted truncated delta");}
                catch(IOException ok){System.out.println("Truncated delta rejected");}
            } finally {bogus.delete();}
        } finally {tmp.delete();}
    }
}
