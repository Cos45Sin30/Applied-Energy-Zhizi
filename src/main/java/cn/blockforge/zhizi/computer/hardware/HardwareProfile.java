package cn.blockforge.zhizi.computer.hardware;

import cn.blockforge.zhizi.computer.api.ComputerTypes.ProfileId;
import java.util.*;
import net.minecraft.resources.ResourceLocation;

/** Resource profile schema; C1 loads/validates reload snapshots and installs hardware. */
public record HardwareProfile(ProfileId id, Kind kind, Stage stage, int inferenceCompute,
        int maxDataTypes, int memoryRU, Set<ResourceLocation> features, int scoreLimit,
        ResourceLocation appearance) {
    public enum Kind { CPU, DISK, RAM, GPU, SOUND_CARD, FAN }
    public enum Stage { NP, BP, DP, ZMP }
    public HardwareProfile {
        Objects.requireNonNull(id); Objects.requireNonNull(kind); Objects.requireNonNull(stage);
        features = Set.copyOf(features); Objects.requireNonNull(appearance);
        if (inferenceCompute < 0 || maxDataTypes < 0 || memoryRU < 0 || scoreLimit < 0)
            throw new IllegalArgumentException("negative hardware profile value");
    }
}
