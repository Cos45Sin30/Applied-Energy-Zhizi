package cn.blockforge.zhizi.compat.mekanism;

import cn.blockforge.zhizi.access.ResourceKeys;
import cn.blockforge.zhizi.logic.*;
import java.util.Optional;
import mekanism.api.MekanismAPI;
import mekanism.api.chemical.ChemicalStack;
import mekanism.common.capabilities.Capabilities;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** Resolved only after the modern ModList guard; all container operations are read-only. */
final class MekChemicalGhost {
    private MekChemicalGhost(){}
    static Optional<ResourceMark> mark(Object ingredient){
        if(!(ingredient instanceof ChemicalStack stack)||stack.isEmpty())return Optional.empty();
        var id=stack.getChemicalHolder().unwrapKey().orElseThrow().location();
        return MekChemicalPort.registered(id)?Optional.of(new ResourceMark(ValueType.CHEMICAL_KEY,new ResourceKeys.Chemical(id))):Optional.empty();
    }
    static Optional<ResourceMark> itemMark(ItemStack stack){
        if(stack==null||stack.isEmpty())return Optional.empty();
        var handler=stack.copy().getCapability(Capabilities.CHEMICAL.item());
        if(handler==null)return Optional.empty();
        int count=handler.getChemicalTanks();if(count<0||count>128)return Optional.empty();
        for(int i=0;i<count;i++){var result=mark(handler.getChemicalInTank(i));if(result.isPresent())return result;}
        return Optional.empty();
    }
    static Optional<ChemicalSupport.Icon> icon(ResourceMark mark){
        if(!(mark.key() instanceof ResourceKeys.Chemical c)||!MekChemicalPort.registered(c.id()))return Optional.empty();
        var chemical=MekanismAPI.CHEMICAL_REGISTRY.get(c.id());
        return Optional.of(new ChemicalSupport.Icon(chemical.getIcon(),chemical.getTint()));
    }
    static Component label(ResourceMark mark){
        if(mark.key() instanceof ResourceKeys.Chemical c&&MekChemicalPort.registered(c.id()))return MekanismAPI.CHEMICAL_REGISTRY.get(c.id()).getTextComponent();
        return Component.literal(String.valueOf(mark.key()));
    }
}
