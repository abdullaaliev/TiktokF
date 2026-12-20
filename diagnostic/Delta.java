// SPDX-License-Identifier: GPL-3.0-only
package dev.tiktokf.check;

import java.io.*;
import java.security.*;
import java.util.zip.GZIPInputStream;

/** Rebuild a byte-identical signed APK from the previous APK and changed blocks.
 *  No executable code is loaded from either file. Both versions are pinned. */
final class Delta {
    static final long OLD_SIZE = 400030797L;
    static final String OLD_HASH = "219dca7c9e0a673e82dc4e9cbe97c934bb15044f909a861e15062e140010e98d";
    static final int BLOCK = 4096;
    static final class WrongVersion extends IOException {}

    static void apply(File installed, InputStream changes, File output, long size,
                      String expected, Recovery.Progress progress)
            throws IOException, GeneralSecurityException {
        if (installed.length()!=OLD_SIZE) throw new WrongVersion();
        MessageDigest old=MessageDigest.getInstance("SHA-256");
        MessageDigest next=MessageDigest.getInstance("SHA-256");
        byte[] buffer=new byte[BLOCK];
        int last=-1;
        try (DataInputStream src=new DataInputStream(new BufferedInputStream(
                     new FileInputStream(installed),256*1024));
             DataInputStream delta=new DataInputStream(new BufferedInputStream(
                     new GZIPInputStream(changes,64*1024),64*1024));
             OutputStream out=new BufferedOutputStream(new FileOutputStream(output),256*1024)) {
            if (delta.readInt()!=0x54464431) throw new IOException("Format");
            for (long offset=0;offset<Math.max(OLD_SIZE,size);offset+=BLOCK) {
                int n=(int)Math.max(0, Math.min(BLOCK, OLD_SIZE-offset));
                int m=(int)Math.max(0, Math.min(BLOCK, size-offset));
                src.readFully(buffer,0,n);
                old.update(buffer,0,n);
                if (m==0) continue;
                int mode=delta.readUnsignedByte();
                if (mode==1) delta.readFully(buffer,0,m);
                else if (mode!=0 || n!=m) throw new IOException("Invalid block");
                next.update(buffer,0,m);
                out.write(buffer,0,m);
                int percent=(int)(100*(offset+m)/size);
                if (percent!=last) {last=percent;progress.set(percent);}
            }
            if (src.read()!=-1 || delta.read()!=-1) throw new IOException("Extra data");
        }
        if (!OLD_HASH.equals(Recovery.hex(old.digest()))) throw new WrongVersion();
        if (output.length()!=size || !expected.equals(Recovery.hex(next.digest())))
            throw new IOException("Unexpected output");
    }
}
