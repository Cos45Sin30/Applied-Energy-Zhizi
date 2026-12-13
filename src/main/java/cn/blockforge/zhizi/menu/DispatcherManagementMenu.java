package cn.blockforge.zhizi.menu;

import cn.blockforge.zhizi.blockentity.ZhiziDeviceBlockEntity;
import cn.blockforge.zhizi.management.*;
import cn.blockforge.zhizi.network.*;
import cn.blockforge.zhizi.registry.ZhiziRegistries;
import com.google.gson.JsonObject;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;

/** One actual server-owned session; client factory stores opening data without authorizing it. */
public final class DispatcherManagementMenu extends AbstractContainerMenu {
    public static final int SCREEN_HEIGHT = 321;
    public static final int INVENTORY_X = 121;
    private static final int INVENTORY_Y = 244;
    private final WorldManagementService service;
    private final Player owner;
    private final ManagementOpenData wire;
    public static final int FIRST_CARD = 36;
    public static final int DISPATCH_WIDTH = 430;
    public static final int PROGRAMMER_WIDTH = 430;
    public static final int PROGRAMMER_EDITOR_END = 346;
    public static final int CARD_AREA_X = 347;
    public static final int CARD_AREA_Y = 57;
    public static final int PAPER_X = 252;
    public static final int READ_X = 229;
    public static final int PROGRAM_SLOT_Y = 6;
    private final net.minecraft.world.SimpleContainer programmerSlots = new net.minecraft.world.SimpleContainer(2);
    public static final int LABEL_GUN_X = 273;
    public static final int LABEL_GUN_Y = 5;
    private final net.minecraft.world.SimpleContainer labelGun = new net.minecraft.world.SimpleContainer(1);
    private boolean initial;
    private cn.blockforge.zhizi.logic.DispatchWorkspace.Placement upgradeCell;
    public static final int RELEASE_UPGRADES = 200;
    public static final int STORAGE_SIZE = 16;

    public boolean selectUpgrades(cn.blockforge.zhizi.blockentity.DispatcherBlockEntity dispatcher,
            cn.blockforge.zhizi.logic.DispatchWorkspace.Placement cell) {
        if (!dispatcher.selectBreakUpgradeCell((ServerPlayer) owner, cell)) return false;
        upgradeCell = cell;
        return true;
    }

    @Override public boolean clickMenuButton(Player player, int id) {
        if (id != RELEASE_UPGRADES || player != owner || service == null || wire.programmer()) return false;
        var dispatcher = service.cardDispatcher(true);
        return dispatcher != null && dispatcher.breakUpgrades(owner.getUUID(), upgradeCell) != null
            && selectUpgrades(dispatcher, null);
    }

    public int firstStorageSlot() { return FIRST_CARD + (wire.programmer() ? 2 : 0); }
    public ItemStack paper() { return programmerSlots.getItem(0); }
    public ItemStack readCard() { return programmerSlots.getItem(1); }
    public void encodeCard(ItemStack card, boolean rewrite) { programmerSlots.setItem(rewrite ? 1 : 0, card); }

