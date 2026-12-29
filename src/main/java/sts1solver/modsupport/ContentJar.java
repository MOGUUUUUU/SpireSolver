package sts1solver.modsupport;

import com.megacrit.cardcrawl.cards.AbstractCard;
import com.megacrit.cardcrawl.cards.CardGroup;
import com.megacrit.cardcrawl.characters.AbstractPlayer;
import com.megacrit.cardcrawl.dungeons.AbstractDungeon;
import com.megacrit.cardcrawl.monsters.AbstractMonster;
import javassist.bytecode.*;
import sts1solver.mirror.ModStatics;
import sts1solver.mirror.Statics;
import sts1solver.util.Provenance;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.*;

/**
 * A deliberately small compatibility contract for local content. Inspect the
 * whole JAR (including helpers) without running class initializers. A successful
 * scan alone is insufficient: check the actual loaded types and mirror layout
 * before allowing even one simulated action. This is not a hostile-code sandbox.
 */
public final class ContentJar {
    private static final String GAME="com.megacrit.cardcrawl.";
    private static final Map<File,ContentJar> cache=new HashMap<>();
    private final Set<Class<?>> types=new HashSet<>();
    private String failure;
    private boolean card;

    private final File source;

    private ContentJar(File file) { source=file; }

    // MTS may define a class without a CodeSource. In that case require a
    // unique backing resource from the exact local archive we inspected.
    private boolean fromSource(Class<?> type) {
        try {
            java.security.CodeSource code=type.getProtectionDomain().getCodeSource();
            java.net.URL url=code==null?null:code.getLocation();
            if(url==null) {
                String name=type.getName().replace('.','/')+".class";
                Enumeration<java.net.URL> entries=type.getClassLoader().getResources(name);
                if(!entries.hasMoreElements()) return false;
                java.net.URLConnection resource=entries.nextElement().openConnection();
                if(entries.hasMoreElements() || !(resource instanceof java.net.JarURLConnection)) return false;
                url=((java.net.JarURLConnection)resource).getJarFileURL();
            }
            return "file".equals(url.getProtocol()) && java.nio.file.Files.isSameFile(
                    source.toPath(),new File(url.toURI()).toPath());
        } catch(Exception error) {
            return false;
        }
    }

    static synchronized ContentJar read(File file) {
        ContentJar jar=cache.get(file);
        if(jar==null) {
            jar=new ContentJar(file);
            try {
                jar.failure=NonCombatJar.inspect(file,jar);
                if(jar.failure.isEmpty() && !jar.card) jar.failure="未识别的内容类型";
            } catch(Exception | LinkageError error) {
                jar.failure="无法检查内容包 "+error;
            }
            cache.put(file,jar);
        }
        return jar;
    }

    // Only put statics from fully inspected content in the combat fingerprint.
    public static boolean covers(File file,Class<?> type) {
        ContentJar jar=read(file);
        return jar.failure.isEmpty() && jar.types.contains(type);
    }

    private static boolean known(String type,Set<String> own) {
        if(own.contains(type)) return true;
        if(type.startsWith(GAME)) {
            String name=type.substring(GAME.length());
            return name.startsWith("cards.") || name.startsWith("actions.common.")
                    || name.startsWith("powers.") || name.equals("actions.GameActionManager")
                    || name.startsWith("actions.AbstractGameAction") || name.equals("core.AbstractCreature")
                    || name.equals("characters.AbstractPlayer") || name.equals("monsters.AbstractMonster")
                    || name.equals("dungeons.AbstractDungeon");
        }
        return type.equals("java.lang.Object") || type.equals("java.lang.String")
                || type.equals("java.lang.Math") || type.equals("java.lang.Boolean")
                || type.equals("basemod.abstracts.CustomCard") || type.equals("basemod.BaseMod")
                || type.equals("basemod.interfaces.EditCardsSubscriber")
                || type.equals("com.evacipated.cardcrawl.modthespire.lib.SpireInitializer");
    }

