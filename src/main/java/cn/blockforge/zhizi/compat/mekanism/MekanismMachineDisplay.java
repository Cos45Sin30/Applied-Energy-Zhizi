package cn.blockforge.zhizi.compat.mekanism;

import mekanism.common.block.BlockBounding;
import mekanism.common.tile.interfaces.IBoundingBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

public final class MekanismMachineDisplay {
    private MekanismMachineDisplay() {}

    /** Returns the block to depict, or null while a shell has no loaded machine. */
    @Nullable
    public static BlockPos position(Level level, BlockPos contact, BlockState contactState) {
        return ChemicalSupport.available() ? BoundingBlocks.displayPosition(level, contact, contactState) : contact;
    }

    private static final class BoundingBlocks {
        @Nullable
        private static BlockPos displayPosition(Level level, BlockPos contact, BlockState contactState) {
            if (!(contactState.getBlock() instanceof BlockBounding)) return contact;
            var main = BlockBounding.getMainBlockPos(level, contact);
            return main != null && level.isLoaded(main) && level.getBlockEntity(main) instanceof IBoundingBlock
                ? main : null;
        }
    }
}
