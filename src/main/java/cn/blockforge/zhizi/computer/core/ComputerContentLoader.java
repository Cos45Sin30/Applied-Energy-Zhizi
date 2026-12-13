package cn.blockforge.zhizi.computer.core;

import static cn.blockforge.zhizi.computer.api.ComputerTypes.*;
import cn.blockforge.zhizi.computer.books.*;
import cn.blockforge.zhizi.computer.books.BookContracts.*;
import cn.blockforge.zhizi.computer.recipe.*;
import cn.blockforge.zhizi.computer.hardware.HardwareProfile;
import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.neoforged.fml.ModList;

/** Content half of the ONE definition reload transaction. */
public final class ComputerContentLoader {
    private ComputerContentLoader() {}
    public record Content(DescriptorSnapshot books, Map<DataTypeId,ComputerDefinitionSnapshot.DataDefinition> data,
            Map<ResourceLocation,InferenceRecipe> recipes, List<String> diagnostics) {}
    public static byte[] read(net.minecraft.server.packs.resources.Resource resource, int max) throws java.io.IOException {
        try (var in=resource.open()) { byte[] b=in.readNBytes(max+1); if (b.length>max) throw new IllegalArgumentException("resource byte bound"); return b; }
    }
    public static Content load(ResourceManager resources, Map<ProfileId,HardwareProfile> hardware) throws java.io.IOException {
        var books=new LinkedHashMap<ResourceLocation,BookDescriptor>(); var diagnostics=new ArrayList<String>();
        var adapters=resources.listResources("computer/book_adapters",id->id.getPath().endsWith(".json"));
        if (adapters.size()>64) throw new IllegalArgumentException("adapter bound");
        for (var file:adapters.entrySet()) {
            var adapter=BookCatalogParser.adapter(read(file.getValue(),65536));
            if (!ModList.get().isLoaded(adapter.modId())) { diagnostics.add("inactive optional provider " + adapter.modId()); continue; }
            if ("zhizi".equals(adapter.modId()) && !cn.blockforge.zhizi.compat.IntegrationItems.knowledgeAvailable()) continue;
            var source = adapter.modId().equals("zhizi") ? CatalogBookProvider.zhiziSources() : CatalogBookProvider.modSources(adapter.modId());
            var snapshot=new CatalogBookProvider(adapter,0).load(source,BuiltInRegistries.ITEM::containsKey);
            diagnostics.addAll(snapshot.diagnostics());
            for (var d:snapshot.byItem().values()) if (books.put(d.itemId(),d)!=null) throw new IllegalArgumentException("duplicate book adapter identity");
        }
        var data=new LinkedHashMap<DataTypeId,ComputerDefinitionSnapshot.DataDefinition>();
        for (var b:books.values()) {
            var d=new ComputerDefinitionSnapshot.DataDefinition(b.typeId(),DataCategory.KNOWLEDGE,b.nameKey(),b.motifSource(),b.itemId(),Optional.empty());
            if (data.put(b.typeId(),d)!=null) throw new IllegalArgumentException("duplicate book datatype");
        }
        var files=resources.listResources("computer/inference_recipes",id->id.getPath().endsWith(".json"));
        if (files.size()>4096) throw new IllegalArgumentException("recipe file bound");
        var raw=new LinkedHashMap<String,InferenceRules.Recipe>(); var ids=new HashSet<String>();
        for (var file:files.entrySet()) {
            var recipe=InferenceRules.parse(read(file.getValue(),65536));
            if (!ids.add(recipe.id())) throw new IllegalArgumentException("duplicate recipe id");
            if (!recipe.provider().isEmpty() && !ModList.get().isLoaded(recipe.provider())) { continue; }
            raw.put(recipe.id(),recipe);
        }
        int cpu=hardware.values().stream().mapToInt(HardwareProfile::inferenceCompute).max().orElse(0);
        int ram=hardware.values().stream().mapToInt(HardwareProfile::memoryRU).max().orElse(0)*2;
        InferenceRules.validate(raw.values(),data.keySet().stream().map(t->t.value().toString()).collect(java.util.stream.Collectors.toSet()),cpu,ram);
        var recipes=new LinkedHashMap<ResourceLocation,InferenceRecipe>();
        for (var r:raw.values()) {
            var inputs=r.inputs().stream().map(i->new InferenceRecipe.Input(i.position(),new DataTypeId(ResourceLocation.parse(i.type())))).toList();
            Optional<InferenceRecipe.Shaped3x3> shape=Optional.empty();
            if (r.shaped()) {
                char[] cells="         ".toCharArray(); var key=new HashMap<String,DataTypeId>(); int n=0;
                for (var i:inputs) { char symbol=(char)('A'+n++); cells[i.position()]=symbol; key.put(String.valueOf(symbol),i.type()); }
                shape=Optional.of(new InferenceRecipe.Shaped3x3(List.of(new String(cells,0,3),new String(cells,3,3),new String(cells,6,3)),key));
            }
            var id=ResourceLocation.parse(r.id()); recipes.put(id,new InferenceRecipe(id,r.provider().isEmpty()?Optional.empty():Optional.of(r.provider()),
                    inputs,shape,r.compute(),r.duration(),r.ru(),new DataTypeId(ResourceLocation.parse(r.result()))));
        }
        return new Content(new DescriptorSnapshot(0,books,diagnostics),Map.copyOf(data),Map.copyOf(recipes),List.copyOf(diagnostics));
    }
}
