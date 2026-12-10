package cn.blockforge.zhizi.compat.mekanism;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

public final class MekanismMachineDisplay {
    private MekanismMachineDisplay() {}

    public static BlockPos position(Level level, BlockPos contact, BlockState contactState) {
        return contact;
    }
}
