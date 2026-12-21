import com.android.tools.smali.dexlib2.Opcode;
import com.android.tools.smali.dexlib2.AccessFlags;
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation;
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction3rc;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.Instruction;
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef;
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod;
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation;
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c;
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference;
import com.android.tools.smali.dexlib2.writer.io.FileDataStore;
import com.android.tools.smali.dexlib2.writer.pool.DexPool;
import java.io.BufferedInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/** Connect TiktokFBridge exclusively to the pinned HushFeed 0.85.0 extension. */
public final class Connect {
    private static final String BASE = "Lapp/morphe/extension/tiktok/";
    private static final String DL = BASE + "download/";
    private static final String OVERLAY = BASE + "blockauthor/BlockAuthorOverlay;";
    private static final String BRIDGE = DL + "TiktokFBridge;";
    private static final String SUBMIT = "submit(Ljava/lang/String;Ljava/lang/String;I"
            + "Ljava/lang/Runnable;Ljava/lang/Runnable;)" + DL + "MediaJobScheduler$Job;";

    private record Link(String owner, String caller, String target, String bridgeMethod) {}

    private static final String PREFERENCES = "Landroid/preference/PreferenceGroup;";
    private static final Link HEADER = new Link(BASE + "settings/preference/TikTokPreferenceFragment;",
            "createMasterMenu(Landroid/content/Context;Landroid/preference/PreferenceScreen;)V",
            PREFERENCES + "->addPreference(Landroid/preference/Preference;)Z", "addHeader");

    // HushFeed 0.85.0 has separate context and home callbacks.
    private static final Link CONTEXT = new Link(DL + "MediaCache;",
            "reconcileAsync(Landroid/content/Context;)V", null, "onContextReady");
    private static final Link HOME = new Link(BASE + "navigation/HomeTabSettingsShortcut;",
            "install(Landroid/content/Context;)V", null, "onHome");
    private static final List<Link> LINKS = List.of(
        new Link(DL + "OriginalPhotos;", "startFromButton(Ljava/lang/Object;Landroid/content/Context;)V",
            DL + "QualityChoice;->offer(Ljava/lang/Object;Landroid/content/Context;)Z", "offer"),
        new Link(DL + "SaveProgress;", SUBMIT, DL + "MediaJobScheduler;->" + SUBMIT, "submit"),
        new Link(DL + "VideoDownloads;", "$r8$lambda$U6zWdI2dpHSIhcdQxHneOdfouH0",
            DL + "SaveNotice;->savedVideo(Ljava/lang/String;" + DL + "MediaFileWriter$Saved;)V", "savedVideo"),
        new Link(DL + "VideoDownloads;", "$r8$lambda$MsZcYhGjgYFMBvJbpPJGIjIXVpI",
            DL + "SavedVideoArchive;->offer(" + DL + "MediaFileWriter$Saved;Ljava/lang/Runnable;Ljava/lang/Runnable;)V", "offer"),
        new Link(OVERLAY, "createDownloadButton(Landroid/app/Activity;)Landroid/view/View;",
            OVERLAY + "->installDrag(Landroid/view/View;)V", "style"),
        CONTEXT, HOME,
        HEADER
    );

