package cn.blockforge.zhizi.compat.mekanism;

import cn.blockforge.zhizi.access.*;
import cn.blockforge.zhizi.logic.ResourceMark;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

/** Optional linkage gate. No common signature or static field links a Mek class. */
public final class ChemicalSupport {
    private ChemicalSupport(){}
    public static boolean available(){
        var mods=net.neoforged.fml.ModList.get();return mods!=null&&mods.isLoaded("mekanism");
    }
    public static boolean tagged(ResourceLocation id, ResourceLocation tag) {
        return available() && MekChemicalPort.tagged(id, tag);
    }
    public static java.util.List<ResourceMark> preview(ResourceLocation id, boolean tag) {
        return available() ? MekChemicalPort.preview(id, tag) : java.util.List.of();
    }
    public static boolean registered(ResourceLocation id){return available()&&MekChemicalPort.registered(id);}
    public static boolean hasPort(ServerLevel level,BlockPos pos,Direction face){
        return available()&&MekChemicalPort.hasPort(level,pos,face);
    }
    public static ResourcePort<ResourcePort.Key> port(ServerLevel level,BlockPos pos,Direction face,BooleanSupplier gate){
        return available()?new MekChemicalPort(level,pos,face,gate):new UnavailableResourcePort(ResourcePort.Status.UNSUPPORTED);
    }
    /** JEI callers pass getIngredient(); only native chemical stacks become chemical marks. */
    public static Optional<ResourceMark> tryMark(Object ingredient){return available()?MekChemicalGhost.mark(ingredient):Optional.empty();}
    public static Optional<ResourceMark> ghost(Object ingredient){return tryMark(ingredient);}
    /** Read-only peek on a defensive copy; never extracts or modulates the carried item. */
    public static Optional<ResourceMark> itemMark(ItemStack stack){return available()?MekChemicalGhost.itemMark(stack):Optional.empty();}
    public record Icon(ResourceLocation texture,int tint){}
    public static Optional<Icon> icon(ResourceMark mark){return available()?MekChemicalGhost.icon(mark):Optional.empty();}
    public static Component label(ResourceMark mark){
        if(available())return MekChemicalGhost.label(mark);
        return Component.literal(mark.key() instanceof ResourceKeys.Chemical c?c.id().toString():String.valueOf(mark.key()));
    }
}
