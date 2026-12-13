package cn.blockforge.zhizi.access;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import java.util.Objects;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;

/** Native AE key equality includes every component patch; never coalesce by registry ID. */
public final class ResourceKeys {
    private ResourceKeys() { }
    public record Item(AEItemKey nativeKey) implements ResourcePort.Key {
        public Item {Objects.requireNonNull(nativeKey);}
        public ResourcePort.Kind kind(){return ResourcePort.Kind.ITEM;}
        public int maxStackSize(){return nativeKey.getMaxStackSize();}
    }
    public record Fluid(AEFluidKey nativeKey) implements ResourcePort.Key {
        public Fluid {Objects.requireNonNull(nativeKey);}
        public ResourcePort.Kind kind(){return ResourcePort.Kind.FLUID;}
    }
    public record Chemical(net.minecraft.resources.ResourceLocation id) implements ResourcePort.Key {
        public Chemical {Objects.requireNonNull(id);if(id.toString().length()>240)throw new IllegalArgumentException("CHEMICAL_ID_LIMIT");}
        public ResourcePort.Kind kind(){return ResourcePort.Kind.CHEMICAL;}
    }
    public enum Energy implements ResourcePort.Key { FE; public ResourcePort.Kind kind(){return ResourcePort.Kind.FE;} }
    public enum Magic implements ResourcePort.Key {
        SOURCE, MANA;

        public ResourcePort.Kind kind() {
            return this == SOURCE ? ResourcePort.Kind.SOURCE : ResourcePort.Kind.MANA;
        }

        public static Magic forKind(ResourcePort.Kind kind) {
            return switch (kind) {
                case SOURCE -> SOURCE;
                case MANA -> MANA;
                default -> null;
            };
        }
    }

    public static AEKey nativeKey(ResourcePort.Key key) {
        if(key instanceof Item i)return i.nativeKey();if(key instanceof Fluid f)return f.nativeKey();
        throw new IllegalArgumentException("UNSUPPORTED_ME_RESOURCE");
    }
    public static ResourcePort.Key wrap(AEKey key) {
        if(key instanceof AEItemKey i)return new Item(i);if(key instanceof AEFluidKey f)return new Fluid(f);
        throw new IllegalArgumentException("UNSUPPORTED_ME_RESOURCE");
    }
    public static CompoundTag save(ResourcePort.Key key,HolderLookup.Provider registries) {
        var out=new CompoundTag();out.putString("kind",key.kind().name());
        if(key instanceof Item i)out.put("key",i.nativeKey().toTag(registries));
        else if(key instanceof Fluid f)out.put("key",f.nativeKey().toTag(registries));
        else if(key instanceof Chemical chemical)out.putString("chemical",chemical.id().toString());
        else if(key!=Energy.FE && !(key instanceof Magic))throw new IllegalArgumentException("UNKNOWN_RESOURCE_KEY");
        return out;
    }
    public static ResourcePort.Key load(CompoundTag data,HolderLookup.Provider registries) {
        return switch(data.getString("kind")) {
            case "ITEM" -> new Item(Objects.requireNonNull(AEItemKey.fromTag(registries,data.getCompound("key")),"INVALID_ITEM_KEY"));
            case "FLUID" -> new Fluid(Objects.requireNonNull(AEFluidKey.fromTag(registries,data.getCompound("key")),"INVALID_FLUID_KEY"));
            case "CHEMICAL" -> new Chemical(net.minecraft.resources.ResourceLocation.parse(data.getString("chemical")));
            case "FE" -> Energy.FE;
            case "SOURCE" -> Magic.SOURCE;
            case "MANA" -> Magic.MANA;
            default -> throw new IllegalArgumentException("UNKNOWN_RESOURCE_KEY");
        };
    }
}
