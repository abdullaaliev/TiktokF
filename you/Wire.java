// SPDX-License-Identifier: GPL-3.0-only
import com.android.tools.smali.dexlib2.Opcode;
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction10x;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction3rc;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.*;
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction3rc;
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef;
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod;
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference;
import com.android.tools.smali.dexlib2.writer.io.FileDataStore;
import com.android.tools.smali.dexlib2.writer.pool.DexPool;
import java.io.BufferedInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Entry points in the feed player of the pinned 47.9.3 build. No other controllers. */
public final class Wire {
    static final String PLAYER = "Lcom/ss/android/ugc/aweme/feed/controller/PlayerController;";
    static final String FEED = "Ldev/tiktokf/you/Feed;";
    static final String STRING = "Ljava/lang/String;";
    static final Map<String,String> EVENTS = Map.of(
        "onPlaying(" + STRING + ")V", "playing",
        "onPlayProgressChange(" + STRING + "JJ)V", "playing",
        "onPause()V", "pause",
        "onDestroyView()V", "pause"
    );
    private static String event(Method m) {
        return m.getDefiningClass().equals(PLAYER) ? EVENTS.get(m.toString().substring(PLAYER.length()+2)) : null;
    }
    private static ImmutableMethodReference target(String name) {
        return new ImmutableMethodReference(FEED, name, name.equals("playing")
            ? List.of("Ljava/lang/Object;",STRING) : List.of("Ljava/lang/Object;"), "V");
    }
    private static int first(Method m) {
        if ((m.getAccessFlags() & 9) != 1 || m.getImplementation() == null)
            throw new IllegalArgumentException("Expected a public instance method " + m.getName());
        int receiver = m.getImplementation().getRegisterCount() - 1;
        for (CharSequence p : m.getParameterTypes())
            receiver -= p.toString().matches("[JD]") ? 2 : 1;
        if (receiver < 0) throw new IllegalStateException("Invalid register count");
        return receiver;
    }
    private static Method connect(Method m,String name) {
        var ref = target(name);
        var body = new MutableMethodImplementation(m.getImplementation());
        // Keep the original payload alignment. Original branches and try blocks keep
        // their original labels, so an internal loop never re-enters the callback.
        body.addInstruction(0,new BuilderInstruction10x(Opcode.NOP));
        body.addInstruction(0,new BuilderInstruction3rc(Opcode.INVOKE_STATIC_RANGE, first(m),
                ref.getParameterTypes().size(),ref));
        return new ImmutableMethod(m.getDefiningClass(),m.getName(),m.getParameters(),m.getReturnType(),
                m.getAccessFlags(),m.getAnnotations(),m.getHiddenApiRestrictions(),body);
    }
    private static DexBackedDexFile read(Path file) throws Exception {
        try (var in = new BufferedInputStream(Files.newInputStream(file))) {
            return DexBackedDexFile.fromInputStream(null,in);
        }
    }
    private static void check(DexBackedDexFile dex, Map<String,List<Opcode>> originals) {
        for (ClassDef c : dex.getClasses()) if (c.getType().equals(PLAYER)) {
            for (Method m : c.getMethods()) if (event(m) != null) {
                var ops = m.getImplementation().getInstructions().iterator();
                var ref = target(event(m));
                if (!(ops.next() instanceof Instruction3rc call)
                        || call.getOpcode()!=Opcode.INVOKE_STATIC_RANGE || !ref.equals(call.getReference())
                        || call.getStartRegister()!=first(m) || call.getRegisterCount()!=ref.getParameterTypes().size()
                        || ops.next().getOpcode()!=Opcode.NOP)
                    throw new IllegalStateException("Missing callback " + m.getName());
                for (Opcode expected : originals.remove(m.toString()))
                    if (ops.next().getOpcode()!=expected) throw new IllegalStateException("Changed body " + m);
                if (ops.hasNext()) throw new IllegalStateException("Unexpected instructions " + m);
            }
        }
        if (!originals.isEmpty()) throw new IllegalStateException("Missing feed controller");
    }
    public static void main(String[] args) throws Exception {
        var in = read(Path.of(args[0]));
        var out = Path.of(args[1]);
        if (Files.exists(out)) throw new IllegalStateException("Use a fresh output file");
        var pending = new HashMap<String,List<Opcode>>();
        var pool = new DexPool(in.getOpcodes());
        for (ClassDef c : in.getClasses()) {
            if (!c.getType().equals(PLAYER)) { pool.internClass(c); continue; }
            var methods = new ArrayList<Method>();
            for (Method m : c.getMethods()) {
                String name = event(m);
                if (name == null) { methods.add(m); continue; }
                var ops = new ArrayList<Opcode>();
                for (var i : m.getImplementation().getInstructions()) ops.add(i.getOpcode());
                pending.put(m.toString(),ops);
                methods.add(connect(m,name));
            }
            pool.internClass(new ImmutableClassDef(c.getType(),c.getAccessFlags(),c.getSuperclass(),
                    c.getInterfaces(),c.getSourceFile(),c.getAnnotations(),c.getFields(),methods));
        }
        if (pending.size()!=EVENTS.size()) throw new IllegalStateException("Different player version");
        var store = new FileDataStore(out.toFile());
        try { pool.writeTo(store); } finally { store.close(); }
        var output = read(out);
        if (output.getClasses().size()!=in.getClasses().size()
                || output.getMethodSection().size()!=in.getMethodSection().size()+2)
            throw new IllegalStateException("Unexpected DEX inventory");
        check(output,pending);
        System.out.println("Verified "+EVENTS.size()+" player callbacks, original instruction sequences preserved");
    }
}
