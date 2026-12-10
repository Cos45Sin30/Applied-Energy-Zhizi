package cn.blockforge.zhizi.part;

import appeng.api.parts.IPartItem;
import appeng.api.parts.PartHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;

/** Own public-API part item; AE2 handles placement, persistence and dismantling. */
public final class PanelPartItem extends Item implements IPartItem<PanelPart> {
    private final PanelPart.Kind kind;
    public PanelPartItem(Properties properties, PanelPart.Kind kind) {
        super(properties);
        this.kind = kind;
    }
    public PanelPart.Kind kind() { return kind; }
    @Override public Class<PanelPart> getPartClass() { return PanelPart.class; }
    @Override public PanelPart createPart() { return new PanelPart(this); }
    @Override public InteractionResult useOn(UseOnContext context) { return PartHelper.usePartItem(context); }
    @Override public void appendHoverText(ItemStack stack, TooltipContext context, net.minecraft.world.item.component.TooltipDisplay display, java.util.function.Consumer<Component> tooltip,
            net.minecraft.world.item.TooltipFlag flag) {
        if (kind == PanelPart.Kind.INTEGRATION)
            tooltip.accept(Component.translatable("item.zhizi.logic_integration_panel.recipe").withStyle(net.minecraft.ChatFormatting.GRAY));
    }
    @Override public Component getName(ItemStack stack) {
        return Component.translatable(switch (kind) {
            case DISPLAY -> "item.zhizi.display_panel_part";
            case DISPATCH -> "item.zhizi.dispatch_panel_part";
            case INTEGRATION -> "item.zhizi.logic_integration_panel";
        });
    }
}
