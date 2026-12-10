package cn.blockforge.zhizi.compat.mekanism;

import cn.blockforge.zhizi.access.*;
import cn.blockforge.zhizi.logic.ResourceMark;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

/** Chemical data can be loaded, but this build has no Mekanism runtime adapter. */
public final class ChemicalSupport {
    private ChemicalSupport() {}

    public static boolean available() { return false; }
    public static boolean tagged(Identifier id, Identifier tag) { return false; }
    public static java.util.List<ResourceMark> preview(Identifier id, boolean tag) { return java.util.List.of(); }
    public static boolean hasPort(ServerLevel level, BlockPos pos, Direction face) { return false; }

    public static ResourcePort<ResourcePort.Key> port(ServerLevel level, BlockPos pos, Direction face, BooleanSupplier gate) {
        return new UnavailableResourcePort(ResourcePort.Status.UNSUPPORTED);
    }

    public static Optional<ResourceMark> tryMark(Object ingredient) { return Optional.empty(); }
    public static Optional<ResourceMark> ghost(Object ingredient) { return Optional.empty(); }
    public static Optional<ResourceMark> itemMark(ItemStack stack) { return Optional.empty(); }
    public record Icon(Identifier texture, int tint) {}
    public static Optional<Icon> icon(ResourceMark mark) { return Optional.empty(); }

    public static Component label(ResourceMark mark) {
        return Component.literal(mark.key() instanceof ResourceKeys.Chemical chemical
            ? chemical.id().toString() : String.valueOf(mark.key()));
    }
}
