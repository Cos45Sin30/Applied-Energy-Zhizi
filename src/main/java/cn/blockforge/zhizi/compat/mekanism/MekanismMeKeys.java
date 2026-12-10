package cn.blockforge.zhizi.compat.mekanism;

import appeng.api.stacks.AEKey;
import cn.blockforge.zhizi.access.ResourceKeys;

/** Applied Mekanistics has no compatible public build for this target. */
public final class MekanismMeKeys {
    private MekanismMeKeys() {}

    public static boolean available() { return false; }
    public static AEKey nativeKey(ResourceKeys.Chemical key) { return null; }
    public static ResourceKeys.Chemical wrap(AEKey key) { return null; }
}