    String check(ClassFile cls,Set<String> own) throws BadBytecode {
        Class<?> type=ModStatics.resolve(cls.getName());
        if(type==null || Provenance.shipsInGame(cls.getName()) || !fromSource(type)) return "unresolved or shadowed class";
        types.add(type);
        card|=AbstractCard.class.isAssignableFrom(type);
        for(Field field:type.getDeclaredFields()) {
            // A custom mutable instance field is absent from the game's card
            // digest. Refuse it until its value can be compared on every step.
            if(!Modifier.isStatic(field.getModifiers()) && !Modifier.isFinal(field.getModifiers()))
                return "无法复核 "+field.getName();
            Class<?> t=field.getType();
            if(t.isPrimitive() || t==String.class) continue;
            int flags=field.getModifiers();
            if(Modifier.isStatic(flags) && Modifier.isFinal(flags) && t==int[].class) continue;
            return "无法隔离 "+field.getName();
        }
        ConstPool cp=cls.getConstPool();
        for(int i=1;i<cp.getSize();i++) {
            int tag=cp.getTag(i);
            if(tag==ConstPool.CONST_Class) {
                String name=cp.getClassInfo(i);
                if(!known(name,own)) return name;
            } else if(tag==ConstPool.CONST_InvokeDynamic || tag==ConstPool.CONST_MethodHandle)
                return "dynamic code";
            else if(tag==ConstPool.CONST_Utf8) {
                String text=cp.getUtf8Info(i);
                if(text.contains("SpirePatch") || text.contains("SpireInstrument")) return "patch";
            }
        }
        for(Object member:cls.getMethods()) {
            MethodInfo method=(MethodInfo)member;
            if((method.getAccessFlags()&AccessFlag.NATIVE)!=0) return "native method";
            if(method.getCodeAttribute()==null) continue;
            CodeIterator code=method.getCodeAttribute().iterator();
            while(code.hasNext()) {
                int pc=code.next(), op=code.byteAt(pc);
                if(op>=Opcode.GETSTATIC && op<=Opcode.PUTFIELD) {
                    int ref=code.u16bitAt(pc+1);
                    String owner=cp.getFieldrefClassName(ref), field=cp.getFieldrefName(ref);
                    if(op==Opcode.PUTSTATIC || op==Opcode.GETSTATIC) {
                        // Resolve inherited statics to their declaring class. A field
                        // accessed via a subclass may really belong to the game.
                        if(owner.equals(GAME+"dungeons.AbstractDungeon") && op==Opcode.GETSTATIC
                                && field.equals("actionManager")) continue;
                        Class<?> c=ModStatics.resolve(owner);
                        Field f=c==null?null:sts1solver.reflect.Reflect.find(c,field);
                        if(f==null || !own.contains(f.getDeclaringClass().getName())
                                && !(op==Opcode.GETSTATIC && f.isEnumConstant())) return owner+"."+field;
                    } else if(!own.contains(owner) && !owner.equals(GAME+"cards.AbstractCard")) return owner+"."+field;
                } else if(op>=Opcode.INVOKEVIRTUAL && op<=Opcode.INVOKEINTERFACE) {
                    if(op==Opcode.INVOKEINTERFACE) return "interface call";
                    int ref=code.u16bitAt(pc+1);
                    String owner=cp.getMethodrefClassName(ref), name=cp.getMethodrefName(ref);
                    if(name.equals("<init>")) {
                        if(owner.startsWith(GAME) && !owner.startsWith(GAME+"cards.")
                                && !owner.startsWith(GAME+"actions.common.") && !owner.startsWith(GAME+"powers."))
                            return owner;
                    } else if(own.contains(owner)) {
                        if(name.equals("receiveEditCards") || name.equals("initialize")) return name;
                        // A method reference on a mod class can actually target
                        // inherited game code, including calls with side effects.
                        if(!ownMethod(owner,name,cp.getMethodrefType(ref),own)) return owner+"."+name;
                    } else if(owner.equals("basemod.BaseMod")) {
                        if(!(name.equals("subscribe") && method.getName().equals("initialize")
                                || name.equals("addCard") && method.getName().equals("receiveEditCards"))) return name;
                    } else if(!(owner.equals(GAME+"actions.GameActionManager") && (name.equals("addToBottom")
                            || name.equals("addToTop")) || owner.equals("java.lang.Math") && !name.equals("random")
                            || owner.equals("java.lang.Boolean") && name.equals("getBoolean")
                            || owner.equals("java.lang.String") && name.equals("equals"))) return owner+"."+name;
                }
            }
        }
        return null;
    }

