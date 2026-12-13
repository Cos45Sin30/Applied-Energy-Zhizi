package cn.blockforge.zhizi.access;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import cn.blockforge.zhizi.compat.mekanism.ChemicalSupport;

/** Native identity selectors. Chemical IDs never enter AE fluid codecs or ME discovery. */
public final class ResourceSelector {
    private final ResourcePort.Kind kind;private final ResourceLocation id;private final boolean tag;private final ResourcePort.Key exact;
    private ResourceSelector(ResourcePort.Kind kind,ResourceLocation id,boolean tag,ResourcePort.Key exact){this.kind=kind;this.id=id;this.tag=tag;this.exact=exact;}
    public static ResourceSelector exact(ResourcePort.Key key){return new ResourceSelector(key.kind(),null,false,key);}
    public static ResourceSelector marked(ResourcePort.Kind kind,cn.blockforge.zhizi.logic.ResourceMark mark){
        var key=mark.key() instanceof ResourceKeys.Chemical chemical?chemical:ResourceKeys.wrap((appeng.api.stacks.AEKey)mark.key());
        if(key.kind()!=kind)throw new IllegalArgumentException("RESOURCE_MARK_TYPE_MISMATCH");return exact(key);
    }
    public static ResourceSelector parse(ResourcePort.Kind kind,String text) {
        if(text==null||text.length()>1024)throw new IllegalArgumentException("INVALID_SELECTOR");
        if(kind==ResourcePort.Kind.FE){if(!text.isEmpty()&&!text.equals("fe")&&!text.equals("energy"))throw new IllegalArgumentException("INVALID_FE_SELECTOR");return exact(ResourceKeys.Energy.FE);}
        var magic = ResourceKeys.Magic.forKind(kind);
        if (magic != null) {
            if (!text.isEmpty() && !text.equalsIgnoreCase(magic.name())) throw new IllegalArgumentException("INVALID_SELECTOR");
            return exact(magic);
        }
        if(text.isEmpty())throw new IllegalArgumentException("INVALID_SELECTOR");
        boolean tag=text.charAt(0)=='#';var id=ResourceLocation.parse(tag?text.substring(1):text);
        if(kind==ResourcePort.Kind.CHEMICAL){
            if(!ChemicalSupport.available())throw new IllegalArgumentException("UNSUPPORTED_CHEMICAL");
            if(tag)throw new IllegalArgumentException("UNSUPPORTED_CHEMICAL_TAG");
            if(!ChemicalSupport.registered(id))throw new IllegalArgumentException("INVALID_CHEMICAL_ID");
        }
        return new ResourceSelector(kind,id,tag,null);
    }
    public static ResourceSelector tag(ResourcePort.Kind kind, ResourceLocation id) {
        return new ResourceSelector(kind, id, true, null);
    }

    public boolean matches(ResourcePort.Key key) {
        if(exact!=null)return exact.equals(key);if(key.kind()!=kind)return false;
        if(key instanceof ResourceKeys.Item i)return tag?i.nativeKey().isTagged(TagKey.create(Registries.ITEM,id)):i.nativeKey().getId().equals(id);
        if(key instanceof ResourceKeys.Fluid f)return tag?f.nativeKey().isTagged(TagKey.create(Registries.FLUID,id)):f.nativeKey().getId().equals(id);
        if(key instanceof ResourceKeys.Chemical c)return tag ? ChemicalSupport.tagged(c.id(), id) : c.id().equals(id);
        return false;
    }
    /** AE's primary-key index narrows an ID query without merging native component variants. */
    public appeng.api.stacks.AEKey discoveryKey() {
        if(exact!=null)return exact.kind()==ResourcePort.Kind.ITEM||exact.kind()==ResourcePort.Kind.FLUID?ResourceKeys.nativeKey(exact):null;
        if(tag||id==null)return null;
        if(kind==ResourcePort.Kind.ITEM)return net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(id).map(appeng.api.stacks.AEItemKey::of).orElse(null);
        if(kind==ResourcePort.Kind.FLUID)return net.minecraft.core.registries.BuiltInRegistries.FLUID.getOptional(id).map(appeng.api.stacks.AEFluidKey::of).orElse(null);
        return null;
    }
    public ResourcePort.Key exactKey(){return exact;}
}
