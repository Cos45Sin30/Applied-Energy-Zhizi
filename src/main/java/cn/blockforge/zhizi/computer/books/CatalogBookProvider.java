package cn.blockforge.zhizi.computer.books;

import static cn.blockforge.zhizi.computer.books.BookContracts.*;
import static cn.blockforge.zhizi.computer.api.ComputerTypes.*;
import java.util.*;
import java.nio.file.Files;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.ModList;

/** Optional mod-file reader. No client classes or optional-mod Java linkage. */
public final class CatalogBookProvider implements BookDescriptorProvider, BookResolver {
    private final BookCatalogParser.Adapter adapter;
    private final long epoch;
    public CatalogBookProvider(BookCatalogParser.Adapter adapter, long epoch) { this.adapter=adapter; this.epoch=epoch; }
    public static SourceView zhiziSources() {
        return source -> {
            if (!"zhizi".equals(source.getNamespace())) return Optional.empty();
            try (var stream = CatalogBookProvider.class.getResourceAsStream("/assets/zhizi/" + source.getPath())) {
                if (stream == null) return Optional.empty();
                var bytes = stream.readNBytes(BookCatalogParser.MAX_BYTES + 1);
                return bytes.length <= BookCatalogParser.MAX_BYTES ? Optional.of(bytes) : Optional.empty();
            } catch (java.io.IOException invalid) {
                return Optional.empty();
            }
        };
    }
    public static SourceView modSources(String modId) {
        return source -> {
            if (!ModList.get().isLoaded(modId)) return Optional.empty();
            var info=ModList.get().getModFileById(modId); if (info==null) return Optional.empty();
            // The source namespace is an asset namespace, not a second provider to load.
            var path=info.getFile().findResource("assets",source.getNamespace(),source.getPath());
            try {
                if (!Files.isRegularFile(path) || Files.size(path)>BookCatalogParser.MAX_BYTES) return Optional.empty();
                try (var in=Files.newInputStream(path)) {
                    byte[] b=in.readNBytes(BookCatalogParser.MAX_BYTES+1);
                    return b.length>BookCatalogParser.MAX_BYTES ? Optional.empty() : Optional.of(b);
                }
            } catch (java.io.IOException e) { return Optional.empty(); }
        };
    }
    @Override public DescriptorSnapshot load(SourceView sources, RegistryView registry) {
        var catalog=BookCatalogParser.parse(adapter,
                sources.read(ResourceLocation.parse(adapter.catalog())).orElseThrow(() -> new IllegalArgumentException("missing provider catalog")),
                sources.read(ResourceLocation.parse(adapter.assets())).orElseThrow(() -> new IllegalArgumentException("missing provider assets")),
                id -> registry.containsItem(ResourceLocation.parse(id)));
        var books=new LinkedHashMap<ResourceLocation,BookDescriptor>();
        for (var d:catalog.books().values()) books.put(ResourceLocation.parse(d.item()),new BookDescriptor(ResourceLocation.parse(d.item()),
                new DataTypeId(ResourceLocation.parse(d.type())),d.nameKey(),d.subject(),d.tier(),d.series(),ResourceLocation.parse(d.model()),
                ResourceLocation.parse("zhizi:registry_identity"),d.title(),new Crop(d.crop().x(),d.crop().y(),d.crop().width(),d.crop().height()),d.coverSize(),d.textureField()));
        return new DescriptorSnapshot(epoch,books,catalog.diagnostics());
    }
    @Override public BookResolution resolve(BookStackSnapshot stack, DescriptorSnapshot descriptors) { return resolveKnown(stack,descriptors); }
    public static BookResolution resolveKnown(BookStackSnapshot stack, DescriptorSnapshot descriptors) {
        var d=descriptors.byItem().get(stack.itemId());
        return d==null || !d.componentPolicy().equals(ResourceLocation.parse("zhizi:registry_identity"))
                ? new BookResolution(ResultCode.UNSUPPORTED_BOOK,Optional.empty(),"")
                : new BookResolution(ResultCode.OK,Optional.of(d),d.itemId().toString());
    }
}
