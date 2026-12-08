package cn.blockforge.zhizi.visual;

import cn.blockforge.zhizi.part.PanelPart;
import java.util.*;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/** Bounded display refresh; no chunk scan and no authority/energy mutation. */
@EventBusSubscriber(modid="zhizi")
public final class PanelVisualRefresh {
    private static final Set<PanelPart> PARTS=Collections.newSetFromMap(new WeakHashMap<>());
    private PanelVisualRefresh(){}
    public static void add(PanelPart part){if(PARTS.size()<512)PARTS.add(part);}
    public static void remove(PanelPart part){PARTS.remove(part);}
    @SubscribeEvent public static void post(LevelTickEvent.Post event){
        if(!(event.getLevel() instanceof ServerLevel level)||level.getGameTime()%10!=0)return;
        for(var part:List.copyOf(PARTS))if(part.getLevel()==level&&part.present())part.refreshDisplay();
    }
}