    private static Method connect(Method method, Link link) {
        var body = method.getImplementation();
        if (body == null) throw new IllegalStateException("Нет тела метода " + method);
        if (link == CONTEXT || link == HOME) {
            if (!AccessFlags.STATIC.isSet(method.getAccessFlags()) || body.getRegisterCount() < 1 ||
                    !method.getParameterTypes().equals(List.of("Landroid/content/Context;")) ||
                    !method.getReturnType().equals("V")) throw new IllegalStateException("Unexpected lifecycle callback");
            var updated = new MutableMethodImplementation(body);
            var bridge = new ImmutableMethodReference(BRIDGE, link.bridgeMethod(), method.getParameterTypes(), "V");
            // Keep the callback, including the extension's own initialization and exception handlers.
            updated.addInstruction(0, new BuilderInstruction3rc(Opcode.INVOKE_STATIC_RANGE,
                    body.getRegisterCount()-1, 1, bridge));
            return new ImmutableMethod(method.getDefiningClass(), method.getName(),method.getParameters(),
                    method.getReturnType(), method.getAccessFlags(), method.getAnnotations(),
                    method.getHiddenApiRestrictions(), updated);
        }
        var code = new ArrayList<Instruction>();
        int hits = 0, matched = 0;
        for (var instruction : body.getInstructions()) {
            boolean header = link == HEADER;
            if (instruction.getOpcode() == (header ? Opcode.INVOKE_VIRTUAL : Opcode.INVOKE_STATIC)
                    && instruction instanceof Instruction35c call
                    && call.getReference() instanceof MethodReference ref
                    && ref.toString().equals(link.target())) {
                matched++;
                // Only the first addPreference installs SettingsHeader. Keep all other rows intact.
                if (header && matched > 1) { code.add(instruction); continue; }
                var args = new ArrayList<CharSequence>();
                if (header) args.add(PREFERENCES);
                args.addAll(ref.getParameterTypes());
                var bridge = new ImmutableMethodReference(BRIDGE, link.bridgeMethod(), args, ref.getReturnType());
                code.add(new ImmutableInstruction35c(Opcode.INVOKE_STATIC, call.getRegisterCount(),
                        call.getRegisterC(), call.getRegisterD(), call.getRegisterE(),
                        call.getRegisterF(), call.getRegisterG(), bridge));
                hits++;
            } else {
                code.add(instruction);
            }
        }
        if (hits != 1 || (link == HEADER && matched != 8))
            throw new IllegalStateException("Неожиданные вызовы " + link.target() + " (" + matched + ")");
        var updated = new ImmutableMethodImplementation(body.getRegisterCount(), code,
                body.getTryBlocks(), body.getDebugItems());
        return new ImmutableMethod(method.getDefiningClass(), method.getName(), method.getParameters(),
                method.getReturnType(), method.getAccessFlags(), method.getAnnotations(),
                method.getHiddenApiRestrictions(), updated);
    }

    private static ClassDef connect(ClassDef cls, Link link) {
        var methods = new ArrayList<Method>();
        int hits = 0;
        for (var method : cls.getMethods()) {
            if (method.getName().equals(link.caller())
                    || method.toString().equals(cls.getType() + "->" + link.caller())) {
                methods.add(connect(method, link));
                hits++;
            } else {
                methods.add(method);
            }
        }
        if (hits != 1) throw new IllegalStateException("Метод не найден или неоднозначен: " + link.caller());
        return new ImmutableClassDef(cls.getType(), cls.getAccessFlags(), cls.getSuperclass(),
                cls.getInterfaces(), cls.getSourceFile(), cls.getAnnotations(), cls.getFields(), methods);
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("Connect <входной DEX HushFeed> <выходной .dex>");
        var input = Path.of(args[0]);
        var output = Path.of(args[1]).toAbsolutePath();
        if (!output.toString().endsWith(".dex") || (Files.exists(output) && Files.isSameFile(input, output))) {
            throw new IllegalArgumentException("Укажите отдельный выходной файл .dex");
        }
        DexBackedDexFile dex;
        try (var in = new BufferedInputStream(Files.newInputStream(input))) {
            dex = DexBackedDexFile.fromInputStream(null, in);
        }
        var pending = new ArrayList<>(LINKS);
        var pool = new DexPool(dex.getOpcodes());
        for (var cls : dex.getClasses()) {
            ClassDef updated = cls;
            String owner = cls.getType();
            for (var link : LINKS) {
                if (!link.owner().equals(owner)) continue;
                updated = connect(updated, link);
                pending.remove(link);
            }
            pool.internClass(updated);
        }
        if (!pending.isEmpty()) throw new IllegalStateException("Не найдены вызовы HushFeed: " + pending);
        var temp = Files.createTempFile(output.getParent(), ".connect-", ".dex");
        try {
            pool.writeTo(new FileDataStore(temp.toFile()));
            Files.move(temp, output, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
        System.out.println("Подключено вызовов HushFeed: " + LINKS.size());
    }
}
