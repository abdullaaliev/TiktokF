// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.check;

import java.io.*;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.zip.ZipFile;

/** Damage the input stream, never either APK. Verify the bundled repair data. */
public final class RecoveryTest {
    private static final class Sample extends FilterInputStream {
        private final long[] damaged;
        private long offset;
        Sample(File input,long... positions) throws IOException {
            super(new FileInputStream(input));
            damaged = positions;
        }
        @Override public int read(byte[] b,int start,int n) throws IOException {
            int count=super.read(b,start,n);
            if(count>0) {
                for(long p: damaged) if(p>=offset && p<offset+count)
                    b[start+(int)(p-offset)]^=1;
                offset+=count;
            }
            return count;
        }
    }

    private static byte[] checksum(File apk) throws Exception {
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        try(InputStream stream=new FileInputStream(apk)){
            byte[] buffer=new byte[256*1024];
            for (int n;(n=stream.read(buffer))!=-1;) digest.update(buffer,0,n);
        }
        return digest.digest();
    }

    public static void main(String[] args) throws Exception {
        File original=new File(args[0]);
        byte[] expected=checksum(original);
        InstallProfile release=InstallProfile.forSize(original.length());
        if(release==null || !release.matches(original.length(),Recovery.hex(expected)))
            throw new AssertionError("Unrecognized test file");
        String asset="assets/"+release.blocks;
        File out=File.createTempFile("tiktokf-verify-", ".tmp");
        try(ZipFile helper=new ZipFile(args[1])){
            int[] progress={0};
            int b=Recovery.BLOCK;
            try(InputStream blocks=helper.getInputStream(helper.getEntry(asset));
                InputStream sample=new Sample(original,0,Recovery.A*b,original.length()-1)){
                int n=Recovery.rebuild(sample,blocks,out,original.length(),Recovery.hex(expected),pct->{
                    if(pct<progress[0] || pct>100) throw new AssertionError("Invalid progress");
                    progress[0]=pct;
                });
                if(n!=3 || progress[0]!=100 || !Arrays.equals(expected,checksum(out)))
                    throw new AssertionError("Wrong recovery result");
                System.out.println("Three damaged blocks repaired including the final byte");
            }
            // Each affected parity group contains two missing blocks, so repair
            // must be rejected even though the length is still correct.
            try(InputStream blocks=helper.getInputStream(helper.getEntry(asset));
                InputStream sample=new Sample(original,0,Recovery.A*b,Recovery.B*b,(Recovery.A+Recovery.B)*b)){
                Recovery.rebuild(sample,blocks,out,original.length(),Recovery.hex(expected),pct->{});
                throw new AssertionError("Unrecoverable copy accepted");
            } catch(Recovery.Damaged e) {
                if(e.count!=4) throw e;
                System.out.println("Unrecoverable input rejected");
            }
            if(!Arrays.equals(expected,checksum(original))) throw new AssertionError("Modified original");
        } finally {Files.deleteIfExists(out.toPath());}
    }
}
