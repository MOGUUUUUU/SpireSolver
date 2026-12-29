package sts1solver.modsupport;

import javassist.bytecode.AnnotationsAttribute;
import javassist.bytecode.ClassFile;
import javassist.bytecode.CodeIterator;
import javassist.bytecode.ConstPool;
import javassist.bytecode.MethodInfo;
import javassist.bytecode.Opcode;
import javassist.bytecode.BadBytecode;
import javassist.bytecode.AccessFlag;
import javassist.bytecode.annotation.Annotation;
import javassist.bytecode.annotation.ClassMemberValue;
import javassist.bytecode.annotation.MemberValue;
import javassist.bytecode.annotation.StringMemberValue;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Recognize a small, positive set of presentation APIs without defining mod
 * classes or running their initializers. This is a compatibility heuristic,
 * not a sandbox. Unrecognized dependencies require review.
 */
final class NonCombatJar {
    private NonCombatJar() {}
    private static final String GAME="com.megacrit.cardcrawl.";
    private static final String MTS="com.evacipated.cardcrawl.modthespire.lib.";
    private static final Pattern TYPE=Pattern.compile("L([\\w$]+(?:/[\\w$]+)+)[;<]");
    private static final Set<String> UI=new HashSet<>(Arrays.asList(
            GAME+"map.MapRoomNode", GAME+"screens.DungeonMapScreen", GAME+"screens.mainMenu.MainMenuScreen",
            GAME+"helpers.FontHelper", GAME+"helpers.ImageMaster", GAME+"helpers.Hitbox",
            GAME+"helpers.input.InputHelper", GAME+"localization.UIStrings"));
    private static final Set<String> API=new HashSet<>(Arrays.asList(
            "basemod.BaseMod","basemod.IUIElement","basemod.ModPanel","basemod.ModLabel",
            "basemod.ModButton","basemod.ModToggleButton","basemod.ModLabeledToggleButton",
            "basemod.interfaces.ISubscriber","basemod.interfaces.PostInitializeSubscriber",
            "basemod.interfaces.RenderSubscriber","basemod.interfaces.PreRenderSubscriber",
            "basemod.interfaces.PostRenderSubscriber","basemod.interfaces.EditStringsSubscriber",
            MTS+"SpireInitializer",MTS+"SpireConfig",MTS+"SpirePatch",MTS+"SpirePatch2",
            MTS+"SpirePrefixPatch",MTS+"SpirePostfixPatch",MTS+"SpireField",MTS+"SpireField$DefaultValue",
            GAME+"core.Settings",GAME+"core.Settings$GameLanguage"));

    // Empty means every class was inspected, including anonymous and nested helpers.
    static String inspect(File file) throws IOException, BadBytecode {
        return inspect(file,null);
    }

    static String inspect(File file,ContentJar content) throws IOException, BadBytecode {
        try(JarFile jar=new JarFile(file,false)) {
            Set<String> own=new HashSet<>();
            Enumeration<JarEntry> entries=jar.entries();
            long bytes=0;
            while(entries.hasMoreElements()) {
                JarEntry entry=entries.nextElement();
                String path=entry.getName();
                if(entry.isDirectory()) continue;
                if(path.endsWith(".jar") || path.endsWith(".dll") || path.endsWith(".so")
                        || path.endsWith(".dylib") || path.startsWith("META-INF/services/"))
                    return "embedded code "+path;
                if(!path.endsWith(".class")) continue;
                String name=path.substring(0,path.length()-6).replace('/','.');
                if(name.startsWith(GAME) || name.startsWith("basemod.") || name.startsWith("sts1solver.")
                        || name.startsWith("com.evacipated.") || name.startsWith("com.badlogic.")
                        || name.startsWith("java.") || name.startsWith("META-INF.") || !own.add(name))
                    return "ambiguous class "+name;
                if(entry.getSize()<0 || entry.getSize()>1024*1024 || (bytes+=entry.getSize())>16*1024*1024
                        || own.size()>2048) return "inspection limit";
            }
            if(own.isEmpty()) return "no classes to inspect";
            for(String name:own) {
                JarEntry entry=jar.getJarEntry(name.replace('.','/')+".class");
                try(DataInputStream in=new DataInputStream(new BufferedInputStream(jar.getInputStream(entry)))) {
                    ClassFile cls=new ClassFile(in);
                    if(!name.equals(cls.getName())) return "class name mismatch "+name;
                    String reason=content==null?check(cls,own):content.check(cls,own);
                    if(reason!=null) return name+" references "+reason;
                }
            }
            return "";
        }
    }

