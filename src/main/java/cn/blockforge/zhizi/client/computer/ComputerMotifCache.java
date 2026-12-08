package cn.blockforge.zhizi.client.computer;

import static cn.blockforge.zhizi.computer.books.BookContracts.*;
import cn.blockforge.zhizi.computer.api.ComputerTypes.DataTypeId;
import cn.blockforge.zhizi.computer.books.ModelCoverMotifResolver;
import com.google.gson.JsonObject;
import java.io.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;

/** At most 256 currently authorized descriptors, invalidated by server epoch and client resource reload. */
public final class ComputerMotifCache {
    private static long reloadGeneration;
    public static void invalidateAll(){reloadGeneration++;}
    private long epoch=-1,generation=-1;
    private final Map<String,Optional<IconDescriptor>> cache=new LinkedHashMap<>();
    public Optional<IconDescriptor> get(JsonObject row,long definitionEpoch){
        if(epoch!=definitionEpoch||generation!=reloadGeneration){cache.clear();epoch=definitionEpoch;generation=reloadGeneration;}
        String key=row.get("type").getAsString();var existing=cache.get(key);if(existing!=null)return existing;
        Optional<IconDescriptor> icon=Optional.empty();
        try{
            var d=row.getAsJsonObject("book");var item=ResourceLocation.parse(d.get("item").getAsString());
            if(BuiltInRegistries.ITEM.containsKey(item)){
                var descriptor=new BookDescriptor(item,new DataTypeId(ResourceLocation.parse(key)),row.get("name").getAsString(),"","","",ResourceLocation.parse(d.get("model").getAsString()),ResourceLocation.parse("zhizi:registry_item"),row.has("fallback")?row.get("fallback").getAsString():key,
                    new Crop(d.get("x").getAsInt(),d.get("y").getAsInt(),d.get("w").getAsInt(),d.get("h").getAsInt()),d.get("size").getAsInt(),d.get("field").getAsString());
                icon=new ModelCoverMotifResolver(epoch).resolve(descriptor,id->{
                    try{var resource=Minecraft.getInstance().getResourceManager().getResource(id);if(resource.isEmpty())return Optional.empty();try(var stream=resource.get().open()){byte[] bytes=stream.readNBytes(65537);return bytes.length<=65536?Optional.of(bytes):Optional.empty();}}
                    catch(IOException e){return Optional.empty();}
                }).value();
                if(icon.isPresent()&&Minecraft.getInstance().getResourceManager().getResource(icon.get().texture()).isEmpty())icon=Optional.empty();
            }
        }catch(RuntimeException bad){icon=Optional.empty();}
        if(cache.size()>=256)cache.remove(cache.keySet().iterator().next());cache.put(key,icon);return icon;
    }
}
