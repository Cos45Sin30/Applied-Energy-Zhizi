package cn.blockforge.zhizi.logic;

import cn.blockforge.zhizi.access.EndpointRef;

/** Canonical value representations: Long for integral values/units, Double for decimals. */
public final class LogicValues {
    private LogicValues() {}
    public static boolean scalar(ValueType t) { return t == ValueType.INT64 || t == ValueType.DECIMAL; }
    public static boolean quantity(ValueType t) {
        return t == ValueType.ITEM_AMOUNT || t == ValueType.FLUID_AMOUNT_MB || t == ValueType.FE_AMOUNT || t==ValueType.CHEMICAL_AMOUNT
            || magicQuantity(t);
    }
    public static boolean magicQuantity(ValueType type) {
        return type == ValueType.SOURCE_AMOUNT || type == ValueType.MANA_AMOUNT;
    }
    public static boolean meResource(ValueType type) {
        return type == ValueType.ITEM_AMOUNT || type == ValueType.ITEM_KEY || type == ValueType.FLUID_AMOUNT_MB
            || type == ValueType.FLUID_KEY || type == ValueType.CHEMICAL_AMOUNT || type == ValueType.CHEMICAL_KEY
            || magicQuantity(type);
    }
    public static boolean ordered(ValueType t) { return scalar(t) || quantity(t) || t == ValueType.REDSTONE_LEVEL; }
    public static boolean valid(ValueType type, Object value) {
        if (type == null || value == null) return false;
        return switch (type) {
            case BOOL -> value instanceof Boolean;
            case INT64 -> value instanceof Long;
            case DECIMAL -> value instanceof Double d && Double.isFinite(d);
            case STRING -> value instanceof String s && s.length() <= 1024;
            case ITEM_AMOUNT, FLUID_AMOUNT_MB, FE_AMOUNT, SOURCE_AMOUNT, MANA_AMOUNT -> value instanceof Long n && n >= 0;
            case REDSTONE_LEVEL -> value instanceof Long n && n >= 0 && n <= 15;
            case ENDPOINT_REF -> validEndpoint(value);
            case ITEM_KEY -> NativeTypes.item(value);
            case FLUID_KEY -> NativeTypes.fluid(value);
            case CHEMICAL_AMOUNT -> value instanceof Long n&&n>=0;
            case CHEMICAL_KEY -> value instanceof cn.blockforge.zhizi.access.ResourceKeys.Chemical;
        };
    }
    public static boolean validEndpoint(Object value) {
        return value instanceof EndpointRef.Interface i && i.endpointId() != null
            || value instanceof EndpointRef.Me m && m.dispatcherId() != null;
    }
    public static long amount(Object value, ValueType type) {
        if (!quantity(type) || !valid(type, value)) throw new IllegalArgumentException("Invalid typed quantity");
        return (Long) value;
    }
    public static int redstone(Object value) {
        if (!valid(ValueType.REDSTONE_LEVEL, value)) throw new IllegalArgumentException("Invalid redstone level");
        return Math.toIntExact((Long) value);
    }
    // Separate class initialization keeps scalar-only tests independent of MC/AE registries.
    private static final class NativeTypes {
        static boolean item(Object value) { return value instanceof appeng.api.stacks.AEItemKey; }
        static boolean fluid(Object value) { return value instanceof appeng.api.stacks.AEFluidKey; }
    }
}
