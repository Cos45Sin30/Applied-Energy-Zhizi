package cn.blockforge.zhizi.computer.hardware;

import cn.blockforge.zhizi.computer.api.ComputerTypes.ProfileId;
import java.util.*;
import net.minecraft.resources.ResourceLocation;
import static cn.blockforge.zhizi.computer.hardware.HardwareProfile.*;

/** Registration/default snapshot only. C1 replaces runtime definitions atomically from resources. */
public final class ComputerHardwareCatalog {
    private ComputerHardwareCatalog() {}
    public static final Map<String, HardwareProfile> DEFAULTS = defaults();
    private static Map<String, HardwareProfile> defaults() {
        var result = new LinkedHashMap<String, HardwareProfile>();
        int[] compute = {64, 256, 1024, 4096}, memory = {4, 16, 64, 256};
        for (Stage stage : Stage.values()) {
            String suffix = stage.name().toLowerCase(Locale.ROOT);
            add(result, "cpu_" + suffix, Kind.CPU, stage, compute[stage.ordinal()], 0, 0);
            add(result, "ram_" + suffix, Kind.RAM, stage, 0, 0, memory[stage.ordinal()]);
            add(result, "gpu_" + suffix, Kind.GPU, stage, 0, 0, 0);
            add(result, "sound_card_" + suffix, Kind.SOUND_CARD, stage, 0, 0, 0);
        }
        add(result, "hdd_np", Kind.DISK, Stage.NP, 0, 64, 0);
        add(result, "flash_bp", Kind.DISK, Stage.BP, 0, 256, 0);
        add(result, "topology_dp", Kind.DISK, Stage.DP, 0, 1024, 0);
        add(result, "topology_zmp", Kind.DISK, Stage.ZMP, 0, 1024, 0);
        add(result, "fan_np", Kind.FAN, Stage.NP, 0, 0, 0);
        return Collections.unmodifiableMap(result);
    }
    private static void add(Map<String, HardwareProfile> result, String id, Kind kind, Stage stage,
            int compute, int capacity, int memory) {
        var key = ResourceLocation.fromNamespaceAndPath("zhizi", id);
        Set<ResourceLocation> features = kind == Kind.SOUND_CARD
                ? Set.of(ResourceLocation.fromNamespaceAndPath("zhizi", "score")) : Set.of();
        int scoreLimit = kind == Kind.SOUND_CARD ? new int[]{64, 256, 1024, 4096}[stage.ordinal()] : 0;
        result.put(id, new HardwareProfile(new ProfileId(key), kind, stage, compute, capacity, memory, features, scoreLimit, key));
    }
}
