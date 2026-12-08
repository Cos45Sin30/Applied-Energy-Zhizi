package cn.blockforge.zhizi.memo;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

public final class MemoNotebookItem extends Item {
    public MemoNotebookItem() { super(new Properties().stacksTo(1).fireResistant()); }

    @Override
    public boolean onDroppedByPlayer(ItemStack stack, Player player) { return false; }

    @Override
    public boolean canFitInsideContainerItems(ItemStack stack) { return false; }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (player instanceof ServerPlayer serverPlayer && MemoBook.owns(serverPlayer, stack))
            MemoBook.get(serverPlayer.getServer()).show(serverPlayer, MemoBook.View.BOOK, null, "");
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        if (context.getPlayer() instanceof ServerPlayer player && MemoBook.owns(player, stack)) {
            var pos = context.getClickedPos();
            var book = MemoBook.get(player.getServer());
            if (MemoBook.near(player, pos) && !book.openAttached(player, pos)) {
                var item = player.serverLevel().getBlockState(pos).getBlock().asItem();
                book.show(player, player.isShiftKeyDown() ? MemoBook.View.ATTACH : MemoBook.View.QUICK,
                    pos, BuiltInRegistries.ITEM.getKey(item).toString());
            }
        }
        return InteractionResult.sidedSuccess(context.getLevel().isClientSide());
    }

    public static void interact(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !MemoBook.owns(player, event.getItemStack())) return;
        var id = MemoBook.marker(event.getTarget());
        if (id != null && MemoBook.get(player.getServer()).openAttached(player, id)) {
            event.setCancellationResult(InteractionResult.CONSUME);
            event.setCanceled(true);
        }
    }
}
