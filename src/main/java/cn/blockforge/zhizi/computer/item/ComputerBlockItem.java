package cn.blockforge.zhizi.computer.item;

import cn.blockforge.zhizi.computer.block.ComputerMachineKind;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Block;

public final class ComputerBlockItem extends BlockItem {
    private final ComputerMachineKind kind;
    public ComputerBlockItem(Block block, Properties properties, ComputerMachineKind kind) {
        super(block, properties); this.kind = kind;
    }
    @Override public Component getName(ItemStack stack) {
        return kind.stage().map(stage -> (Component) Component.translatable("block.zhizi.integrated_computer")
            .append(" " + stage.name())).orElseGet(() -> super.getName(stack));
    }
}
