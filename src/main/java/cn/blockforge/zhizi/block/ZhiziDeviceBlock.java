package cn.blockforge.zhizi.block;

import cn.blockforge.zhizi.blockentity.ZhiziDeviceBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

public abstract class ZhiziDeviceBlock extends Block implements EntityBlock {
    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    public static final IntegerProperty ROLL = IntegerProperty.create("roll", 0, 3);
    protected ZhiziDeviceBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(ROLL, 0).setValue(cn.blockforge.zhizi.visual.DeviceChannelVisual.ONLINE,false));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, ROLL,cn.blockforge.zhizi.visual.DeviceChannelVisual.ONLINE);
    }
    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getClickedFace());
    }
    /** Local +Y, rotated around local front. Used by cable ports and C8 models. */
    public static Direction localUp(BlockState state) {
        Direction front = state.getValue(FACING);
        Direction up = front == Direction.UP ? Direction.NORTH
            : front == Direction.DOWN ? Direction.SOUTH : Direction.UP;
        for (int i = 0; i < state.getValue(ROLL); i++) up = cross(front, up);
        return up;
    }
    private static Direction cross(Direction a, Direction b) {
        int x = a.getStepY()*b.getStepZ()-a.getStepZ()*b.getStepY();
        int y = a.getStepZ()*b.getStepX()-a.getStepX()*b.getStepZ();
        int z = a.getStepX()*b.getStepY()-a.getStepY()*b.getStepX();
        for (Direction d : Direction.values())
            if (d.getStepX()==x && d.getStepY()==y && d.getStepZ()==z) return d;
        throw new IllegalArgumentException("Parallel orientation axes");
    }
    @Override protected BlockState rotate(BlockState state, Rotation rotation) {
        Direction front = rotation.rotate(state.getValue(FACING));
        Direction up = rotation.rotate(localUp(state));
        for (int roll=0; roll<4; roll++) {
            BlockState candidate = state.setValue(FACING,front).setValue(ROLL,roll);
            if (localUp(candidate)==up) return candidate;
        }
        return state;
    }
    @Override protected net.minecraft.world.ItemInteractionResult useItemOn(ItemStack stack,BlockState state,Level level,
        BlockPos pos,net.minecraft.world.entity.player.Player player,net.minecraft.world.InteractionHand hand,
        net.minecraft.world.phys.BlockHitResult hit){
        if(stack.getItem() instanceof cn.blockforge.zhizi.item.LogicWrenchItem)
            return net.minecraft.world.ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        return super.useItemOn(stack,state,level,pos,player,hand,hit);
    }
    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level,pos,state,placer,stack);
        if (!level.isClientSide && placer instanceof net.minecraft.world.entity.player.Player player
            && level.getBlockEntity(pos) instanceof ZhiziDeviceBlockEntity be) be.placedBy(player);
    }
    @Override protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if(!state.is(next.getBlock()) && !level.isClientSide
            && level.getBlockEntity(pos) instanceof ZhiziDeviceBlockEntity device) {
            if(device instanceof cn.blockforge.zhizi.blockentity.DispatcherBlockEntity dispatcher){
                var token=dispatcher.prepareRecoveryDrop();
                if(!token.isEmpty())Block.popResource(level,pos,token);
                dispatcher.sealPowerLedger();
                net.minecraft.world.Containers.dropContents(level, pos, dispatcher.dispatchCards());
                net.minecraft.world.Containers.dropContents(level, pos, dispatcher.breakUpgradeInventory());
            }
            cn.blockforge.zhizi.membership.MembershipRuntime.removed(device);
        }
        super.onRemove(state,level,pos,next,moving);
    }
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : (world,pos,current,be) -> {
            if (be instanceof ZhiziDeviceBlockEntity device) device.serverTick();
        };
    }
    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        if (this instanceof DispatcherBlock) return Block.box(0,0,0,16,16,16);
        return switch (state.getValue(FACING)) {
            case NORTH -> Block.box(0,0,14,16,16,16);
            case SOUTH -> Block.box(0,0,0,16,16,2);
            case WEST -> Block.box(14,0,0,16,16,16);
            case EAST -> Block.box(0,0,0,2,16,16);
            case UP -> Block.box(0,0,0,16,2,16);
            case DOWN -> Block.box(0,14,0,16,16,16);
        };
    }
}
