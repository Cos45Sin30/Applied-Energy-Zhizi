package cn.blockforge.zhizi.item;

import cn.blockforge.zhizi.recovery.CoreRecordStore;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

/**
 * Reference only. CUSTOM_DATA already supplies Minecraft's persistent/network component codecs.
 * Right-click/host attachment is intentionally connected by root after lifecycle integration.
 */
public final class RecoveryTokenItem extends Item {
    private static final Set<String> KEYS = Set.of("recordId", "owner", "nonce");
    public RecoveryTokenItem(Properties properties) { super(properties.stacksTo(1)); }
    public ItemStack createToken(CoreRecordStore.Token token) {
        var stack = new ItemStack(this);
        var tag = new CompoundTag();
        tag.putUUID("recordId", token.recordId()); tag.putUUID("owner", token.owner()); tag.putUUID("nonce", token.nonce());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return stack;
    }
    @Override public net.minecraft.world.InteractionResult useOn(net.minecraft.world.item.context.UseOnContext context){
        if(!(context.getLevel().getBlockEntity(context.getClickedPos()) instanceof cn.blockforge.zhizi.blockentity.DispatcherBlockEntity host))
            return net.minecraft.world.InteractionResult.PASS;
        if(context.getLevel().isClientSide)return net.minecraft.world.InteractionResult.SUCCESS;
        if(!(context.getPlayer() instanceof net.minecraft.server.level.ServerPlayer player))return net.minecraft.world.InteractionResult.FAIL;
        var reference=readReference(context.getItemInHand());
        if(reference.isEmpty())return net.minecraft.world.InteractionResult.FAIL;
        var result=cn.blockforge.zhizi.recovery.WorldRecoveryService.claim(player,host,reference.get());
        if(result.success()&&host.installRecovery(result.attachment())){
            context.getItemInHand().shrink(1);
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.zhizi.recovery_attached"),true);
            return net.minecraft.world.InteractionResult.CONSUME;
        }
        player.displayClientMessage(net.minecraft.network.chat.Component.translatable("message.zhizi.recovery_rejected"),true);
        return net.minecraft.world.InteractionResult.FAIL;
    }
    /** Strict payload shape and UUID encoding; malformed input cannot turn into a default ID. */
    public static Optional<CoreRecordStore.Token> readReference(ItemStack stack) {
        if (stack == null || !(stack.getItem() instanceof RecoveryTokenItem) || stack.getCount() != 1)
            return Optional.empty();
        var data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return Optional.empty();
        var tag = data.copyTag();
        if (!tag.getAllKeys().equals(KEYS) || !tag.hasUUID("recordId") || !tag.hasUUID("owner") || !tag.hasUUID("nonce"))
            return Optional.empty();
        return Optional.of(new CoreRecordStore.Token(tag.getUUID("recordId"), tag.getUUID("owner"), tag.getUUID("nonce")));
    }
}
