package cn.blockforge.zhizi.runtime;

import cn.blockforge.zhizi.blockentity.LogicEndpoint;
import cn.blockforge.zhizi.item.BreakUpgradeItem;
import cn.blockforge.zhizi.logic.LogicChannel;
import cn.blockforge.zhizi.mixin.DispenserBehaviorAccess;
import com.mojang.authlib.GameProfile;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DefaultDispenseItemBehavior;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.DirectionalPlaceContext;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

final class LogicWorldActions {
    private LogicWorldActions() {}

    static void breakBlock(ServerLevel level, BlockPos target, UUID owner, List<ItemStack> upgrades) {
        var state = level.getBlockState(target);
        if (owner == null || state.isAir() || state.getDestroySpeed(level, target) < 0) return;
        int tier = 0;
        boolean silk = false;
        for (var upgrade : upgrades) {
            if (upgrade.getItem() instanceof BreakUpgradeItem item) {
                tier = Math.max(tier, item.miningLevel());
                silk |= item.silkTouch();
            }
        }
        var tool = switch (tier) {
            case 1 -> new ItemStack(Items.WOODEN_PICKAXE);
            case 2 -> new ItemStack(Items.STONE_PICKAXE);
            case 3 -> new ItemStack(Items.IRON_PICKAXE);
            case 4 -> new ItemStack(Items.DIAMOND_PICKAXE);
            case 5 -> new ItemStack(Items.NETHERITE_PICKAXE);
            default -> ItemStack.EMPTY;
        };
        if (silk) {
            if (tool.isEmpty()) tool = new ItemStack(Items.STICK);
            var silkTouch = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SILK_TOUCH);
            tool.enchant(silkTouch, 1);
        }
        var fake = FakePlayerFactory.get(level, new GameProfile(owner, "[Zhizi]"));
        fake.setItemInHand(InteractionHand.MAIN_HAND, tool);
        try {
            fake.gameMode.destroyBlock(target);
        } finally {
            fake.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        }
    }

    static boolean canPlaceFluid(ServerLevel level, LogicEndpoint endpoint, cn.blockforge.zhizi.access.ResourceKeys.Fluid key) {
        var fluid = key.nativeKey().getFluid();
        var state = fluid.defaultFluidState();
        var target = level.getBlockState(endpoint.targetPosition());
        return !state.createLegacyBlock().isAir() && state.isSource()
            && (target.isAir() || target.canBeReplaced(fluid)
                || target.getBlock() instanceof net.minecraft.world.level.block.LiquidBlockContainer container
                    && container.canPlaceLiquid(null, level, endpoint.targetPosition(), target, fluid));
    }

    static boolean placeFluid(ServerLevel level, LogicEndpoint endpoint, cn.blockforge.zhizi.access.ResourceKeys.Fluid key, UUID owner) {
        if (owner == null || !canPlaceFluid(level, endpoint, key)) return false;
        var fake = FakePlayerFactory.get(level, new GameProfile(owner, "[Zhizi]"));
        var pos = endpoint.targetPosition();
        var direction = endpoint.targetFace();
        if (!level.mayInteract(fake, pos)) return false;
        var fluid = key.nativeKey().getFluid();
        var previous = level.getBlockState(pos);
        var flags = net.minecraft.world.level.block.Block.UPDATE_ALL;
        var snapshot = net.neoforged.neoforge.common.util.BlockSnapshot.create(level.dimension(), level, pos, flags);
        boolean placed;
        if (fluid.getBucket() instanceof BucketItem bucket) {
            placed = bucket.emptyContents(fake, level, pos, null, new ItemStack(bucket));
        } else if (level.environmentAttributes().getValue(net.minecraft.world.attribute.EnvironmentAttributes.WATER_EVAPORATES, net.minecraft.world.phys.Vec3.atCenterOf(pos), null) && fluid.is(net.minecraft.tags.FluidTags.WATER)) {
            placed = false;
        } else if (previous.getBlock() instanceof net.minecraft.world.level.block.LiquidBlockContainer container
                && container.canPlaceLiquid(fake, level, pos, previous, fluid)) {
            placed = container.placeLiquid(level, pos, previous, fluid.defaultFluidState());
        } else {
            placed = level.setBlock(pos, fluid.defaultFluidState().createLegacyBlock(), flags);
        }
        if (!placed || previous.equals(level.getBlockState(pos))) return placed;
        if (!net.neoforged.neoforge.event.EventHooks.onBlockPlace(fake, snapshot, direction.getOpposite())) return true;
        snapshot.restore(flags);
        return false;
    }

    static ItemStack use(ServerLevel level, LogicEndpoint endpoint, LogicChannel.Action action, ItemStack stack) {
        var position = endpoint.getBlockPos();
        var facing = endpoint.targetFace().getOpposite();
        if (action == LogicChannel.Action.PLACE) {
            if (stack.getItem() instanceof BlockItem block)
                block.place(new DirectionalPlaceContext(level, endpoint.targetPosition(), facing, stack, facing));
            return stack;
        }
        var state = Blocks.DISPENSER.defaultBlockState().setValue(DispenserBlock.FACING, facing);
        var buffer = new DispenserBlockEntity(position, state);
        buffer.setLevel(level);
        var source = new BlockSource(level, position, state, buffer);
        var behavior = action == LogicChannel.Action.DROP ? new DefaultDispenseItemBehavior()
            : ((DispenserBehaviorAccess) Blocks.DISPENSER).zhizi$behavior(level, stack);
        var remainder = behavior.dispense(source, stack);
        for (int i = 0; i < buffer.getContainerSize(); i++) {
            var byproduct = buffer.getItem(i);
            if (!byproduct.isEmpty()) net.minecraft.world.Containers.dropItemStack(level,
                endpoint.targetPosition().getX() + .5, endpoint.targetPosition().getY() + .5,
                endpoint.targetPosition().getZ() + .5, byproduct);
        }
        return remainder;
    }
}