    public DispatcherManagementMenu(int containerId,Inventory inventory,RegistryFriendlyByteBuf buffer){
        super(ZhiziRegistries.MANAGEMENT_MENU.get(),containerId);owner=inventory.player;service=null;wire=ManagementOpenData.read(containerId,buffer);
        addPlayerSlots(inventory);
        addCardSlots();
        if (!wire.programmer()) {
            addUpgradeSlots();
            addLabelGunSlot();
        }
    }
    public DispatcherManagementMenu(int containerId,Inventory inventory,ServerPlayer player,ZhiziDeviceBlockEntity anchor){
        this(containerId,inventory,player,new WorldManagementService(player,containerId,anchor));
    }
    public DispatcherManagementMenu(int containerId,Inventory inventory,ServerPlayer player,cn.blockforge.zhizi.part.PanelPart anchor){
        this(containerId,inventory,player,new WorldManagementService(player,containerId,anchor));
    }
    private DispatcherManagementMenu(int containerId,Inventory inventory,ServerPlayer player,WorldManagementService service){
        super(ZhiziRegistries.MANAGEMENT_MENU.get(),containerId);owner=player;
        if(inventory.player!=player)throw new IllegalArgumentException("NOT_AUTHORIZED");
        this.service=service;wire=new ManagementOpenData(containerId,service.session().sessionId(),service.session().anchor(),service.programmer());
        addPlayerSlots(inventory);
        addCardSlots();
        if (!wire.programmer()) {
            addUpgradeSlots();
            addLabelGunSlot();
        }
    }
    private void addPlayerSlots(Inventory inventory){
        int inventoryX = ((wire.programmer() ? PROGRAMMER_WIDTH : DISPATCH_WIDTH) - 9 * 18) / 2;
        for(int row=0;row<3;row++)for(int col=0;col<9;col++)
            addSlot(new net.minecraft.world.inventory.Slot(inventory,col+row*9+9,inventoryX+col*18,INVENTORY_Y+row*18));
        for(int col=0;col<9;col++)addSlot(new net.minecraft.world.inventory.Slot(inventory,col,inventoryX+col*18,INVENTORY_Y+58));
    }
    private void addCardSlots() {
        if (wire.programmer()) {
            addSlot(programmingSlot(0, PAPER_X));
            addSlot(programmingSlot(1, READ_X));
        }

        // Address the selected dispatcher's actual inventory on the server and a synced mirror on the client.
        var mirror = new net.minecraft.world.SimpleContainer(STORAGE_SIZE);
        for (int index = 0; index < STORAGE_SIZE; index++) {
            int cardSlot = index;
            addSlot(new net.minecraft.world.inventory.Slot(mirror, cardSlot,
                    CARD_AREA_X + index % 4 * 18, CARD_AREA_Y + index / 4 * 18) {
                private net.minecraft.world.Container inventory(boolean edit) {
                    if (service == null) return mirror;
                    var dispatcher = service.cardDispatcher(edit);
                    return dispatcher == null ? null : dispatcher.dispatchCards();
                }
                @Override public ItemStack getItem() {
                    var inventory = inventory(true);
                    return inventory == null ? ItemStack.EMPTY : inventory.getItem(cardSlot);
                }
                @Override public void set(ItemStack stack) {
                    var inventory = inventory(true);
                    if (inventory != null) inventory.setItem(cardSlot, stack);
                }
                @Override public ItemStack remove(int amount) {
                    var inventory = inventory(true);
                    return inventory == null ? ItemStack.EMPTY : inventory.removeItem(cardSlot, amount);
                }
                @Override public void setChanged() {
                    var inventory = inventory(true);
                    if (inventory != null) inventory.setChanged();
                }
                @Override public int getMaxStackSize() { return 1; }
                @Override public boolean mayPickup(Player player) { return inventory(true) != null; }
                @Override public boolean mayPlace(ItemStack stack) {
                    if (cn.blockforge.zhizi.item.DispatchCardItem.id(stack) == null || inventory(true) == null) return false;
                    return service == null || service.acceptsStoredCard(stack);
                }
            });
        }
    }
    private void addUpgradeSlots() {
        var mirror = new net.minecraft.world.SimpleContainer(3);
        for (int index = 0; index < 3; index++) {
            int number = index;
            addSlot(new net.minecraft.world.inventory.Slot(mirror, number, CARD_AREA_X + index * 18, 163) {
                private net.minecraft.world.Container backing() {
                    if (service == null) return mirror;
                    var dispatcher = service.cardDispatcher(true);
                    return dispatcher == null ? null : dispatcher.breakUpgrades(owner.getUUID(), upgradeCell);
                }
                @Override public ItemStack getItem() {
                    var backing = backing();
                    return backing == null ? ItemStack.EMPTY : backing.getItem(number);
                }
                @Override public void set(ItemStack item) {
                    var backing = backing();
                    if (backing != null) backing.setItem(number, item);
                }
                @Override public ItemStack remove(int count) {
                    var backing = backing();
                    return backing == null ? ItemStack.EMPTY : backing.removeItem(number, count);
                }
                @Override public void setChanged() {
                    var backing = backing();
                    if (backing != null) backing.setChanged();
                }
                @Override public boolean mayPickup(Player player) { return backing() != null; }
                @Override public boolean mayPlace(ItemStack stack) {
                    return backing() != null && stack.getItem() instanceof cn.blockforge.zhizi.item.BreakUpgradeItem;
                }
                @Override public boolean isActive() { return service == null ? showClientUpgrades : backing() != null; }
                @Override public int getMaxStackSize() { return 1; }
            });
        }
    }

    public int firstUpgradeSlot() { return firstStorageSlot() + STORAGE_SIZE; }
    public int labelGunSlot() { return firstUpgradeSlot() + 3; }

    public ItemStack labelGun() { return labelGun.getItem(0); }

    private void addLabelGunSlot() {
        addSlot(new net.minecraft.world.inventory.Slot(labelGun, 0, LABEL_GUN_X, LABEL_GUN_Y) {
            @Override public boolean isActive() { return cn.blockforge.zhizi.compat.sfm.SfmLabels.labelGunAvailable(); }
            @Override public int getMaxStackSize() { return 1; }
            @Override public boolean mayPlace(ItemStack stack) {
                return cn.blockforge.zhizi.compat.sfm.SfmLabels.isGun(stack)
                    && (service == null || service.cardDispatcher(true) != null);
            }
        });
    }

