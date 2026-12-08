package cn.blockforge.zhizi.access;

import cn.blockforge.zhizi.blockentity.*;
import cn.blockforge.zhizi.logic.*;
import cn.blockforge.zhizi.membership.*;
import cn.blockforge.zhizi.management.AccessPolicy;
import cn.blockforge.zhizi.transfer.*;
import java.util.*;
import net.minecraft.server.level.ServerLevel;

/** Exact machine-face world reads. No processing-state inference and no synthetic player for execution. */
public final class WorldRedstoneAccess implements RedstoneAccess {
    private final ServerLevel level;private final DispatcherBlockEntity host;
    private final WorldTransferService transfers;private final WorldClaimService claims;
    private final Set<LogicEndpoint> touched=Collections.newSetFromMap(new IdentityHashMap<>());
    private record InputKey(EndpointRef endpoint,boolean strong) {
        UUID id() {
            return endpoint instanceof EndpointRef.Me me ? me.dispatcherId() : ((EndpointRef.Interface) endpoint).endpointId();
        }
    }
    private record InputSample(long tick,net.minecraft.core.Direction side,TransferService.Context proof,EvalResult<Integer> result) { }
    private final Map<InputKey,InputSample> inputs=new HashMap<>();
    private long sampleRequestTick=Long.MIN_VALUE;
    private final Set<InputKey> requested=new HashSet<>();
    public WorldRedstoneAccess(ServerLevel level,DispatcherBlockEntity host,WorldTransferService transfers){
        this.level=level;this.host=host;this.transfers=transfers;claims=new WorldClaimService(level);
    }
    /** Current context must still equal a fresh capture, including authority and both network epochs. */
    public boolean fresh(TransferService.Context context,Collection<EndpointRef> refs){
        if(!level.getServer().isSameThread() || !host.runtimeGate() || claims.loaded(host.dispatcherId())!=host
            || !host.dispatcherId().equals(context.dispatcherId()) || !host.instanceId().equals(context.dispatcherInstance())
            || context.gameTime()!=level.getGameTime() || context.programRevision()!=host.programs().revision()
            || context.primaryEpoch()!=host.primaryEpoch() || context.secondaryEpoch()!=host.secondaryEpoch()
            || context.policyRevision()!=host.networkGate().policyRevision())return false;
        var data=ZhiziMembershipSavedData.get(level);
        if(!data.writable() || context.membershipRevision()!=data.core().revision(host.dispatcherId())
            || !data.access().allowed(context.actor(),host.instanceId(),AccessPolicy.Permission.EDIT))return false;
        for(var ref:refs){
            if(ref instanceof EndpointRef.Me me){if(!me.dispatcherId().equals(host.dispatcherId()))return false;continue;}
            var id=((EndpointRef.Interface)ref).endpointId();var be=claims.loaded(id);
            if(!(be instanceof LogicEndpoint endpoint)||!endpoint.resourceGate(host).permitsExecution()
                ||!Objects.equals(context.endpointInstances().get(id),endpoint.instanceId())
                ||!Objects.equals(context.endpointModeRevisions().get(id),endpoint.modeRevision())
                ||!Objects.equals(context.endpointPolicyRevisions().get(id),endpoint.resourceGate(host).policyRevision())
                ||!data.access().allowed(context.actor(),endpoint.instanceId(),AccessPolicy.Permission.EDIT)
                ||!level.isLoaded(endpoint.targetPosition()))return false;
            var record=data.core().record(id).orElse(null);
            if(record==null||!host.dispatcherId().equals(record.claim()))return false;
        }
        return true;
    }
    public static boolean isRedstoneRead(Program.Read read){
        return read.type()==ValueType.REDSTONE_LEVEL||read.selector().equals("redstone")
            ||read.selector().equals("redstone.strong")||read.selector().equals("powered")
            ||read.isDispatcherRedstoneInput();
    }
    private static InputKey inputKey(Program.Read read){
        if (read.isDispatcherRedstoneInput()) return new InputKey(read.endpoint(), false);
        if(!(read.endpoint() instanceof EndpointRef.Interface endpoint))return null;
        if(read.selector().equals("redstone.strong")&&read.type()==ValueType.REDSTONE_LEVEL)return new InputKey(endpoint,true);
        if(read.selector().equals("redstone")&&read.type()==ValueType.REDSTONE_LEVEL
            ||read.selector().equals("powered")&&read.type()==ValueType.BOOL)return new InputKey(endpoint,false);
        return null;
    }
    private static boolean sameAuthority(TransferService.Context previous,TransferService.Context current,UUID endpoint){
        return previous.dispatcherId().equals(current.dispatcherId())&&previous.dispatcherInstance().equals(current.dispatcherInstance())
            &&Objects.equals(previous.actor(),current.actor())&&previous.programRevision()==current.programRevision()
            &&previous.membershipRevision()==current.membershipRevision()&&previous.primaryEpoch()==current.primaryEpoch()
            &&previous.secondaryEpoch()==current.secondaryEpoch()&&previous.policyRevision()==current.policyRevision()
            &&Objects.equals(previous.endpointInstances().get(endpoint),current.endpointInstances().get(endpoint))
            &&Objects.equals(previous.endpointModeRevisions().get(endpoint),current.endpointModeRevisions().get(endpoint))
            &&Objects.equals(previous.endpointPolicyRevisions().get(endpoint),current.endpointPolicyRevisions().get(endpoint));
    }
    /** Queue actual queries after all outputs commit. Each query is charged now to this wake's real budget. */
    public void stageInputs(Collection<Program.Read> reads,TransferService.Context context,Evaluator.Budget budget){
        long now=level.getGameTime();
        if(sampleRequestTick!=now){sampleRequestTick=now;requested.clear();}
        var wanted=new LinkedHashSet<InputKey>();for(var read:reads){var key=inputKey(read);if(key!=null)wanted.add(key);}
        inputs.keySet().retainAll(wanted);
        for(var key:wanted){
            if(!requested.add(key))continue;
            if(!budget.consumeCapability())break;
            if(!cn.blockforge.zhizi.runtime.WorldRuntimeQueue.sampleInput(level,()->{
                EvalResult<Integer> result;
                net.minecraft.core.Direction side=null;
                try{
                    side = inputSide(key);
                    result=query(key,side,context);
                }
                catch(RuntimeException ex){result=new EvalResult.Error<>("read.selector","REDSTONE_SAMPLE_ERROR:"+ex.getClass().getSimpleName());}
                inputs.put(key,new InputSample(now,side,context,result));
            }))break;
        }
    }
    private EvalResult<Integer> query(InputKey key,net.minecraft.core.Direction side,TransferService.Context context){
        if (!fresh(context,List.of(key.endpoint()))) return new EvalResult.Unavailable<>("ENDPOINT_NOT_AVAILABLE_OR_BLOCKED");
        int signal;
        if (key.endpoint() instanceof EndpointRef.Me) {
            signal = level.getBestNeighborSignal(host.getBlockPos());
        } else {
            if (side == null) return new EvalResult.Unavailable<>("ENDPOINT_NOT_AVAILABLE_OR_BLOCKED");
            var endpoint = (LogicEndpoint) claims.loaded(key.id());
            // Vanilla queries take the direction from the receiver toward the emitting block.
            signal = key.strong() ? level.getDirectSignal(endpoint.targetPosition(), side.getOpposite())
                : level.getSignal(endpoint.targetPosition(), side.getOpposite());
        }
        if(signal<0||signal>15)return new EvalResult.Error<>("read.selector","INVALID_WORLD_SIGNAL");
        return new EvalResult.Known<>(signal);
    }
    private net.minecraft.core.Direction inputSide(InputKey key) {
        return key.endpoint() instanceof EndpointRef.Interface ref && claims.loaded(ref.endpointId()) instanceof LogicEndpoint endpoint
            ? endpoint.machineFace(ref.face()) : null;
    }

