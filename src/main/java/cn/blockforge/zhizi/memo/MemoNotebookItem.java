package cn.blockforge.zhizi.memo;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

public final class MemoNotebookItem extends Item {
    public MemoNotebookItem() { super(cn.blockforge.zhizi.registry.ZhiziRegistries.itemProperties("memo_notebook").stacksTo(1).fireResistant()); }

    @Override
    public boolean onDroppedByPlayer(ItemStack stack, Player player) { return false; }

    @Override
    public boolean canFitInsideContainerItems() { return false; }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (player instanceof ServerPlayer serverPlayer && MemoBook.owns(serverPlayer, stack))
            MemoBook.get(serverPlayer.level().getServer()).show(serverPlayer, MemoBook.View.BOOK, null, "");
        return InteractionResult.SUCCESS;
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        if (context.getPlayer() instanceof ServerPlayer player && MemoBook.owns(player, stack)) {
            var pos = context.getClickedPos();
            var book = MemoBook.get(player.level().getServer());
            if (MemoBook.near(player, pos) && !book.openAttached(player, pos)) {
                var item = player.level().getBlockState(pos).getBlock().asItem();
                book.show(player, player.isShiftKeyDown() ? MemoBook.View.ATTACH : MemoBook.View.QUICK,
                    pos, BuiltInRegistries.ITEM.getKey(item).toString());
            }
        }
        return InteractionResult.SUCCESS;
    }

    public static void interact(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !MemoBook.owns(player, event.getItemStack())) return;
        var id = MemoBook.marker(event.getTarget());
        if (id != null && MemoBook.get(player.level().getServer()).openAttached(player, id)) {
            event.setCancellationResult(InteractionResult.CONSUME);
            event.setCanceled(true);
        }
    }
}
