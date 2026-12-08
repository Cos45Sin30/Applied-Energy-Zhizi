package cn.blockforge.zhizi.computer.books;

import com.google.gson.*;
import java.util.*;
import java.util.function.Function;
import static cn.blockforge.zhizi.computer.api.ComputerTypes.*;
import static cn.blockforge.zhizi.computer.books.BookContracts.*;
import net.minecraft.resources.ResourceLocation;

/** Resource protocol only; image decoding/caching belongs to the client consumer. */
public final class ModelCoverMotifResolver implements CoverMotifResolver {
    public record Motif(String texture, BookCatalogParser.Crop crop, int size) {}
    private final long epoch;
    public ModelCoverMotifResolver(long epoch) { this.epoch=epoch; }
    public static Motif resolveModel(String model, String field, BookCatalogParser.Crop crop, int size,
            Function<String,Optional<byte[]>> resources) {
        if (size<16 || size>1024 || crop.x()<0 || crop.y()<0 || crop.width()<1 || crop.height()<1
                || crop.x()+crop.width()>size || crop.y()+crop.height()>size || crop.width()>=size || crop.height()>=size)
            throw new IllegalArgumentException("invalid motif crop");
        var textures=new HashMap<String,String>(); var visited=new HashSet<String>(); String current=BookCatalogParser.resource(model);
        for (int depth=0;depth<8;depth++) {
            if (!visited.add(current)) throw new IllegalArgumentException("model parent cycle");
            byte[] bytes=resources.apply(current).orElseThrow(() -> new IllegalArgumentException("missing model"));
            if (bytes.length>65536) throw new IllegalArgumentException("model byte bound");
            var o=JsonParser.parseString(BookCatalogParser.text(bytes)).getAsJsonObject();
            if (o.has("textures")) {
                var t=o.getAsJsonObject("textures"); if (t.size()>32) throw new IllegalArgumentException("texture bound");
                for (var e:t.entrySet()) textures.putIfAbsent(e.getKey(),e.getValue().getAsString());
            }
            if (textures.containsKey(field) && !textures.get(field).startsWith("#")) break;
            if (!o.has("parent")) break;
            String parent=BookCatalogParser.resource(o.get("parent").getAsString()); int colon=parent.indexOf(':');
            current=parent.substring(0,colon+1)+"models/"+parent.substring(colon+1)+".json";
        }
        String texture=textures.get(field); var aliases=new HashSet<String>();
        for (int i=0;texture!=null && texture.startsWith("#") && i<16;i++) {
            if (!aliases.add(texture)) throw new IllegalArgumentException("texture alias cycle"); texture=textures.get(texture.substring(1));
        }
        if (texture==null || texture.startsWith("#")) throw new IllegalArgumentException("missing cover texture");
        BookCatalogParser.resource(texture);
        return new Motif(texture,crop,size);
    }
    @Override public Result<IconDescriptor> resolve(BookDescriptor d, ResourceView resources) {
        try {
            var c=d.motifCrop(); var m=resolveModel(d.motifSource().toString(),d.coverTextureField(),
                    new BookCatalogParser.Crop(c.x(),c.y(),c.width(),c.height()),d.coverSize(),
                    id -> resources.read(ResourceLocation.parse(id)));
            var texture=ResourceLocation.parse(m.texture());
            var png=ResourceLocation.fromNamespaceAndPath(texture.getNamespace(),"textures/"+texture.getPath()+".png");
            return new Result<>(ResultCode.OK,Optional.of(new IconDescriptor(png,c,Optional.empty(),epoch,m.size(),m.size())),"");
        } catch (RuntimeException invalid) { return new Result<>(ResultCode.DEFINITION_UNAVAILABLE,Optional.empty(),"missing-motif: "+invalid.getMessage()); }
    }
}
