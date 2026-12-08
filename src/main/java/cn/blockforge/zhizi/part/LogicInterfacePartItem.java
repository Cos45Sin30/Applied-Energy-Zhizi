package cn.blockforge.zhizi.part;

import appeng.api.parts.IPartItem;
import appeng.api.parts.PartHelper;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;

public final class LogicInterfacePartItem extends Item implements IPartItem<LogicInterfacePart> {
    public LogicInterfacePartItem(Properties properties) { super(properties); }
    @Override public String getDescriptionId() { return "block.zhizi.logic_interface"; }
    @Override public Class<LogicInterfacePart> getPartClass() { return LogicInterfacePart.class; }
    @Override public LogicInterfacePart createPart() { return new LogicInterfacePart(this); }
    @Override public InteractionResult useOn(UseOnContext context) { return PartHelper.usePartItem(context); }
}
