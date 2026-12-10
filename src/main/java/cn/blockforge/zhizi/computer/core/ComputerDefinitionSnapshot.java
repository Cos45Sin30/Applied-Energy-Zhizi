package cn.blockforge.zhizi.computer.core;

import cn.blockforge.zhizi.computer.api.ComputerTypes.*;
import cn.blockforge.zhizi.computer.books.BookContracts.DescriptorSnapshot;
import cn.blockforge.zhizi.computer.hardware.HardwareProfile;
import cn.blockforge.zhizi.computer.recipe.InferenceRecipe;
import java.util.*;
import net.minecraft.resources.Identifier;

/** One immutable reload epoch. C1/C2 validate a candidate completely before publishing it. */
public record ComputerDefinitionSnapshot(long epoch, Map<ProfileId, HardwareProfile> hardware,
        Map<DataTypeId, DataDefinition> dataTypes, DescriptorSnapshot books,
        Map<Identifier, InferenceRecipe> recipes, List<String> diagnostics) {
    public record DataDefinition(DataTypeId id, DataCategory category, String nameKey,
            Identifier iconRef, Identifier source, Optional<TypedDraft> template) {}
    public ComputerDefinitionSnapshot {
        if (epoch < 0) throw new IllegalArgumentException("negative definition epoch");
        hardware = Map.copyOf(hardware); dataTypes = Map.copyOf(dataTypes);
        recipes = Map.copyOf(recipes); diagnostics = List.copyOf(diagnostics); Objects.requireNonNull(books);
    }
}
