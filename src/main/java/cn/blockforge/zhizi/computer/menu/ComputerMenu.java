package cn.blockforge.zhizi.computer.menu;

import static cn.blockforge.zhizi.computer.api.ComputerTypes.*;
import cn.blockforge.zhizi.computer.block.ComputerMachineKind;
import cn.blockforge.zhizi.computer.blockentity.ComputerDeviceBlockEntity;
import cn.blockforge.zhizi.computer.hardware.HardwareSlotLayout;
import cn.blockforge.zhizi.computer.item.ComputerHardwareItem;
import cn.blockforge.zhizi.computer.payload.ComputerPayloads;
import cn.blockforge.zhizi.computer.runtime.ComputerEndpoint;
import net.minecraft.core.Direction;
import cn.blockforge.zhizi.computer.runtime.ComputerWorldService;
import cn.blockforge.zhizi.registry.ZhiziRegistries;
import com.google.gson.JsonObject;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;

/** Actual hardware/book slots only. Knowledge ghosts never enter the vanilla slot list. */
public final class ComputerMenu extends AbstractContainerMenu {
    public record OpenData(BlockPos position,ComputerMachineKind kind,UUID nonce,UUID registration,UUID instance,Direction partSide) {
        public OpenData(BlockPos position,ComputerMachineKind kind,UUID nonce,UUID registration,UUID instance){this(position,kind,nonce,registration,instance,null);}
        public OpenData { if(partSide!=null&&kind!=ComputerMachineKind.DISPLAY_PANEL)throw new IllegalArgumentException("part kind"); }
        // Current wire always contains an explicit side-present flag, on both BE and Part opens.
        public void write(RegistryFriendlyByteBuf b){b.writeBlockPos(position);b.writeEnum(kind);b.writeUUID(nonce);b.writeUUID(registration);b.writeUUID(instance);b.writeBoolean(partSide!=null);if(partSide!=null)b.writeEnum(partSide);}
        public static OpenData read(RegistryFriendlyByteBuf b){var pos=b.readBlockPos();var kind=b.readEnum(ComputerMachineKind.class);var nonce=b.readUUID();var reg=b.readUUID();var instance=b.readUUID();return new OpenData(pos,kind,nonce,reg,instance,b.readBoolean()?b.readEnum(Direction.class):null);}
    }
    private static final Map<ServerPlayer,ComputerSessionBudget> BUDGETS=new WeakHashMap<>();
    private final Player owner;private final ComputerEndpoint anchor;private final OpenData wire;private final Container physical;
    private final ComputerMenuService service;private boolean closed;private long lastView=-1,pendingRequest=-1;
    public ComputerMenu(int id,Inventory inventory,RegistryFriendlyByteBuf buffer){
        super(ZhiziRegistries.COMPUTER_MENU.get(),id);owner=inventory.player;anchor=null;wire=OpenData.read(buffer);
        physical=new SimpleContainer(wire.kind().physicalSlots());service=new ComputerMenuService(this);addPhysicalSlots();addPlayerSlots(inventory);
    }
    private ComputerMenu(int id,Inventory inventory,ComputerEndpoint anchor,OpenData wire){
        super(ZhiziRegistries.COMPUTER_MENU.get(),id);owner=inventory.player;this.anchor=anchor;this.wire=wire;physical=anchor instanceof ComputerDeviceBlockEntity be?be.physicalInventory():new SimpleContainer(0);service=new ComputerMenuService(this);addPhysicalSlots();addPlayerSlots(inventory);
    }
    public OpenData openData(){return wire;}
    public ComputerEndpoint anchor(){return anchor;}
    private ComputerDeviceBlockEntity physicalAnchor(){return anchor instanceof ComputerDeviceBlockEntity be?be:null;}
    public static boolean canOpen(ServerPlayer p,ComputerEndpoint a){return a!=null&&p.isAlive()&&!p.isRemoved()&&!p.isSpectator()&&p.level()==a.getLevel()
        &&a.actual()&&a.ownerId().filter(p.getUUID()::equals).isPresent()
        &&p.distanceToSqr(a.getBlockPos().getX()+.5,a.getBlockPos().getY()+.5,a.getBlockPos().getZ()+.5)<=64;}
    public static boolean open(ServerPlayer p,ComputerEndpoint a){if(!canOpen(p,a))return false;var wire=new OpenData(a.getBlockPos(),a.machineKind(),UUID.randomUUID(),a.registration(),a.instanceId(),a.partSide());
        return p.openMenu(new SimpleMenuProvider((id,inv,actor)->actor==p&&canOpen(p,a)?new ComputerMenu(id,inv,a,wire):null,Component.translatable("block.zhizi."+a.machineKind().id())),wire::write).isPresent();}
    private boolean book(){return wire.kind()==ComputerMachineKind.BOOK_INGESTOR;}
    private boolean local(){return anchor!=null&&stillValid(owner);}
    private void addPhysicalSlots(){for(int i=0;i<physical.getContainerSize();i++){final int index=i;
        addSlot(new Slot(physical,i,8+(i%3)*18,34+(i/3)*18){
            @Override public int getMaxStackSize(){return book()?super.getMaxStackSize():1;}
            @Override public boolean mayPlace(ItemStack stack){
                if(book())return index==0&&(anchor==null||local());
                if(anchor==null)return stack.getItem() instanceof ComputerHardwareItem h&&HardwareSlotLayout.CASE.get(index)==h.hardwareKind();
                return local()&&physicalAnchor().mayChangeHardware(owner,index,stack);
            }
            @Override public boolean mayPickup(Player p){return p==owner&&(anchor==null||local()&&(book()||physicalAnchor().mayChangeHardware(p,index,ItemStack.EMPTY)));}
            @Override public void set(ItemStack stack){if(!book()&&anchor!=null&&!getItem().isEmpty()&&!ItemStack.isSameItemSameComponents(getItem(),stack)&&!physicalAnchor().prepareHardwareRemoval(index))return;super.set(stack);}
            @Override public ItemStack remove(int count){if(!mayPickup(owner)||!book()&&anchor!=null&&!physicalAnchor().prepareHardwareRemoval(index))return ItemStack.EMPTY;return super.remove(count);}
        });}}
    private void addPlayerSlots(Inventory inv){int inventoryY=wire.kind().exposesCatalog()?252:142,hotbarY=wire.kind().exposesCatalog()?310:200;for(int row=0;row<3;row++)for(int col=0;col<9;col++)addSlot(new Slot(inv,col+row*9+9,8+col*18,inventoryY+row*18));for(int col=0;col<9;col++)addSlot(new Slot(inv,col,8+col*18,hotbarY));}
    /** Admission never means execution. Exactly one final reply is emitted from the Post callback. */
    public void submit(ServerPlayer p,ComputerPayloads.Request request,Consumer<ComputerPayloads.Reply> reply){
        long now=System.nanoTime()/1_000_000L;
        if(session(p,request)&&request.requestId()==pendingRequest&&request.view()==lastView)return;
        if(!session(p,request)||request.view()<=lastView){reply.accept(reply(request,ResultCode.INVALID_SESSION,new JsonObject()));return;}
        var budget=BUDGETS.computeIfAbsent(p,k->new ComputerSessionBudget());
        if(!budget.admit(now,request.requestId(),false)){reply.accept(reply(request,ResultCode.RATE_LIMITED,new JsonObject()));return;}
        JsonObject command;try{command=ComputerWire.decode(request.body());}catch(RuntimeException bad){budget.finish(request.requestId());reply.accept(reply(request,ResultCode.INVALID_COMMAND,new JsonObject()));return;}
        if(ComputerWire.mutation(command)&&!budget.chargeMutation(now)){budget.finish(request.requestId());reply.accept(reply(request,ResultCode.RATE_LIMITED,new JsonObject()));return;}
        pendingRequest=request.requestId();lastView=request.view();long selection=anchor.selectionRevision(),node=anchor.nodeEpoch(),topology=anchor.topologyEpoch();
        var a=ComputerWorldService.authority((ServerLevel)anchor.getLevel());var code=a.queuePost(anchor,new Actor(p.getUUID()),fresh->{
            try{
                if(!session(p,request)||selection!=anchor.selectionRevision()||node!=anchor.nodeEpoch()||topology!=anchor.topologyEpoch()){
                    reply.accept(reply(request,ResultCode.INVALID_SESSION,new JsonObject()));return;}
                if(!ComputerSessionBudget.live(now,System.nanoTime()/1_000_000L)){reply.accept(reply(request,ResultCode.REQUEST_EXPIRED,new JsonObject()));return;}
                var response=service.execute(fresh,new Actor(p.getUUID()),command,request.expectedRevision());
                reply.accept(reply(request,response.code(),response.snapshot()));
            }catch(RuntimeException invalid){reply.accept(reply(request,ResultCode.INVALID_COMMAND,new JsonObject()));}
            finally{budget.finish(request.requestId());}
        });
        if(code!=ResultCode.OK){budget.finish(request.requestId());reply.accept(reply(request,code,new JsonObject()));}
    }
    private boolean capturedAnchor(){return anchor!=null&&wire.registration().equals(anchor.registration())&&wire.instance().equals(anchor.instanceId())&&wire.position().equals(anchor.getBlockPos())&&wire.partSide()==anchor.partSide();}
    private boolean session(ServerPlayer p,ComputerPayloads.Request r){return !closed&&capturedAnchor()&&owner==p&&p.containerMenu==this&&r.containerId()==containerId
        &&wire.nonce().equals(r.nonce())&&canOpen(p,anchor);}
    private ComputerPayloads.Reply reply(ComputerPayloads.Request r,ResultCode code,JsonObject body){return new ComputerPayloads.Reply(containerId,wire.nonce(),wire.registration(),wire.instance(),r.view(),r.requestId(),code,ComputerJson.bytes(body,24576));}
    @Override public ItemStack quickMoveStack(Player player,int index){
        if(anchor==null||!stillValid(player)||index<0||index>=slots.size()||physical.getContainerSize()==0)return ItemStack.EMPTY;
        var slot=slots.get(index);if(!slot.hasItem())return ItemStack.EMPTY;var source=slot.getItem();var original=source.copy();int count=physical.getContainerSize();
        if(book()){
            if(index<count){if(!slot.mayPickup(player)||!moveItemStackTo(source,count,slots.size(),true))return ItemStack.EMPTY;}
            else if(!moveItemStackTo(source,0,1,false))return ItemStack.EMPTY;
            if(source.isEmpty())slot.set(ItemStack.EMPTY);else slot.setChanged();slot.onTake(player,source);
        }else if(wire.kind()==ComputerMachineKind.COMPUTER_CASE){
            if(index<count){if(!slot.mayPickup(player))return ItemStack.EMPTY;int dest=-1;for(int i=count;i<slots.size();i++)if(!slots.get(i).hasItem()&&slots.get(i).mayPlace(source)){dest=i;break;}
                if(dest<0||!physicalAnchor().prepareHardwareRemoval(index))return ItemStack.EMPTY;slots.get(dest).set(source.copy());slot.set(ItemStack.EMPTY);slot.onTake(player,original);
            }else {int dest=-1;for(int i=0;i<count;i++)if(!slots.get(i).hasItem()&&slots.get(i).mayPlace(source)){dest=i;break;}if(dest<0)return ItemStack.EMPTY;slots.get(dest).set(source.split(1));slot.setChanged();if(source.isEmpty())slot.set(ItemStack.EMPTY);}
        }else return ItemStack.EMPTY;
        broadcastChanges();return original;
    }
    @Override public boolean stillValid(Player p){return !closed&&p==owner&&(anchor==null?p.level().isClientSide():p instanceof ServerPlayer s&&capturedAnchor()&&canOpen(s,anchor));}
    @Override public void removed(Player p){closed=true;service.close();if(p instanceof ServerPlayer s){var budget=BUDGETS.get(s);if(budget!=null)budget.finish(pendingRequest);}super.removed(p);}
}
