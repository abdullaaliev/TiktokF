// SPDX-License-Identifier: GPL-3.0-only
import com.android.tools.smali.dexlib2.Opcode;
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.*;
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction3rc;
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef;
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod;
import com.android.tools.smali.dexlib2.writer.io.FileDataStore;
import com.android.tools.smali.dexlib2.writer.pool.DexPool;
import java.io.BufferedInputStream;
import java.nio.file.*;
import java.util.*;

/**
 * Independently normalize the two DEX files after undoing the four expected
 * insertions in memory. Any unrelated change to a class, method, annotation or
 * field causes the byte comparison to fail. Never writes over an APK or DEX input.
 */
final class ComparePlayer {
    private static final String PLAYER="Lcom/ss/android/ugc/aweme/feed/controller/PlayerController;";
    private static final Map<String,String> calls=Map.of(
        "onPlayProgressChange(Ljava/lang/String;JJ)V", "playing(Ljava/lang/Object;Ljava/lang/String;)V",
        "onPlaying(Ljava/lang/String;)V", "playing(Ljava/lang/Object;Ljava/lang/String;)V",
        "onPause()V", "pause(Ljava/lang/Object;)V",
        "onDestroyView()V", "pause(Ljava/lang/Object;)V");
    static int n;
    static Method undo(Method m){
        String member=m.toString().substring(PLAYER.length()+2);
        if(!calls.containsKey(member))return m;
        var b=new MutableMethodImplementation(m.getImplementation());
        var first=(Instruction3rc)b.getInstructions().get(0);
        if(first.getOpcode()!=Opcode.INVOKE_STATIC_RANGE ||
             !first.getReference().toString().equals("Ldev/tiktokf/you/Feed;->"+calls.get(member)) ||
             b.getInstructions().get(1).getOpcode()!=Opcode.NOP)throw new IllegalStateException(member);
        b.removeInstruction(1);
        b.removeInstruction(0);
        n++;
        return new ImmutableMethod(m.getDefiningClass(),m.getName(),m.getParameters(),m.getReturnType(),
            m.getAccessFlags(),m.getAnnotations(),m.getHiddenApiRestrictions(),b);
    }
    static void normalize(Path path,Path target,boolean reverse) throws Exception{
        DexBackedDexFile dex;
        try(var in=new BufferedInputStream(Files.newInputStream(path))){dex=DexBackedDexFile.fromInputStream(null,in);}
        var pool=new DexPool(dex.getOpcodes());
        int methodCount=0;
        for(ClassDef c:dex.getClasses()){
            for(Method m:c.getMethods()) methodCount++;
            if(!reverse||!c.getType().equals(PLAYER)){pool.internClass(c);continue;}
            List<Method> ms=new ArrayList<>();
            for(Method m:c.getMethods())ms.add(undo(m));
            pool.internClass(new ImmutableClassDef(c.getType(),c.getAccessFlags(),c.getSuperclass(),c.getInterfaces(),
                c.getSourceFile(),c.getAnnotations(),c.getFields(),ms));
        }
        var store=new FileDataStore(target.toFile());
        try{pool.writeTo(store);}finally{store.close();}
        System.out.println("Classes "+dex.getClasses().size()+", defined methods "+methodCount+", removed panel callbacks "+n);
    }
    public static void main(String[] args)throws Exception{
        Path p=Files.createTempDirectory(Path.of(args[2]),"compare-");
        normalize(Path.of(args[0]),p.resolve("normal-a.dex"),false);
        normalize(Path.of(args[1]),p.resolve("normal-b.dex"),true);
        if(n!=4)throw new AssertionError();
        long first=Files.mismatch(p.resolve("normal-a.dex"),p.resolve("normal-b.dex"));
        if(first>=0)throw new IllegalStateException("Unexpected change in player DEX at byte "+first);
        System.out.println("Normalized DEX files match after removing the four feed entries");
    }
}
