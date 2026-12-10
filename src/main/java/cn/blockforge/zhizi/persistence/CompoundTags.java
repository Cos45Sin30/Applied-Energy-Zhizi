package cn.blockforge.zhizi.persistence;

import appeng.api.networking.IManagedGridNode;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

public final class CompoundTags {
    private static final MapCodec<CompoundTag> FIELDS = MapCodec.assumeMapUnsafe(CompoundTag.CODEC);

    private CompoundTags() {}

    public static void writeFields(ValueOutput output, CompoundTag data) {
        output.store(FIELDS, data);
    }

    public static CompoundTag readFields(ValueInput input) {
        return input.read(FIELDS).orElseGet(CompoundTag::new);
    }

    public static ValueInput input(CompoundTag tag, HolderLookup.Provider registries) {
        return TagValueInput.create(ProblemReporter.DISCARDING, registries, tag);
    }

    public static TagValueOutput output(HolderLookup.Provider registries) {
        return TagValueOutput.createWithContext(ProblemReporter.DISCARDING, registries);
    }

    public static void saveNode(IManagedGridNode node, CompoundTag tag) {
        var output = TagValueOutput.createWithoutContext(ProblemReporter.DISCARDING);
        node.serialize(output);
        tag.merge(output.buildResult());
    }

    public static void loadNode(IManagedGridNode node, CompoundTag tag) {
        node.deserialize(input(tag, HolderLookup.Provider.create(java.util.stream.Stream.empty())));
    }

    public static net.minecraft.nbt.Tag saveItem(ItemStack stack, HolderLookup.Provider registries) {
        return ItemStack.OPTIONAL_CODEC.encodeStart(registries.createSerializationContext(NbtOps.INSTANCE), stack).getOrThrow();
    }

    public static ItemStack loadItem(HolderLookup.Provider registries, CompoundTag tag) {
        return ItemStack.OPTIONAL_CODEC.parse(registries.createSerializationContext(NbtOps.INSTANCE), tag)
            .result().orElse(ItemStack.EMPTY);
    }

    public static void playerMessage(Player player, Component message, boolean overlay) {
        if (player instanceof net.minecraft.server.level.ServerPlayer server) server.sendSystemMessage(message, overlay);
        else if (overlay) player.sendOverlayMessage(message);
        else player.sendSystemMessage(message);
    }

    public static boolean contains(CompoundTag data, String field, int type) {
        var value = data.get(field);
        return value != null && value.getId() == type;
    }
}
