package cn.blockforge.zhizi.client.compat.jei;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import cn.blockforge.zhizi.client.screen.DispatcherManagementScreen;
import cn.blockforge.zhizi.logic.ResourceMark;
import cn.blockforge.zhizi.logic.ValueType;
import java.util.ArrayList;
import java.util.List;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
import mezz.jei.api.ingredients.ITypedIngredient;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.fluids.FluidStack;

/** Optional JEI boundary. Captured targets become invalid on selection, field or revision changes. */
public final class DispatcherGhostHandler implements IGhostIngredientHandler<DispatcherManagementScreen> {
    @Override public <I> List<Target<I>> getTargetsTyped(DispatcherManagementScreen screen,ITypedIngredient<I> ingredient,boolean doStart){
        Object value=ingredient.getIngredient();
        // Optional native ingredient dispatch stays behind the runtime presence gate.
        if(!(value instanceof ItemStack)&&!(value instanceof FluidStack)
            &&cn.blockforge.zhizi.compat.mekanism.ChemicalSupport.tryMark(value).isEmpty())return List.of();
        var result=new ArrayList<Target<I>>();
        for(var captured:screen.ghostTargets())if(mark(value,captured.type())!=null)result.add(new Target<>(){
            @Override public Rect2i getArea(){return screen.screenArea(captured.area());}
            @Override public void accept(I dropped){var identity=mark(dropped,captured.type());if(identity!=null)screen.acceptGhost(captured,identity);}
        });
        return List.copyOf(result);
    }
    private static ResourceMark mark(Object value,ValueType type){
        if (type == null) {
            if (value instanceof ItemStack stack && cn.blockforge.zhizi.item.DispatchCardItem.id(stack) != null) return null;
            var chemical = mark(value, ValueType.CHEMICAL_KEY);
            if (chemical != null) return chemical;
            var fluid = mark(value, ValueType.FLUID_KEY);
            return fluid != null ? fluid : mark(value, ValueType.ITEM_KEY);
        }
        if(type==ValueType.CHEMICAL_AMOUNT||type==ValueType.CHEMICAL_KEY){
            var nativeMark=value instanceof ItemStack stack?cn.blockforge.zhizi.compat.mekanism.ChemicalSupport.itemMark(stack):cn.blockforge.zhizi.compat.mekanism.ChemicalSupport.tryMark(value);
            return nativeMark.filter(mark->mark.supports(type)).orElse(null);
        }
        if(value instanceof ItemStack stack&&!stack.isEmpty()){
            var copy=stack.copyWithCount(1);
            if(type==ValueType.ITEM_AMOUNT||type==ValueType.ITEM_KEY){var key=AEItemKey.of(copy);return key==null?null:new ResourceMark(ValueType.ITEM_KEY,key);}
            if(type==ValueType.FLUID_AMOUNT_MB||type==ValueType.FLUID_KEY){
                var content=appeng.api.behaviors.ContainerItemStrategies.getContainedStack(copy,appeng.api.stacks.AEKeyType.fluids());
                if(content!=null&&content.what() instanceof AEFluidKey key)return new ResourceMark(ValueType.FLUID_KEY,key);
            }
        }else if(value instanceof FluidStack fluid&&!fluid.isEmpty()&&(type==ValueType.FLUID_AMOUNT_MB||type==ValueType.FLUID_KEY)){
            var key=AEFluidKey.of(fluid.copy());return key==null?null:new ResourceMark(ValueType.FLUID_KEY,key);
        }
        return null;
    }
    @Override public void onComplete(){}
}
