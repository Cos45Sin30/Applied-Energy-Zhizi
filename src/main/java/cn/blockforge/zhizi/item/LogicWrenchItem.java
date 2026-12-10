package cn.blockforge.zhizi.item;

import cn.blockforge.zhizi.block.ZhiziDeviceBlock;
import cn.blockforge.zhizi.blockentity.ZhiziDeviceBlockEntity;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;

public final class LogicWrenchItem extends Item {
    public LogicWrenchItem(Properties properties) {super(properties);}
    @Override public InteractionResult useOn(UseOnContext context) {
        var level=context.getLevel();var pos=context.getClickedPos();var player=context.getPlayer();
        if(!(level.getBlockEntity(pos) instanceof ZhiziDeviceBlockEntity be))return InteractionResult.PASS;
        if(player==null || !be.canRotate(player))return InteractionResult.FAIL;
        if(level.isClientSide())return InteractionResult.SUCCESS;
        var state=level.getBlockState(pos);
        var next=player.isShiftKeyDown()?state.setValue(ZhiziDeviceBlock.FACING,context.getClickedFace())
            :state.setValue(ZhiziDeviceBlock.ROLL,(state.getValue(ZhiziDeviceBlock.ROLL)+1)%4);
        if(next!=state) {
            level.setBlock(pos,next,3);
            be.orientationChanged();
        }
        return InteractionResult.CONSUME;
    }
}
