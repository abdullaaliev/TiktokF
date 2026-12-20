// SPDX-License-Identifier: GPL-3.0-only
import com.android.tools.smali.dexlib2.Opcode;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.Instruction;
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction21c;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef;
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod;
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation;
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c;
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference;
import com.android.tools.smali.dexlib2.writer.io.FileDataStore;
import com.android.tools.smali.dexlib2.writer.pool.DexPool;
import java.io.BufferedInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

/** Match the local Android shared-settings provider to the standalone manifest. */
public final class LocalSettings {
    private static final String ORIGINAL = "com.ss.android.common.multiprocess.SHARE_PROVIDER_AUTHORITY";
    private static final String SUFFIX = "${APP_ID}";
    private static final String HOST = "LX/08O4;";

    private static Method adjust(Method method, String prefix) {
        var body = method.getImplementation();
        if (body == null) throw new IllegalStateException("Missing provider initializer");
        var instructions = new ArrayList<Instruction>();
        var seen = new HashSet<String>();
        for (Instruction instruction : body.getInstructions()) {
            if (instruction.getOpcode()==Opcode.CONST_STRING && instruction instanceof Instruction21c load
                    && load.getReference() instanceof StringReference text
                    && text.getString().startsWith(ORIGINAL)) {
                String suffix = text.getString().substring(ORIGINAL.length());
                if (!seen.add(suffix)) throw new IllegalStateException("Duplicate provider constant");
                instructions.add(new ImmutableInstruction21c(Opcode.CONST_STRING,load.getRegisterA(),
                        new ImmutableStringReference(prefix+suffix)));
            } else instructions.add(instruction);
        }
        if (!seen.equals(Set.of("",SUFFIX))) throw new IllegalStateException("Unexpected settings provider");
        var updated = new ImmutableMethodImplementation(body.getRegisterCount(),instructions,
                body.getTryBlocks(),body.getDebugItems());
        return new ImmutableMethod(method.getDefiningClass(),method.getName(),method.getParameters(),
                method.getReturnType(),method.getAccessFlags(),method.getAnnotations(),
                method.getHiddenApiRestrictions(),updated);
    }

    public static void main(String[] args) throws Exception {
        if (args.length!=3 || !args[2].matches("[a-z][a-z0-9.]+[.]settings1233"))
            throw new IllegalArgumentException("Expected public provider name from the target manifest");
        String prefix=args[2].substring(0,args[2].length()-4);
        DexBackedDexFile dex;
        try (var in=new BufferedInputStream(Files.newInputStream(Path.of(args[0])))) {
            dex=DexBackedDexFile.fromInputStream(null,in);
        }
        DexPool pool=new DexPool(dex.getOpcodes());
        int hits=0;
        for (ClassDef cls:dex.getClasses()) {
            if (!HOST.equals(cls.getType())) {pool.internClass(cls);continue;}
            var methods=new ArrayList<Method>();
            for (Method method:cls.getMethods()) {
                if (method.toString().equals(HOST+"-><clinit>()V")) {
                    methods.add(adjust(method,prefix));hits++;
                } else methods.add(method);
            }
            pool.internClass(new ImmutableClassDef(HOST,cls.getAccessFlags(),cls.getSuperclass(),
                    cls.getInterfaces(),cls.getSourceFile(),cls.getAnnotations(),cls.getFields(),methods));
        }
        if (hits!=1) throw new IllegalStateException("Missing local settings provider");
        pool.writeTo(new FileDataStore(Path.of(args[1]).toFile()));
    }
}
