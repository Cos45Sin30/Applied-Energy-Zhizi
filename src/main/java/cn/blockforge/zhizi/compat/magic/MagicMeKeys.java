package cn.blockforge.zhizi.compat.magic;

import appeng.api.stacks.AEKey;
import cn.blockforge.zhizi.access.ResourceKeys;
import cn.blockforge.zhizi.logic.DispatchWorkspace.ChannelKind;
import cn.blockforge.zhizi.compat.mekanism.MekanismMeKeys;
import net.neoforged.fml.ModList;

/** Resolves each optional addon's singleton AE key without loading it when the addon is absent. */
public final class MagicMeKeys {
    private MagicMeKeys() {}

    private static final class Source {
        static final AEKey KEY = find("arseng", "gripe._90.arseng.me.key.SourceKey");
    }

    private static final class Mana {
        static final AEKey KEY = find("appbot", "appbot.ae2.ManaKey");
    }

    private static AEKey find(String modId, String className) {
        var mods = ModList.get();
        if (mods == null || !mods.isLoaded(modId)) return null;
        try {
            return Class.forName(className).getField("KEY").get(null) instanceof AEKey key ? key : null;
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return null;
        }
    }

    public static AEKey nativeKey(ResourceKeys.Magic magic) {
        return magic == ResourceKeys.Magic.SOURCE ? Source.KEY : Mana.KEY;
    }

    public static boolean available(ResourceKeys.Magic magic) {
        return nativeKey(magic) != null;
    }

    public static boolean supportsMainStorage(ChannelKind kind) {
        return switch (kind) {
            case ITEM, FLUID -> true;
            case CHEMICAL -> MekanismMeKeys.available();
            case SOURCE -> available(ResourceKeys.Magic.SOURCE);
            case MANA -> available(ResourceKeys.Magic.MANA);
            default -> false;
        };
    }
}
