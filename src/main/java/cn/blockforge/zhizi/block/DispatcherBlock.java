package cn.blockforge.zhizi.block;

import cn.blockforge.zhizi.blockentity.DispatcherBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public final class DispatcherBlock extends ZhiziDeviceBlock {
    public DispatcherBlock(Properties properties) { super(properties); }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new DispatcherBlockEntity(pos, state);
    }
    @Override protected net.minecraft.world.ItemInteractionResult useItemOn(net.minecraft.world.item.ItemStack stack,BlockState state,
        net.minecraft.world.level.Level level,BlockPos pos,net.minecraft.world.entity.player.Player player,
        net.minecraft.world.InteractionHand hand,net.minecraft.world.phys.BlockHitResult hit){
        if(stack.getItem() instanceof cn.blockforge.zhizi.item.RecoveryTokenItem)
            return net.minecraft.world.ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        return super.useItemOn(stack,state,level,pos,player,hand,hit);
    }
    @Override protected net.minecraft.world.InteractionResult useWithoutItem(BlockState state,net.minecraft.world.level.Level level,
        BlockPos pos,net.minecraft.world.entity.player.Player player,net.minecraft.world.phys.BlockHitResult hit) {
        return net.minecraft.world.InteractionResult.sidedSuccess(level.isClientSide);
    }
}
