package cn.blockforge.zhizi.computer.recipe;

import cn.blockforge.zhizi.computer.api.ComputerTypes.DataTypeId;
import java.util.*;
import net.minecraft.resources.ResourceLocation;

/** JSON schema target. C2 parses and validates the researched graph, no synthetic recipes in B. */
public record InferenceRecipe(ResourceLocation id, Optional<String> providerCondition,
        List<Input> inputs, Optional<Shaped3x3> shaped3x3, int requiredCompute,
        int durationTicks, int memoryRU, DataTypeId resultType) {
    public record Input(int position, DataTypeId type) {}
    public record Shaped3x3(List<String> pattern, Map<String, DataTypeId> key) {
        public Shaped3x3 { pattern = List.copyOf(pattern); key = Map.copyOf(key); }
    }
    public InferenceRecipe { inputs = List.copyOf(inputs); Objects.requireNonNull(providerCondition); Objects.requireNonNull(shaped3x3); }
    /** PLAN_DEFAULT values from frozen section 7; not researched semantic edges. */
    public enum Band {
        B2_CORE(64, 1, 100), B2_INTEGRATED(128, 2, 160), B3_CORE(512, 2, 240),
        B3_INTEGRATED(768, 3, 320), MILLENNIUM_CORE(2048, 4, 600), MILLENNIUM_EXTENDED(3072, 6, 900);
        public final int requiredCompute, memoryRU, durationTicks;
        Band(int compute, int memory, int duration) { requiredCompute = compute; memoryRU = memory; durationTicks = duration; }
    }
}
