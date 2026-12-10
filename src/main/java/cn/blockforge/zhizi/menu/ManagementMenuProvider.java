package cn.blockforge.zhizi.menu;

import cn.blockforge.zhizi.blockentity.ZhiziDeviceBlockEntity;
import cn.blockforge.zhizi.management.WorldManagementService;
import cn.blockforge.zhizi.part.PanelPart;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;

/** Only real server interactions construct this provider. Extra opening data comes from its menu. */
public final class ManagementMenuProvider implements MenuProvider {
    private final ServerPlayer player;
    private final ZhiziDeviceBlockEntity legacy;
    private final PanelPart part;
    private DispatcherManagementMenu created;
    private ManagementMenuProvider(ServerPlayer player,ZhiziDeviceBlockEntity legacy,PanelPart part){this.player=player;this.legacy=legacy;this.part=part;}
    public static boolean open(ServerPlayer player,ZhiziDeviceBlockEntity anchor){
        return open(new ManagementMenuProvider(player,anchor,null));
    }
    public static boolean open(ServerPlayer player,PanelPart anchor){
        return open(new ManagementMenuProvider(player,null,anchor));
    }
    private boolean canOpen(){return part!=null?WorldManagementService.canOpen(player,part):WorldManagementService.canOpen(player,legacy);}
    private static boolean open(ManagementMenuProvider provider){
        if(!provider.canOpen()){
            cn.blockforge.zhizi.persistence.CompoundTags.playerMessage(provider.player, Component.literal("Management unavailable"),true);return false;
        }
        var opened=provider.player.openMenu(provider,buffer->{
            if(provider.created==null)throw new IllegalStateException("MENU_NOT_CREATED");provider.created.openData().write(buffer);
        });
        return opened.isPresent();
    }
    @Override public Component getDisplayName(){return Component.translatable(part != null && part.kind() == PanelPart.Kind.INTEGRATION ? "menu.zhizi.integration" : "menu.zhizi.management");}
    @Override public AbstractContainerMenu createMenu(int container,Inventory inventory,Player actor){
        if(actor!=player || inventory.player!=player || !canOpen())return null;
        created=part!=null?new DispatcherManagementMenu(container,inventory,player,part):new DispatcherManagementMenu(container,inventory,player,legacy);
        return created;
    }
}
