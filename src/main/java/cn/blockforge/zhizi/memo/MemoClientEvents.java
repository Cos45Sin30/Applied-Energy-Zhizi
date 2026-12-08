package cn.blockforge.zhizi.memo;

import cn.blockforge.zhizi.Zhizi;
import com.mojang.blaze3d.vertex.PoseStack;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.RenderNameTagEvent;
import net.neoforged.neoforge.common.util.TriState;

@EventBusSubscriber(modid = Zhizi.MODID, value = Dist.CLIENT)
public final class MemoClientEvents {
    private static MethodHandle limitismRenderer = findLimitismRenderer();

    private MemoClientEvents() {}

    private static MethodHandle findLimitismRenderer() {
        if (!ModList.get().isLoaded("limitism")) return null;
        try {
            var renderer = Class.forName("cn.blockforge.generated.limitism.client.BubbleRenderer");
            return MethodHandles.publicLookup().findStatic(renderer, "renderBlockMemo", MethodType.methodType(
                void.class, PoseStack.class, Camera.class, Entity.class, Component.class, ItemStack.class, boolean.class, float.class));
        } catch (ReflectiveOperationException unavailable) {
            return null;
        }
    }

    @SubscribeEvent
    public static void renderHud(RenderGuiEvent.Post event) {
        MemoScreen.renderHud(event);
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        MemoScreen.clearHud();
    }

    @SubscribeEvent
    public static void hideBubbleNameTag(RenderNameTagEvent event) {
        if (event.getEntity() instanceof Interaction marker && marker.hasCustomName()
            && marker.getCustomName().getString().startsWith(MemoBook.BUBBLE_PREFIX))
            event.setCanRender(TriState.FALSE);
    }

    @SubscribeEvent
    public static void renderBubbles(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_WEATHER) return;
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        for (var entity : level.entitiesForRendering()) {
            if (!(entity instanceof Interaction) || entity.getCustomName() == null
                || event.getCamera().getPosition().distanceToSqr(entity.position()) > 48 * 48) continue;
            var raw = entity.getCustomName().getString();
            if (!raw.startsWith(MemoBook.BUBBLE_PREFIX)) continue;
            boolean current = raw.startsWith(MemoBook.BUBBLE_HEADER);
            var fields = raw.substring(current ? MemoBook.BUBBLE_HEADER.length() : MemoBook.BUBBLE_PREFIX.length())
                .split("\n", current ? 4 : 3);
            if (fields.length < (current ? 4 : 2)) continue;
            var icon = ResourceLocation.tryParse(fields[0]);
            if (icon == null) continue;
            var stack = new ItemStack(BuiltInRegistries.ITEM.get(icon));
            String custom = current ? fields[2] : fields[1].equals(fields[0]) ? "" : fields[1];
            String body = current ? fields[3] : fields.length == 3 ? fields[2] : "";
            var text = MemoBook.title(custom, fields[0]).copy().withStyle(net.minecraft.ChatFormatting.BOLD);
            if (!body.isBlank()) text.append(Component.literal("\n" + body));
            renderBubble(event.getPoseStack(), event.getCamera(), entity, text, stack, current && fields[1].equals("1"),
                event.getPartialTick().getGameTimeDeltaPartialTick(false));
        }
    }

    private static void renderBubble(PoseStack pose, Camera camera, Entity entity, Component text,
            ItemStack icon, boolean timed, float partialTick) {
        if (limitismRenderer != null) {
            try {
                limitismRenderer.invokeExact(pose, camera, entity, text, icon, timed, partialTick);
                return;
            } catch (Throwable failure) {
                System.getLogger("zhizi.memo").log(System.Logger.Level.WARNING, "Limitism bubble renderer failed", failure);
                limitismRenderer = null;
            }
        }
        MemoBubbleRenderer.render(pose, camera, entity, text, icon, timed, partialTick);
    }
}