    public EvalResult<?> read(Program.Read read,Evaluator.Snapshot snapshot,TransferService.Context context){
        if (!(read.endpoint() instanceof EndpointRef.Interface) && !read.isDispatcherRedstoneInput())
            return new EvalResult.Unavailable<>("UNSUPPORTED_ME_REDSTONE");
        if(snapshot.gameTime()!=context.gameTime() || snapshot.programRevision()!=context.programRevision()
            || snapshot.membershipRevision()!=context.membershipRevision() || snapshot.primaryEpoch()!=context.primaryEpoch()
            || snapshot.secondaryEpoch()!=context.secondaryEpoch() || snapshot.policyRevision()!=context.policyRevision()
            || !snapshot.endpointInstances().equals(context.endpointInstances()) || !snapshot.endpointModeRevisions().equals(context.endpointModeRevisions())
            || !fresh(context,List.of(read.endpoint())))return new EvalResult.Unavailable<>("ENDPOINT_NOT_AVAILABLE_OR_BLOCKED");
        var key=inputKey(read);if(key==null)return new EvalResult.Error<>("read.selector","UNSUPPORTED_REDSTONE_READ");
        var sample=inputs.get(key);long now=level.getGameTime();
        if(sample==null||now==Long.MIN_VALUE||sample.tick()!=now-1||sample.side()!=inputSide(key)
            ||!sameAuthority(sample.proof(),context,key.id()))
            return new EvalResult.Unavailable<>("REDSTONE_INPUT_SAMPLE_NOT_READY");
        if(sample.result() instanceof EvalResult.Known<Integer> known){
            return read.type()==ValueType.BOOL?new EvalResult.Known<>(known.value()>0):new EvalResult.Known<>((long)known.value());
        }
        return sample.result();
    }
    @Override public EvalResult<Integer> read(UUID endpoint){
        var ref=new EndpointRef.Interface(endpoint);var frame=transfers.frame(host.ownerId().orElse(null),List.of(ref));
        // Diagnostic read only; program evaluation uses the explicitly staged one-step input method above.
        var side=claims.loaded(endpoint) instanceof LogicEndpoint device?device.targetFace():null;
        return query(new InputKey(ref,false),side,frame.context());
    }
    public boolean setLease(UUID endpoint,UUID rule,int signal,long deadline,TransferService.Context context,Evaluator.Budget budget){
        return setLease(new EndpointRef.Interface(endpoint),rule,signal,deadline,context,budget);
    }
    public boolean setLease(EndpointRef.Interface ref,UUID rule,int signal,long deadline,TransferService.Context context,Evaluator.Budget budget){
        if(!budget.consumeCapability()||!fresh(context,List.of(ref)))return false;
        var be=(LogicEndpoint)claims.loaded(ref.endpointId());
        if(!be.setRuntimeLease(host,context,rule,signal,deadline,ref.face()))return false;
        touched.add(be);return true;
    }
    @Override public void setLease(UUID endpoint,UUID rule,int signal,long deadline){
        // No unbudgeted legacy write. Real execution must supply its ready frame and shared budget.
        throw new IllegalStateException("READY_FRAME_AND_BUDGET_REQUIRED");
    }
    @Override public void clearLease(UUID endpoint,String reason){
        if(claims.loaded(endpoint) instanceof LogicEndpoint be){be.clearRuntimeLeases(host);touched.add(be);}
    }
    public void revokeRule(UUID rule){for(var be:List.copyOf(touched))be.revokeRuntimeRule(host,rule);}
    public void clear(){inputs.clear();for(var be:List.copyOf(touched))be.clearRuntimeLeases(host);}
    public void watchdog(){
        for(var be:List.copyOf(touched)){
            if(be.isRemoved()||be.getLevel()!=level||be.runtimeSignalsBelongToAnother(host)){touched.remove(be);continue;}
            be.runtimeSignalWatchdog();
            if(be.runtimeSignalsSettledZero())touched.remove(be);
        }
    }
}
