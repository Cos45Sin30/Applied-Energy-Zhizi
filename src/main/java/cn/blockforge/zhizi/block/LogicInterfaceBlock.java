package cn.blockforge.zhizi.block;

import cn.blockforge.zhizi.blockentity.LogicInterfaceBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** No MenuProvider or UI hook, including empty-hand, held-item and shift interactions. */
public final class LogicInterfaceBlock extends ZhiziDeviceBlock {
    public LogicInterfaceBlock(Properties properties) { super(properties); }
    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.block();
    }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new LogicInterfaceBlockEntity(pos, state);
    }
    @Override protected boolean isSignalSource(BlockState state) {return true;}
    @Override protected int getSignal(BlockState state,net.minecraft.world.level.BlockGetter world,BlockPos pos,net.minecraft.core.Direction direction) {
        
        return world.getBlockEntity(pos) instanceof LogicInterfaceBlockEntity endpoint && endpoint.targetResolved() && direction==endpoint.targetFace()?endpoint.runtimeSignal():0;
    }
    @Override protected int getDirectSignal(BlockState state,net.minecraft.world.level.BlockGetter world,BlockPos pos,net.minecraft.core.Direction direction) {
        return getSignal(state,world,pos,direction);
    }
}
