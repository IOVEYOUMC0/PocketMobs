import java.lang.classfile.ClassFile;
import java.lang.classfile.constantpool.InterfaceMethodRefEntry;
import java.lang.classfile.constantpool.MemberRefEntry;
import java.lang.classfile.constantpool.MethodHandleEntry;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipFile;

import static java.lang.invoke.MethodHandleInfo.*;

/** JDK 25 test utility. Resolve the packaged plugin's actual member descriptors without starting a world. */
public final class ApiLinkage
{
    private record Member(String owner, String name, String descriptor, int kind, boolean isInterface)
    {
        void verify(ClassLoader loader) throws ReflectiveOperationException
        {
            Class<?> type = Class.forName(owner, false, loader);
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            if (kind >= REF_getField && kind <= REF_putStatic)
            {
                Class<?> result = MethodType.fromMethodDescriptorString("()" + descriptor, loader).returnType();
                switch (kind)
                {
                    case REF_getStatic -> lookup.findStaticGetter(type, name, result);
                    case REF_getField -> lookup.findGetter(type, name, result);
                    case REF_putStatic -> lookup.findStaticSetter(type, name, result);
                    case REF_putField -> lookup.findSetter(type, name, result);
                }
                return;
            }
            if (type.isInterface() != isInterface)
                throw new IncompatibleClassChangeError(owner + " class/interface kind changed");
            MethodType signature = MethodType.fromMethodDescriptorString(descriptor, loader);
            if (name.equals("<init>")) lookup.findConstructor(type, signature);
            else if (kind == REF_invokeStatic) lookup.findStatic(type, name, signature);
            else lookup.findVirtual(type, name, signature);
        }
    }

    private static void recordReference(Set<Member> members, MemberRefEntry ref, int kind)
    {
        String owner = ref.owner().asInternalName().replace('/', '.');
        if (owner.startsWith("org.bukkit.") || owner.startsWith("io.papermc.")
                || owner.startsWith("com.destroystokyo.") || owner.startsWith("net.kyori."))
            members.add(new Member(owner, ref.name().stringValue(), ref.type().stringValue(),
                    kind, ref instanceof InterfaceMethodRefEntry));
    }

    private static Set<Member> references(Path archive) throws Exception
    {
        Set<Member> members = new HashSet<>();
        try (ZipFile zip = new ZipFile(archive.toFile()))
        {
            for (var entry : zip.stream().filter(e -> e.getName().endsWith(".class")).toList())
            {
                var model = ClassFile.of().parse(zip.getInputStream(entry).readAllBytes());
                for (var constant : model.constantPool())
                    if (constant instanceof MethodHandleEntry handle)
                        recordReference(members, handle.reference(), handle.kind());
                for (var method : model.methods())
                {
                    if (method.code().isEmpty()) continue;
                    for (var element : method.code().get())
                    {
                        if (element instanceof InvokeInstruction call)
                            recordReference(members, call.method(), switch (call.opcode())
                            {
                                case INVOKESTATIC -> REF_invokeStatic;
                                case INVOKEINTERFACE -> REF_invokeInterface;
                                case INVOKEVIRTUAL -> REF_invokeVirtual;
                                case INVOKESPECIAL -> REF_invokeSpecial;
                                default -> throw new IllegalStateException(call.toString());
                            });
                        if (element instanceof FieldInstruction field)
                            recordReference(members, field.field(), switch (field.opcode())
                            {
                                case GETSTATIC -> REF_getStatic;
                                case GETFIELD -> REF_getField;
                                case PUTSTATIC -> REF_putStatic;
                                case PUTFIELD -> REF_putField;
                                default -> throw new IllegalStateException(field.toString());
                            });
                    }
                }
            }
        }
        if (members.isEmpty()) throw new IllegalArgumentException("No Paper API references found");
        return members;
    }

    public static void main(String[] args) throws Exception
    {
        if (args.length < 2) throw new IllegalArgumentException("Expected the plugin jar and server libraries folder(s)");
        Set<Member> members = references(Path.of(args[0]));
        int errors = 0;
        for (int i = 1; i < args.length; i++)
        {
            Path libraries = Path.of(args[i]).toAbsolutePath();
            URL[] urls;
            try (var files = Files.walk(libraries))
            {
                var jars = files.filter(path -> path.toString().endsWith(".jar")).sorted().toList();
                urls = new URL[jars.size()];
                for (int j = 0; j < jars.size(); j++) urls[j] = jars.get(j).toUri().toURL();
            }
            int failed = 0;
            try (var loader = new URLClassLoader(urls, ClassLoader.getPlatformClassLoader()))
            {
                for (Member member : members)
                {
                    try { member.verify(loader); }
                    catch (LinkageError | ReflectiveOperationException | TypeNotPresentException error)
                    {
                        if (++failed <= 8) System.out.println(member + " " + error);
                    }
                }
            }
            errors += failed;
            System.out.printf("%s  %s  references=%d  failures=%d%n",
                    failed == 0 ? "PASS" : "FAIL", libraries.getParent().getFileName(), members.size(), failed);
        }
        if (errors != 0) throw new IllegalStateException("Unresolvable server API members: " + errors);
    }
}
