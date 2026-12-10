package cn.blockforge.zhizi.computer.core;

import cn.blockforge.zhizi.computer.api.ComputerTypes.ProfileId;
import cn.blockforge.zhizi.computer.books.BookContracts.DescriptorSnapshot;
import cn.blockforge.zhizi.computer.hardware.*;
import cn.blockforge.zhizi.computer.runtime.ComputerWorldService;
import com.google.gson.*;
import java.io.Reader;
import java.util.*;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.*;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;

/** Atomic definition source shared by every level authority. C2 may replace the whole typed snapshot. */
@EventBusSubscriber(modid = "zhizi")
public final class ComputerDefinitions {
    private ComputerDefinitions() {}
    private static ComputerDefinitionSnapshot current = defaults();
    private static ComputerDefinitionSnapshot defaults() {
        var profiles = new LinkedHashMap<ProfileId, HardwareProfile>();
        ComputerHardwareCatalog.DEFAULTS.values().forEach(p -> profiles.put(p.id(), p));
        return new ComputerDefinitionSnapshot(0, profiles, Map.of(), new DescriptorSnapshot(0, Map.of(), List.of()), Map.of(), List.of());
    }
    public static ComputerDefinitionSnapshot current() { return current; }
    public static void publish(ComputerDefinitionSnapshot next) {
        if (next.epoch() <= current.epoch()) throw new IllegalArgumentException("definition epoch");
        if (next.hardware().size() > 128 || next.dataTypes().size() > 16384 || next.recipes().size() > 4096)
            throw new IllegalArgumentException("definition bounds");
        for (var expected : ComputerHardwareCatalog.DEFAULTS.values()) {
            var p = next.hardware().get(expected.id());
            if (p == null || p.kind() != expected.kind() || p.stage() != expected.stage()) throw new IllegalArgumentException("missing registered hardware");
        }
        for (var p : next.hardware().values()) {
            if (p.inferenceCompute() > 1_000_000 || p.maxDataTypes() > ComputerStore.MAX_TYPES || p.memoryRU() > 1_000_000
                    || p.scoreLimit() > 16384 || p.features().size() > 32
                    || p.kind() != HardwareProfile.Kind.CPU && p.inferenceCompute() != 0
                    || p.kind() != HardwareProfile.Kind.RAM && p.memoryRU() != 0
                    || p.kind() != HardwareProfile.Kind.DISK && p.maxDataTypes() != 0
                    || p.kind() == HardwareProfile.Kind.FAN && !p.features().isEmpty()) throw new IllegalArgumentException("hardware kind effects");
        }
        current = next; ComputerWorldService.publishDefinitions(next);
    }
    @SubscribeEvent public static void reload(AddServerReloadListenersEvent event) { event.addListener(Identifier.parse("zhizi:computer_definitions"), new HardwareReload()); }
    private record Candidate(Map<ProfileId, HardwareProfile> profiles, boolean valid, List<String> diagnostics,
            ComputerContentLoader.Content content) {}
    private static final class HardwareReload extends SimplePreparableReloadListener<Candidate> {
        @Override protected Candidate prepare(ResourceManager resources, ProfilerFiller profiler) {
            var profiles = new LinkedHashMap<ProfileId, HardwareProfile>(); var errors = new ArrayList<String>();
            var files = resources.listResources("computer/hardware", id -> id.getPath().endsWith(".json"));
            if (files.size() > 128) return new Candidate(Map.of(), false, List.of("hardware resource bound"), null);
            for (var file : files.entrySet()) try (Reader reader = file.getValue().openAsReader()) {
                var root = JsonParser.parseReader(reader).getAsJsonObject();
                if (root.get("schema").getAsInt() != 1) throw new IllegalArgumentException("hardware schema");
                var array = root.getAsJsonArray("profiles"); if (array.size() > 128) throw new IllegalArgumentException("hardware profile bound");
                for (var element : array) {
                    var p = element.getAsJsonObject(); var id = new ProfileId(Identifier.parse(p.get("id").getAsString()));
                    var features = new HashSet<Identifier>();
                    for (var feature : p.getAsJsonArray("features")) features.add(Identifier.parse(feature.getAsString()));
                    var value = new HardwareProfile(id, HardwareProfile.Kind.valueOf(p.get("kind").getAsString()),
                            HardwareProfile.Stage.valueOf(p.get("stage").getAsString()), p.get("inferenceCompute").getAsInt(),
                            p.get("maxDataTypes").getAsInt(), p.get("memoryRU").getAsInt(), features, p.get("scoreLimit").getAsInt(),
                            Identifier.parse(p.get("appearance").getAsString()));
                    if (value.inferenceCompute() > 1_000_000 || value.maxDataTypes() > ComputerStore.MAX_TYPES
                            || value.memoryRU() > 1_000_000 || value.scoreLimit() > 16384 || features.size() > 32
                            || value.kind() != HardwareProfile.Kind.CPU && value.inferenceCompute() != 0
                            || value.kind() != HardwareProfile.Kind.DISK && value.maxDataTypes() != 0
                            || value.kind() != HardwareProfile.Kind.RAM && value.memoryRU() != 0
                            || value.kind() == HardwareProfile.Kind.FAN && !features.isEmpty()
                            || profiles.put(id, value) != null) throw new IllegalArgumentException("invalid hardware kind/profile");
                }
            } catch (Exception invalid) { errors.add(file.getKey() + ": " + invalid.getMessage()); }
            for (var expected : ComputerHardwareCatalog.DEFAULTS.values()) {
                var found = profiles.get(expected.id());
                if (found == null || found.kind() != expected.kind() || found.stage() != expected.stage())
                    errors.add("missing/mismatched registered profile " + expected.id().value());
            }
            if (profiles.size() > 128) errors.add("hardware profile total bound");
            ComputerContentLoader.Content content = null;
            if (errors.isEmpty()) try { content = ComputerContentLoader.load(resources, profiles); }
            catch (Exception invalid) { errors.add("computer content: " + invalid.getMessage()); }
            return new Candidate(Map.copyOf(profiles), errors.isEmpty(), List.copyOf(errors), content);
        }
        @Override protected void apply(Candidate candidate, ResourceManager resources, ProfilerFiller profiler) {
            if (!candidate.valid()) {
                System.getLogger("zhizi.computer").log(System.Logger.Level.ERROR, String.join("; ", candidate.diagnostics())); return;
            }
            var previous = current();
            long epoch = Math.addExact(previous.epoch(), 1);
            var content = candidate.content();
            var data = new LinkedHashMap<>(content.data());
            // Preserve independently authored typed definitions; old provider books disappear only from definitions, never SavedData.
            previous.dataTypes().forEach((id, value) -> { if (value.category() != cn.blockforge.zhizi.computer.api.ComputerTypes.DataCategory.KNOWLEDGE) data.putIfAbsent(id,value); });
            try {
                publish(new ComputerDefinitionSnapshot(epoch, candidate.profiles(), data,
                        new DescriptorSnapshot(epoch, content.books().byItem(), content.diagnostics()), content.recipes(), content.diagnostics()));
            } catch (RuntimeException invalid) {
                System.getLogger("zhizi.computer").log(System.Logger.Level.ERROR, "Rejected computer snapshot: " + invalid.getMessage());
            }
        }
    }
}
