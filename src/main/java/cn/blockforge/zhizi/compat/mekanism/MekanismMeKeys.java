package cn.blockforge.zhizi.compat.mekanism;

import appeng.api.stacks.AEKey;
import cn.blockforge.zhizi.access.ResourceKeys;
import java.lang.reflect.Method;
import mekanism.api.MekanismAPI;
import mekanism.api.chemical.ChemicalStack;
import net.neoforged.fml.ModList;

/** Optional Applied Mekanistics storage-key adapter, without a hard dependency. */
public final class MekanismMeKeys {
    private MekanismMeKeys() {}

    private static class Bridge {
        private static final Method FACTORY = findFactory();

        private static Method findFactory() {
            try {
                return Class.forName("me.ramidzkh.mekae2.ae2.MekanismKey").getMethod("of", ChemicalStack.class);
            } catch (ReflectiveOperationException | LinkageError unavailable) {
                return null;
            }
        }
    }

    public static boolean available() {
        var mods = ModList.get();
        return mods != null && mods.isLoaded("mekanism") && mods.isLoaded("appmek") && Bridge.FACTORY != null;
    }

    public static AEKey nativeKey(ResourceKeys.Chemical key) {
        if (!available()) return null;
        var chemical = MekanismAPI.CHEMICAL_REGISTRY.get(key.id());
        if (chemical == null) return null;
        try {
            return (AEKey) Bridge.FACTORY.invoke(null, new ChemicalStack(chemical, 1));
        } catch (ReflectiveOperationException unavailable) {
            return null;
        }
    }

    public static ResourceKeys.Chemical wrap(AEKey key) {
        if (!available() || !Bridge.FACTORY.getDeclaringClass().isInstance(key)) return null;
        return new ResourceKeys.Chemical(key.getId());
    }
}
