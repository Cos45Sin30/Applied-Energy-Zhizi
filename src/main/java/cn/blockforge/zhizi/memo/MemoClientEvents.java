package cn.blockforge.zhizi.memo;

import cn.blockforge.zhizi.Zhizi;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.SubmitCustomGeometryEvent;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import net.minecraft.util.TriState;

@EventBusSubscriber(modid = Zhizi.MODID, value = Dist.CLIENT)
public final class MemoClientEvents {
    private MemoClientEvents() {}

    @SubscribeEvent
    public static void renderHud(RenderGuiEvent.Post event) {
        MemoScreen.renderHud(event);
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        MemoScreen.clearHud();
    }

    @SubscribeEvent
    public static void hideBubbleNameTag(RenderNameTagEvent.CanRender event) {
        if (event.getEntity() instanceof Interaction marker && marker.hasCustomName()
            && marker.getCustomName().getString().startsWith(MemoBook.BUBBLE_PREFIX))
            event.setCanRender(TriState.FALSE);
    }

    @SubscribeEvent
    public static void renderBubbles(SubmitCustomGeometryEvent event) {
        var camera = event.getLevelRenderState().cameraRenderState;
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        for (var entity : level.entitiesForRendering()) {
            if (!(entity instanceof Interaction) || entity.getCustomName() == null
                || camera.pos.distanceToSqr(entity.position()) > 48 * 48) continue;
            var raw = entity.getCustomName().getString();
            if (!raw.startsWith(MemoBook.BUBBLE_PREFIX)) continue;
            boolean current = raw.startsWith(MemoBook.BUBBLE_HEADER);
            var fields = raw.substring(current ? MemoBook.BUBBLE_HEADER.length() : MemoBook.BUBBLE_PREFIX.length())
                .split("\n", current ? 4 : 3);
            if (fields.length < (current ? 4 : 2)) continue;
            var icon = Identifier.tryParse(fields[0]);
            if (icon == null) continue;
            var stack = BuiltInRegistries.ITEM.getOptional(icon).map(ItemStack::new).orElse(ItemStack.EMPTY);
            String custom = current ? fields[2] : fields[1].equals(fields[0]) ? "" : fields[1];
            String body = current ? fields[3] : fields.length == 3 ? fields[2] : "";
            var text = MemoBook.title(custom, fields[0]).copy().withStyle(net.minecraft.ChatFormatting.BOLD);
            if (!body.isBlank()) text.append(Component.literal("\n" + body));
            MemoBubbleRenderer.submit(event.getPoseStack(), event.getSubmitNodeCollector(), camera, entity, text, stack,
                current && fields[1].equals("1"), Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false));
        }
    }
}
