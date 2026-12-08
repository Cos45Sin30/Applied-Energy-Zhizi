package cn.blockforge.zhizi.logic;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import cn.blockforge.zhizi.access.ResourceKeys;
import cn.blockforge.zhizi.compat.mekanism.ChemicalSupport;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.ResourceLocation;

/** Registry-aware native identities. Optional chemicals have their own structured ID codec. */
public final class AeKeyJsonCodec implements JsonProgramCodec.KeyCodec {
    private final HolderLookup.Provider registries;
    public AeKeyJsonCodec(HolderLookup.Provider registries) { this.registries = java.util.Objects.requireNonNull(registries); }
    private static ResourceKeys.Chemical chemical(ResourceLocation id) {
        if(!ChemicalSupport.available())throw new IllegalArgumentException("UNSUPPORTED_CHEMICAL");
        if(!ChemicalSupport.registered(id))throw new IllegalArgumentException("INVALID_CHEMICAL_ID");
        return new ResourceKeys.Chemical(id);
    }
    @Override public JsonElement encode(ValueType type, Object key) {
        if(type==ValueType.CHEMICAL_KEY){
            var c=chemical(((ResourceKeys.Chemical)key).id());var object=new JsonObject();object.addProperty("chemicalid",c.id().toString());return object;
        }
        var ops = registries.createSerializationContext(JsonOps.INSTANCE);
        return switch (type) {
            case ITEM_KEY -> AEItemKey.CODEC.encodeStart(ops, (AEItemKey) key).getOrThrow();
            case FLUID_KEY -> AEFluidKey.CODEC.encodeStart(ops, (AEFluidKey) key).getOrThrow();
            default -> throw new IllegalArgumentException("UNSUPPORTED_RESOURCE");
        };
    }
    @Override public Object decode(ValueType type, JsonElement data) {
        if (!data.isJsonObject()) throw new IllegalArgumentException("INVALID_KEY");
        var object = data.getAsJsonObject();
        if(type==ValueType.CHEMICAL_KEY){
            if(object.size()!=1||!object.has("chemicalid")||!object.get("chemicalid").isJsonPrimitive()
                ||!object.get("chemicalid").getAsJsonPrimitive().isString())throw new IllegalArgumentException("INVALID_CHEMICAL_KEY");
            return chemical(ResourceLocation.parse(object.get("chemicalid").getAsString()));
        }
        for (String field : object.keySet())
            if (!field.equals("id") && !field.equals("components")) throw new IllegalArgumentException("UNKNOWN_KEY_FIELD");
        if (!object.has("id") || !object.get("id").isJsonPrimitive() || !object.get("id").getAsJsonPrimitive().isString())
            throw new IllegalArgumentException("INVALID_KEY_ID");
        var ops = registries.createSerializationContext(JsonOps.INSTANCE);
        return switch (type) {
            case ITEM_KEY -> AEItemKey.CODEC.parse(ops, data).getOrThrow();
            case FLUID_KEY -> AEFluidKey.CODEC.parse(ops, data).getOrThrow();
            default -> throw new IllegalArgumentException("UNSUPPORTED_RESOURCE");
        };
    }
}
