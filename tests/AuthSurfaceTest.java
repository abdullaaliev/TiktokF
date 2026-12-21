// SPDX-License-Identifier: GPL-3.0-only
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;
import com.android.tools.smali.dexlib2.writer.io.MemoryDataStore;
import com.android.tools.smali.dexlib2.writer.pool.DexPool;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;

/**
 * Regression check for the pinned 48.1.3 pair. DEX numbers and indices can move.
 * Compare each selected class as one deterministic DEX. This is intentionally a
 * name-based sample, not a proof about obfuscated code or server acceptance.
 * Never print bytecode, device identifiers, or account details.
 */
public final class AuthSurfaceTest {
    private static final Pattern NAMES = Pattern.compile(
        "login|captcha|passport|signin|sign_in|one_time_pass|/otp/|/account/|/sso/|/verification/|/verify/|/auth/|/oauth/",
        Pattern.CASE_INSENSITIVE);
    private static final String EXT="Lapp/morphe/extension/tiktok/";
    private final Map<String,byte[]> classes = new HashMap<>(), libraries = new HashMap<>();
    private int selected, methods, compared, changed, localOverrides;
    private static byte[] normalize(ClassDef c, DexBackedDexFile file, MessageDigest sha) throws IOException {
        var pool=new DexPool(file.getOpcodes());
        var buffer=new MemoryDataStore(2048);
        try {
            pool.internClass(c);
            pool.writeTo(buffer);
            return sha.digest(buffer.getData());
        } finally { buffer.close(); }
    }

    private static boolean override(String name) {
        return name.startsWith(EXT+"spoof/sim/") || name.startsWith(EXT+"spoof/region/");
    }
    private void checkCalls(ClassDef c) {
        if (c.getType().startsWith("Lapp/morphe/")) return;
        for(var m:c.getMethods()) {
            var code=m.getImplementation();
            if(code==null) continue;
            for(var instruction:code.getInstructions()) {
                if (instruction instanceof ReferenceInstruction ref
                        && ref.getReference() instanceof MethodReference call && override(call.getDefiningClass()))
                    localOverrides++;
            }
        }
    }

    private void scan(String name,boolean original) throws Exception {
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        try (ZipFile apk=new ZipFile(name)) {
            var entries=apk.entries();
            while(entries.hasMoreElements()){
                var e=entries.nextElement();
                var f=e.getName();
                if (f.startsWith("lib/arm64-v8a/") && !e.isDirectory()) {
                    try (var in=apk.getInputStream(e)) {
                        byte[] digest=sha.digest(in.readAllBytes());
                        if (original) {
                            if(libraries.put(f,digest)!=null) throw new IOException("Duplicate library");
                        } else if (!Arrays.equals(digest,libraries.remove(f))) {
                            throw new IOException("Native library differs");
                        } else compared++;
                    }
                }
                if (!f.matches("classes[0-9]*\\.dex")) continue;
                try(var in=new BufferedInputStream(apk.getInputStream(e))){
                    var d=DexBackedDexFile.fromInputStream(null,in);
                    boolean inspect=false;
                    if(!original) for(var type:d.getTypeReferences()) {
                        if(override(type.getType())) {inspect=true; break;}
                    }
                    for(ClassDef c:d.getClasses()){
                        if(inspect) checkCalls(c);
                        String t=c.getType();
                        if(t.startsWith("Lapp/morphe/") || !NAMES.matcher(t).find()) continue;
                        byte[] digest=normalize(c,d,sha);
                        if(original) {
                            if(classes.put(t,digest)!=null) throw new IOException("Duplicate class");
                            selected++;
                            for(var m:c.getMethods()) methods++;
                        } else if(!Arrays.equals(digest,classes.remove(t))) changed++;
                    }
                }
            }
        }
    }

    private void verify(String input, String candidate) throws Exception {
        scan(input,true);
        scan(candidate,false);
        System.out.printf("Classes %d, methods %d, changed %d, absent %d, ARM64 libraries %d, SIM/region calls %d%n",
                selected,methods,changed,classes.size(),compared,localOverrides);
        if (!libraries.isEmpty() || compared!=295 || !classes.isEmpty() || changed!=0 ||
                selected!=1452 || methods!=8147 || localOverrides!=0) {
            throw new IllegalStateException("Review the build profile and baseline");
        }
    }
    public static void main(String[] args) throws Exception {
        if(args.length!=2) throw new IllegalArgumentException("Expected original and candidate APK");
        new AuthSurfaceTest().verify(args[0],args[1]);
    }
}