    private static boolean ownMethod(String owner,String name,String desc,Set<String> own) {
        for(Class<?> c=ModStatics.resolve(owner);c!=null;c=c.getSuperclass()) {
            if(!own.contains(c.getName())) {
                return AbstractCard.class.isAssignableFrom(c)
                        && (name.equals("addToBot") || name.equals("addToTop"))
                        && desc.equals("(Lcom/megacrit/cardcrawl/actions/AbstractGameAction;)V");
            }
            for(java.lang.reflect.Method m:c.getDeclaredMethods()) {
                if(m.getName().equals(name) && java.lang.invoke.MethodType.methodType(
                        m.getReturnType(),m.getParameterTypes()).toMethodDescriptorString().equals(desc)) return true;
            }
        }
        return false;
    }

    String blocker(Set<Class<?>> accepted) throws IllegalAccessException {
        if(!failure.isEmpty()) return failure;
        Set<Object> arrays=Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>());
        for(Class<?> type:types) {
            if(!accepted.add(type)) return "重复类 "+type.getName();
            for(Field f:type.getDeclaredFields()) {
                int flags=f.getModifiers();
                if(!Modifier.isStatic(flags) || Modifier.isFinal(flags) && !f.getType().isArray()) continue;
                Statics.Kind kind=f.getType().isArray()?Statics.Kind.MUTABLE_CONTAINER:Statics.Kind.VALUE;
                boolean mirrored=false;
                for(Statics.Spec spec:Statics.specs()) if(spec.field.equals(f) && spec.kind==kind) {
                    Object value=spec.field.get(null);
                    if(kind==Statics.Kind.MUTABLE_CONTAINER && (value==null || ((int[])value).length>4096 || !arrays.add(value)))
                        return "无效或过大的数组 "+f.getName();
                    mirrored=true;
                    break;
                }
                if(!mirrored) return "未隔离 "+f;
            }
        }
        return null;
    }

    static String unaccounted(Set<Class<?>> accepted) {
        AbstractPlayer p=AbstractDungeon.player;
        if(p==null || p.isDead || p.currentHealth<=0 || p.cardInUse!=null
                || AbstractDungeon.actionManager==null || AbstractDungeon.actionManager.turnHasEnded
                || AbstractDungeon.getMonsters()==null || !sts1solver.search.VanillaOpening.ready()
                && !sts1solver.drive.Driver.settleBlock().isEmpty()) return "战斗未就绪";
        List<Object> all=new ArrayList<>();
        all.add(p);
        all.add(p.stance);
        all.addAll(p.orbs);
        all.addAll(p.relics);
        all.addAll(p.blights);
        all.addAll(p.potions);
        all.addAll(p.powers);
        for(CardGroup g:new CardGroup[]{p.masterDeck,p.hand,p.drawPile,p.discardPile,p.exhaustPile,p.limbo})
            all.addAll(g.group);
        for(AbstractMonster m:AbstractDungeon.getMonsters().monsters) {
            all.add(m);
            all.addAll(m.powers);
        }
        for(Object o:all) if(o!=null && !accepted.contains(o.getClass())
                && !Provenance.shipsInGame(o.getClass().getName())) return "来源未知 "+o.getClass().getName();
        return null;
    }
}