    private static boolean known(String type,Set<String> own) {
        if(own.contains(type) || UI.contains(type) || API.contains(type)) return true;
        if(type.startsWith("java.lang.") && type.indexOf('.',10)<0)
            return !type.startsWith("java.lang.Thread") && !type.equals("java.lang.ClassLoader")
                    && !type.equals("java.lang.Runtime") && !type.equals("java.lang.ProcessBuilder");
        return type.startsWith("java.util.") || type.startsWith("java.text.")
                || type.startsWith("com.badlogic.gdx.graphics.") || type.startsWith("com.badlogic.gdx.math.")
                || type.startsWith("com.badlogic.gdx.utils.") && !type.contains("reflect.")
                || type.equals("com.badlogic.gdx.Gdx") || type.equals("com.badlogic.gdx.Graphics")
                || type.startsWith("org.apache.logging.log4j.");
    }

    private static String check(ClassFile cls,Set<String> own) throws BadBytecode {
        AnnotationsAttribute annotations=(AnnotationsAttribute)cls.getAttribute(AnnotationsAttribute.visibleTag);
        if(annotations!=null) for(Annotation a:annotations.getAnnotations()) {
            if(!a.getTypeName().equals(MTS+"SpirePatch") && !a.getTypeName().equals(MTS+"SpirePatch2")) continue;
            // cls="..." is a string, not a JVM class reference.
            MemberValue clz=a.getMemberValue("clz"), text=a.getMemberValue("cls");
            if((clz==null)==(text==null)) return "ambiguous patch target";
            String target=clz!=null?((ClassMemberValue)clz).getValue():((StringMemberValue)text).getValue();
            String method=((StringMemberValue)a.getMemberValue("method")).getValue();
            if(!UI.contains(target) || !(method.equals("render") || method.equals("renderMap")
                    || method.equals("update") && (target.equals(GAME+"map.MapRoomNode")
                    || target.equals(GAME+"screens.DungeonMapScreen"))))
                return "patch "+target+"."+method;
        }
        ConstPool cp=cls.getConstPool();
        for(int i=1;i<cp.getSize();i++) {
            int tag=cp.getTag(i);
            if(tag==ConstPool.CONST_Class) {
                String type=cp.getClassInfo(i);
                if(!type.startsWith("[") && !known(type,own)) return type;
            } else if(tag==ConstPool.CONST_Utf8) {
                // Includes signatures, implemented hooks and annotation-only references.
                Matcher types=TYPE.matcher(cp.getUtf8Info(i));
                while(types.find()) {
                    String type=types.group(1).replace('/','.');
                    if(!known(type,own)) return type;
                }
            } else if(tag==ConstPool.CONST_Fieldref) {
                String owner=cp.getFieldrefClassName(i), field=cp.getFieldrefName(i);
                if(owner.equals("basemod.BaseMod") || owner.equals(GAME+"core.Settings")
                        && !field.matches("scale|xScale|yScale|WIDTH|HEIGHT|language|.*_COLOR"))
                    return owner+"."+field;
            } else if(tag==ConstPool.CONST_Methodref || tag==ConstPool.CONST_InterfaceMethodref) {
                boolean iface=tag==ConstPool.CONST_InterfaceMethodref;
                String owner=iface?cp.getInterfaceMethodrefClassName(i):cp.getMethodrefClassName(i);
                String method=iface?cp.getInterfaceMethodrefName(i):cp.getMethodrefName(i);
                if(owner.equals("basemod.BaseMod") && !method.matches("subscribe|registerModBadge|loadCustomStringsFile")
                        || owner.equals("java.lang.Class") && !method.matches("getName|getSimpleName")
                        || owner.equals("java.lang.System") && !method.matches("currentTimeMillis|nanoTime|arraycopy")
                        || owner.equals(GAME+"core.Settings") || owner.equals(GAME+"helpers.input.InputHelper")
                        || owner.equals("com.badlogic.gdx.math.MathUtils") && method.startsWith("random"))
                    return owner+"."+method;
            }
        }
        // The same field reference can be a harmless read or an input override.
        for(Object member:cls.getMethods()) {
            MethodInfo method=(MethodInfo)member;
            if((method.getAccessFlags()&AccessFlag.NATIVE)!=0) return "native method "+method.getName();
            if(method.getCodeAttribute()==null) continue;
            CodeIterator code=method.getCodeAttribute().iterator();
            while(code.hasNext()) {
                int pc=code.next(), op=code.byteAt(pc);
                if(op!=Opcode.PUTFIELD && op!=Opcode.PUTSTATIC) continue;
                int ref=code.u16bitAt(pc+1);
                String owner=cp.getFieldrefClassName(ref);
                if(!own.contains(owner)) return "write to "+owner+"."+cp.getFieldrefName(ref);
            }
        }
        return null;
    }
}
