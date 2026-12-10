package cn.blockforge.zhizi.item;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.block.Block;

public final class DispatcherItem extends BlockItem {
    public DispatcherItem(Block block, Properties properties) {
        super(block, properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, net.minecraft.world.item.component.TooltipDisplay display, java.util.function.Consumer<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, display, tooltip, flag);
        if (net.neoforged.fml.ModList.get().isLoaded("extendedae_plus")) {
            tooltip.accept(Component.translatable("tooltip.zhizi.dispatcher.wireless_frequency").withStyle(ChatFormatting.YELLOW));
            tooltip.accept(Component.translatable("tooltip.zhizi.dispatcher.wireless_pair").withStyle(ChatFormatting.GRAY));
        }
    }
}
