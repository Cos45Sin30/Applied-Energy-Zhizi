package cn.blockforge.zhizi.client;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import cn.blockforge.zhizi.compat.mekanism.ChemicalSupport;
import cn.blockforge.zhizi.logic.DispatchWorkspace.ChannelKind;
import cn.blockforge.zhizi.logic.ResourceFilter;
import cn.blockforge.zhizi.logic.ResourceMark;
import cn.blockforge.zhizi.logic.ValueType;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;

public final class ResourceFilterIcons {
    private ResourceFilterIcons() {}

    public static String preferredSelector(ChannelKind kind, String value) {
        String selector = value.strip();
        if (kind == null || selector.isEmpty() || selector.startsWith("#")) return selector;
        var id = ResourceLocation.tryParse(selector);
        if (id == null || !exact(kind, id).isEmpty()) return selector;
        boolean tag = switch (kind) {
            case ITEM -> BuiltInRegistries.ITEM.getTag(TagKey.create(Registries.ITEM, id)).isPresent();
            case FLUID -> BuiltInRegistries.FLUID.getTag(TagKey.create(Registries.FLUID, id)).isPresent();
            case CHEMICAL -> !ChemicalSupport.preview(id, true).isEmpty();
            default -> false;
        };
        return tag ? "#" + selector : selector;
    }

    private static List<ResourceMark> exact(ChannelKind kind, ResourceLocation id) {
        return switch (kind) {
            case ITEM -> BuiltInRegistries.ITEM.getOptional(id)
                .filter(item -> item != net.minecraft.world.item.Items.AIR)
                .map(item -> List.of(new ResourceMark(ValueType.ITEM_KEY, AEItemKey.of(item)))).orElse(List.of());
            case FLUID -> BuiltInRegistries.FLUID.getOptional(id)
                .filter(fluid -> fluid != net.minecraft.world.level.material.Fluids.EMPTY)
                .map(fluid -> List.of(new ResourceMark(ValueType.FLUID_KEY, AEFluidKey.of(fluid)))).orElse(List.of());
            case CHEMICAL -> ChemicalSupport.preview(id, false);
            default -> List.of();
        };
    }

    public static List<ResourceMark> group(ChannelKind kind, ResourceFilter.Group group) {
        if (kind == null) return List.of();
        var selector = preferredSelector(kind, group.selector());
        if (selector.isEmpty()) return group.mark() == null ? List.of() : List.of(group.mark());
        boolean tag = selector.startsWith("#");
        var id = ResourceLocation.tryParse(tag ? selector.substring(1) : selector);
        if (id == null) return List.of();
        var keys = tag ? switch (kind) {
            case ITEM -> BuiltInRegistries.ITEM.getTag(TagKey.create(Registries.ITEM, id)).stream()
                .flatMap(entries -> entries.stream()).limit(128)
                .map(h -> new ResourceMark(ValueType.ITEM_KEY, AEItemKey.of(h.value()))).toList();
            case FLUID -> BuiltInRegistries.FLUID.getTag(TagKey.create(Registries.FLUID, id)).stream()
                .flatMap(entries -> entries.stream()).limit(128)
                .map(h -> new ResourceMark(ValueType.FLUID_KEY, AEFluidKey.of(h.value()))).toList();
            case CHEMICAL -> ChemicalSupport.preview(id, true);
            default -> List.<ResourceMark>of();
        } : exact(kind, id);
        if (keys.isEmpty()) return group.mark() == null ? keys : List.of(group.mark());
        return keys;
    }

    public static List<ResourceMark> filter(ChannelKind kind, ResourceFilter filter) {
        if (kind == null) return List.of();
        var keys = new LinkedHashSet<ResourceMark>();
        for (var group : filter.groups()) {
            if (group.mark() != null) keys.add(group.mark());
            keys.addAll(group(kind, group));
        }
        for (var id : filter.legacyIds()) keys.addAll(exact(kind, ResourceLocation.parse(id)));
        return new ArrayList<>(keys);
    }
}
