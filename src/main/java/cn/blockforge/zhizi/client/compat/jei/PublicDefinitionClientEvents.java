package cn.blockforge.zhizi.client.compat.jei;

import java.util.Objects;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** Client tick bridge contains no JEI class references; harmless when JEI is absent. */
@EventBusSubscriber(modid="zhizi",value=Dist.CLIENT)
public final class PublicDefinitionClientEvents {
    private PublicDefinitionClientEvents() { }
    private static Runnable update=()->{};
    public static void updateWith(Runnable next){update=Objects.requireNonNull(next);}
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){update.run();}
}
