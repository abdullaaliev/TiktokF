// SPDX-License-Identifier: GPL-3.0-only
import com.android.tools.smali.dexlib2.AccessFlags;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.FieldReference;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;
import java.io.BufferedInputStream;
import java.util.*;
import java.util.zip.ZipFile;

/** Check the compile-only declarations against the packaged HushFeed extension.
 * No app classes, credentials or network connections are needed. */
public final class ExtensionApiTest {
    private static final String EXT = "Lapp/morphe/extension/";
    private static final String BRIDGE = EXT+"tiktok/download/TiktokFBridge;";
    private final Map<String,ClassDef> classes = new HashMap<>();
    private final Set<String> local = new HashSet<>();
    private final Set<String> seen = new TreeSet<>();
    private int calls, fields, incoming;

    private void resolve(String owner, String signature, boolean field, boolean isStatic) {
        for (String type=owner; type!=null && type.startsWith(EXT);) {
            ClassDef target=classes.get(type);
            if (target==null) break;
            if (field) {
                for (var f:target.getFields())
                    if (f.toString().equals(type+signature) && AccessFlags.STATIC.isSet(f.getAccessFlags())==isStatic) return;
            } else {
                for (var m:target.getMethods())
                    if (m.toString().equals(type+signature) && AccessFlags.STATIC.isSet(m.getAccessFlags())==isStatic) return;
            }
            type=target.getSuperclass();
        }
        throw new IllegalStateException("Extension declaration mismatch: "+owner+signature);
    }

    private void check(ZipFile archive) throws Exception {
        // The patcher also places shared utilities in classes58, alongside the
        // patched code. Only index app.morphe.extension classes from these files.
        for (int index=58;index<=61;index++) {
            var entry=archive.getEntry("classes"+index+".dex");
            if(entry==null)throw new IllegalStateException("Expected a 47.9.3 build");
            try(var in=new BufferedInputStream(archive.getInputStream(entry))) {
                for(var cls:DexBackedDexFile.fromInputStream(null,in).getClasses()) {
                    if (!cls.getType().startsWith(EXT)) continue;
                    if(classes.put(cls.getType(),cls)!=null) throw new IllegalStateException("Duplicate extension class");
                    if(index==61)local.add(cls.getType());
                }
            }
        }
        if(!local.contains(BRIDGE))throw new IllegalStateException("Missing TiktokF extension");
        for (var cls:classes.values()) {
            boolean ours=local.contains(cls.getType());
            for(var method:cls.getMethods()) {
                var body=method.getImplementation();
                if(body==null)continue;
                for(var item:body.getInstructions()) {
                    if(!(item instanceof ReferenceInstruction r))continue;
                    var ref=r.getReference();
                    if(ref instanceof MethodReference call) {
                        String owner=call.getDefiningClass();
                        if(!owner.startsWith(EXT))continue;
                        if(ours && !local.contains(owner))calls++;
                        else if(!ours && owner.equals(BRIDGE)){incoming++;seen.add(call.toString());}
                        else continue;
                        resolve(owner,call.toString().substring(owner.length()),false,
                                item.getOpcode().name().startsWith("INVOKE_STATIC"));
                    } else if(ours && ref instanceof FieldReference f) {
                        String owner=f.getDefiningClass();
                        if(!owner.startsWith(EXT) || local.contains(owner))continue;
                        fields++;
                        resolve(owner,f.toString().substring(owner.length()),true,item.getOpcode().name().startsWith("S"));
                    }
                }
            }
        }
        System.out.printf("TiktokF: %d classes, %d external calls, %d external fields, %d HushFeed links%n",
                local.size(),calls,fields,incoming);
        if(archive.getEntry("classes62.dex")!=null || calls==0 || fields==0 || incoming!=8 || seen.size()!=8)
            throw new IllegalStateException("Unexpected extension layout");
    }

    public static void main(String[] args) throws Exception {
        if(args.length!=1)throw new IllegalArgumentException("Expected a TiktokF APK");
        try (var archive=new ZipFile(args[0])) {new ExtensionApiTest().check(archive);}
    }
}
