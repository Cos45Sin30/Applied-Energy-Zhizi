package cn.blockforge.zhizi.computer.storage;

import cn.blockforge.zhizi.computer.api.ComputerServices.HostReference;
import java.util.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/** A generation-bound small recovery reference; never contains installed hardware or catalog entries. */
public final class HostRecoveryReference {
    private HostRecoveryReference() {}
    public static void attach(ItemStack stack, UUID computer, UUID host, UUID owner, long generation, Optional<VolumeReference> fixedVolume) {
        var root = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag(); var ref = new CompoundTag();
        ref.putInt("schema", 1); ref.store("computer", net.minecraft.core.UUIDUtil.CODEC, computer); ref.store("host", net.minecraft.core.UUIDUtil.CODEC, host); ref.store("owner", net.minecraft.core.UUIDUtil.CODEC, owner);
        ref.putLong("generation", generation);
        fixedVolume.ifPresent(v -> {
            var disk = new CompoundTag(); disk.store("id", net.minecraft.core.UUIDUtil.CODEC, v.volumeId().value()); disk.putString("profile", v.profileId().value().toString());
            disk.putLong("generation", v.generation()); ref.put("fixedVolume", disk);
        });
        root.put("zhiziComputerRecovery", ref); stack.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
    }
    public static Optional<CompoundTag> read(ItemStack stack) {
        var data = stack.get(DataComponents.CUSTOM_DATA); if (data == null) return Optional.empty();
        var root = data.copyTag(); if (!cn.blockforge.zhizi.persistence.CompoundTags.contains(root, "zhiziComputerRecovery", 10)) return Optional.empty();
        return Optional.of(root.getCompoundOrEmpty("zhiziComputerRecovery"));
    }
}
