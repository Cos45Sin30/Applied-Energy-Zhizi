package cn.blockforge.zhizi.block;

import cn.blockforge.zhizi.blockentity.DispatchPanelBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public final class DispatchPanelBlock extends ZhiziDeviceBlock {
    public DispatchPanelBlock(Properties properties) { super(properties); }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new DispatchPanelBlockEntity(pos, state);
    }
    @Override protected net.minecraft.world.ItemInteractionResult useItemOn(net.minecraft.world.item.ItemStack stack,BlockState state,
        net.minecraft.world.level.Level level,BlockPos pos,net.minecraft.world.entity.player.Player player,
        net.minecraft.world.InteractionHand hand,net.minecraft.world.phys.BlockHitResult hit){
        if(stack.getItem() instanceof cn.blockforge.zhizi.item.LogicWrenchItem)
            return net.minecraft.world.ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        useWithoutItem(state,level,pos,player,hit);
        return net.minecraft.world.ItemInteractionResult.sidedSuccess(level.isClientSide);
    }
    @Override protected net.minecraft.world.InteractionResult useWithoutItem(BlockState state,net.minecraft.world.level.Level level,
        BlockPos pos,net.minecraft.world.entity.player.Player player,net.minecraft.world.phys.BlockHitResult hit) {
        if(level.isClientSide)return net.minecraft.world.InteractionResult.SUCCESS;
        if(player instanceof net.minecraft.server.level.ServerPlayer server && level.getBlockEntity(pos) instanceof DispatchPanelBlockEntity be)
            cn.blockforge.zhizi.menu.ManagementMenuProvider.open(server,be);
        return net.minecraft.world.InteractionResult.CONSUME;
    }
}