    private boolean showClientUpgrades;
    public void showClientUpgrades(boolean show) { showClientUpgrades = show; }

    private net.minecraft.world.inventory.Slot programmingSlot(int programmingIndex, int x) {
        return new net.minecraft.world.inventory.Slot(programmerSlots, programmingIndex, x, PROGRAM_SLOT_Y) {
            @Override public int getMaxStackSize() { return 1; }
            @Override public boolean mayPlace(ItemStack stack) {
                if (programmingIndex == 0) return cn.blockforge.zhizi.item.DispatchCardItem.canEncode(stack);
                return cn.blockforge.zhizi.item.DispatchCardItem.id(stack) != null;
            }
        };
    }
    public WorldManagementService serverService(){return service;}
    public ManagementOpenData openData(){return wire;}
    public ManagementSnapshot request(ServerPlayer player,ManagementRequest request){
        if(service==null || owner!=player || player.containerMenu!=this)return null;
        return service.handle(request);
    }
    /** Network entry: charge/admit now and execute against fresh normal-BE proofs at level Post. */
    public boolean submit(ServerPlayer player,ManagementRequest request){return submit(player,request,null);}
    public boolean submit(ServerPlayer player,ManagementRequest request,java.util.function.Consumer<ManagementSnapshot> observer){
        return service!=null && owner==player && player.containerMenu==this && ManagementRequests.submit(player,this,request,observer);
    }
    @Override public ItemStack quickMoveStack(Player player,int index){
        if(owner!=player || !stillValid(player) || index<0 || index>=slots.size())return ItemStack.EMPTY;
        var slot=slots.get(index);if(!slot.hasItem() || !slot.mayPickup(player))return ItemStack.EMPTY;
        var stack=slot.getItem();var original=stack.copy();
        if (index >= FIRST_CARD) {
            if (!moveItemStackTo(stack, 0, FIRST_CARD, true)) return ItemStack.EMPTY;
        } else {
            int start = firstStorageSlot();
            if (wire.programmer()) {
                if (cn.blockforge.zhizi.item.DispatchCardItem.canEncode(stack)) start = FIRST_CARD;
                else if (cn.blockforge.zhizi.item.DispatchCardItem.id(stack) != null) start = FIRST_CARD + 1;
            }
            if (!wire.programmer() && stack.getItem() instanceof cn.blockforge.zhizi.item.BreakUpgradeItem)
                start = firstUpgradeSlot();
            if (!wire.programmer() && cn.blockforge.zhizi.compat.sfm.SfmLabels.isGun(stack))
                start = labelGunSlot();
            int end = wire.programmer() && start < firstStorageSlot() ? start + 1
                : Math.min(start == firstStorageSlot() ? start + STORAGE_SIZE : slots.size(), slots.size());
            if (!moveItemStackTo(stack, start, end, false)
                && !moveItemStackTo(stack,index<27?27:0,index<27?36:27,false)) return ItemStack.EMPTY;
        }
        if(stack.isEmpty())slot.set(ItemStack.EMPTY);else slot.setChanged();
        if(stack.getCount()==original.getCount())return ItemStack.EMPTY;
        slot.onTake(player,stack);return original;
    }
    @Override public boolean stillValid(Player player){return owner==player && (service==null?player.level().isClientSide():service.stillValid());}
    @Override public void broadcastChanges(){
        if (service != null && !labelGun().isEmpty()) {
            var dispatcher = service.cardDispatcher(true);
            if (dispatcher != null) cn.blockforge.zhizi.compat.sfm.SfmLabels.exportNames(labelGun(), dispatcher.sfmLabels());
        }
        super.broadcastChanges();if(service==null || !(owner instanceof ServerPlayer player) || player.containerMenu!=this)return;
        if(!service.stillValid()){player.closeContainer();return;}
        if(!initial){var session=service.session();initial=submit(player,new ManagementRequest(containerId,session.sessionId(),0,
            session.selectedDispatcherId().orElse(null),session.selectedDispatcherId().isPresent()?ManagementRequest.Operation.DEVICES:ManagementRequest.Operation.DISCOVER,
            new ManagementService.Revisions(0,0,0),0,32,"",null,new JsonObject()));}
    }
    @Override public void removed(Player player){
        if(service!=null){service.close();if(player instanceof ServerPlayer server)ManagementRequests.cancel(server,this);}
        super.removed(player);
        if (service != null && wire.programmer()) clearContainer(player, programmerSlots);
        if (service != null && !labelGun().isEmpty()) clearContainer(player, labelGun);
    }
}
