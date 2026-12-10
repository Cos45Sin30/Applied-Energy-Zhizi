package cn.blockforge.zhizi.persistence;

import java.util.function.BiFunction;
import java.util.function.Supplier;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/** Keep the existing tag payload while using the 26.x saved-data codec registry. */
public final class SavedDataCodec {
    private SavedDataCodec() {}

    @FunctionalInterface
    public interface Writer<T> {
        CompoundTag write(T data, CompoundTag target, HolderLookup.Provider registries);
    }

    public static <T extends SavedData> SavedDataType<T> create(String name, Supplier<T> initial,
            BiFunction<CompoundTag, HolderLookup.Provider, T> reader, Writer<T> writer) {
        return new SavedDataType<>(Identifier.fromNamespaceAndPath("zhizi", name), level -> initial.get(),
            level -> {
                var registries = java.util.Objects.requireNonNull(level, "Saved data requires a level").registryAccess();
                return CompoundTag.CODEC.xmap(tag -> reader.apply(tag, registries),
                    data -> writer.write(data, new CompoundTag(), registries));
            });
    }
}
