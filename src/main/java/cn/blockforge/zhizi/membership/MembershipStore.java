package cn.blockforge.zhizi.membership;

import cn.blockforge.zhizi.management.AccessPolicy;
import java.util.*;

/** Server-owned identity/claim model. World services must additionally authenticate actor/menu
 * and current node/instance/connection proof before invoking mutations. No IGrid is persisted. */
public final class MembershipStore implements DeviceRegistry, AccessPolicy {
    public static final int SCHEMA=1, MAX_DEVICES=65536, MAX_ENDPOINTS=256, MAX_ACL=256, MAX_TOTAL_ACL=65536;
    public enum Code { OK, NOT_AUTHORIZED, REVISION_CONFLICT, UNLOADED, UNKNOWN,
        CLAIM_CONFLICT, OWNER_MISMATCH, DUPLICATE_ID, LIMIT_EXCEEDED, REMOVED, INVALID_KIND }
    public record DeviceRecord(UUID instanceId, UUID deviceId, Kind kind, String dimension,
        int x,int y,int z, UUID owner, UUID claim, boolean removed, boolean quarantined, net.minecraft.core.Direction mountSide) {
        public DeviceRecord(UUID instanceId,UUID deviceId,Kind kind,String dimension,int x,int y,int z,UUID owner,UUID claim,boolean removed,boolean quarantined) {
            this(instanceId,deviceId,kind,dimension,x,y,z,owner,claim,removed,quarantined,null);
        }
        public DeviceRecord {
            Objects.requireNonNull(instanceId);Objects.requireNonNull(deviceId);Objects.requireNonNull(kind);
            if(dimension==null || dimension.length()>256 || !dimension.matches("[a-z0-9_.-]+:[a-z0-9/._-]+"))
                throw new IllegalArgumentException("INVALID_DIMENSION");
            if(Math.abs((long)x)>30_000_000L || Math.abs((long)z)>30_000_000L || y < -2048 || y>2047)
                throw new IllegalArgumentException("INVALID_POSITION");
            if(claim!=null && kind!=Kind.LOGIC_INTERFACE)throw new IllegalArgumentException("INVALID_CLAIM_KIND");
        }
        DeviceRecord claimed(UUID next) {return new DeviceRecord(instanceId,deviceId,kind,dimension,x,y,z,owner,next,removed,quarantined,mountSide);}
        DeviceRecord removedCopy() {return new DeviceRecord(instanceId,deviceId,kind,dimension,x,y,z,owner,claim,true,quarantined,mountSide);}
        DeviceRecord quarantinedCopy() {return new DeviceRecord(instanceId,deviceId,kind,dimension,x,y,z,owner,claim,removed,true,mountSide);}
    }
    public record State(int schema,List<DeviceRecord> devices,Map<UUID,Long> revisions,
                        Map<UUID,Map<UUID,Permission>> grants) {
        public State {
            devices=List.copyOf(devices);revisions=Map.copyOf(revisions);
            var copy=new HashMap<UUID,Map<UUID,Permission>>();
            grants.forEach((key,value)->copy.put(key,Map.copyOf(value)));grants=Map.copyOf(copy);
        }
    }
    private record Position(String dimension,int x,int y,int z,net.minecraft.core.Direction mountSide) { }
    private final Map<UUID,DeviceRecord> records=new LinkedHashMap<>();
    private final Map<UUID,UUID> deviceIndex=new HashMap<>();
    private final Map<Position,UUID> positionIndex=new HashMap<>();
    private final Map<UUID,Set<UUID>> byClaim=new HashMap<>();
    private final Map<UUID,Long> revisions=new HashMap<>();
    private final Map<UUID,Map<UUID,Permission>> grants=new HashMap<>();
    private final Map<UUID,LoadState> presence=new HashMap<>();
    private int totalGrants;
    private Runnable changed=()->{};
    public MembershipStore() { }
    public MembershipStore(Runnable changed) {this.changed=Objects.requireNonNull(changed);}
    public void onChange(Runnable changed) {this.changed=Objects.requireNonNull(changed);}
    private static Position position(DeviceRecord d) {return new Position(d.dimension(),d.x(),d.y(),d.z(),d.mountSide());}
    private static boolean sameIdentity(DeviceRecord a,DeviceRecord b) {
        return a.instanceId().equals(b.instanceId()) && a.deviceId().equals(b.deviceId()) && a.kind()==b.kind()
            && position(a).equals(position(b)) && Objects.equals(a.owner(),b.owner());
    }
    public Optional<DeviceRecord> record(UUID deviceId) {
        UUID instance=deviceIndex.get(deviceId);return Optional.ofNullable(instance==null?null:records.get(instance));
    }
    public Optional<DeviceRecord> instance(UUID instanceId) {return Optional.ofNullable(records.get(instanceId));}
    public Code register(DeviceRecord incoming) {
        Objects.requireNonNull(incoming);
        DeviceRecord old=records.get(incoming.instanceId());
        if(old!=null) {
            if(old.removed())return Code.REMOVED;
            if(!sameIdentity(old,incoming)) {quarantine(old.instanceId());return Code.DUPLICATE_ID;}
            if(old.quarantined())return Code.DUPLICATE_ID;
            presence.put(old.instanceId(),LoadState.LOADED);return Code.OK;
        }
        if(incoming.claim()!=null || incoming.removed() || incoming.quarantined())
            throw new IllegalArgumentException("NEW_REGISTRATION_CANNOT_IMPORT_STATE");
        UUID sameDevice=deviceIndex.get(incoming.deviceId());
        UUID samePosition=positionIndex.get(position(incoming));
        if(sameDevice!=null) {quarantine(sameDevice);return Code.DUPLICATE_ID;}
        if(samePosition!=null && !records.get(samePosition).removed()) {
            quarantine(samePosition);return Code.DUPLICATE_ID;
        }
        if(records.size()>=MAX_DEVICES)return Code.LIMIT_EXCEEDED;
        records.put(incoming.instanceId(),incoming);deviceIndex.put(incoming.deviceId(),incoming.instanceId());
        positionIndex.put(position(incoming),incoming.instanceId());presence.put(incoming.instanceId(),LoadState.LOADED);
        if(incoming.kind()==Kind.DISPATCHER)revisions.putIfAbsent(incoming.deviceId(),0L);
        changed.run();return Code.OK;
    }
    private void quarantine(UUID instance) {
        var d=records.get(instance);if(d==null)return;
        if(!d.quarantined()){records.put(instance,d.quarantinedCopy());changed.run();}
        presence.put(instance,LoadState.QUARANTINED);
    }
    public void unloaded(UUID instance) {
        if(records.containsKey(instance))presence.put(instance,LoadState.UNLOADED);
    }
    public void removed(UUID instance) {
        var d=records.get(instance);if(d==null || d.removed())return;
        records.put(instance,d.removedCopy());presence.put(instance,LoadState.UNLOADED);
        positionIndex.remove(position(d),instance);
        if(d.claim()!=null)revisions.put(d.claim(),Math.addExact(revision(d.claim()),1));
        changed.run();
    }
    public long revision(UUID dispatcherId) {return revisions.getOrDefault(dispatcherId,0L);}
    @Override public Optional<Device> find(UUID instanceId) {
        return instance(instanceId).map(d->new Device(d.instanceId(),d.deviceId(),d.kind(),d.dimension(),d.x(),d.y(),d.z(),
            d.owner(),Optional.ofNullable(d.claim()),d.removed(),loadState(d)));
    }
    private LoadState loadState(DeviceRecord d) {
        return d.quarantined()?LoadState.QUARANTINED:presence.getOrDefault(d.instanceId(),LoadState.UNLOADED);
    }
    @Override public List<Device> page(int offset,int limit) {
        if(offset<0 || limit<1 || limit>256)throw new IllegalArgumentException("INVALID_PAGE");
        return records.values().stream().skip(offset).limit(limit).map(d->find(d.instanceId()).orElseThrow()).toList();
    }
    public MembershipSnapshot snapshot(UUID dispatcherId) {
        var rows=new ArrayList<MembershipSnapshot.Endpoint>();
        for(UUID instance:byClaim.getOrDefault(dispatcherId,Set.of())) {
            var d=records.get(instance);if(d==null)continue;
            var state=loadState(d);
            var availability=d.quarantined()?MembershipSnapshot.Availability.CONFLICT:
                state==LoadState.LOADED?MembershipSnapshot.Availability.UNKNOWN:MembershipSnapshot.Availability.OFFLINE;
            String reason=d.removed()?"REMOVED":d.quarantined()?"DUPLICATE_ID":state==LoadState.LOADED?"NETWORK_UNVERIFIED":"UNLOADED";
            rows.add(new MembershipSnapshot.Endpoint(d.deviceId(),d.instanceId(),Optional.of(dispatcherId),availability,reason));
        }
        rows.sort(Comparator.comparing(MembershipSnapshot.Endpoint::endpointId));
        return new MembershipSnapshot(dispatcherId,revision(dispatcherId),rows);
    }
    @Override public boolean allowed(UUID actor,UUID instanceId,Permission permission) {
        var d=records.get(instanceId);
        if(actor==null || permission==null || d==null || d.removed() || d.quarantined())return false;
        if(actor.equals(d.owner()))return true;
        if(permission==Permission.OWNER)return false;
        var granted=grants.getOrDefault(instanceId,Map.of()).get(actor);
        return granted==Permission.EDIT || granted==Permission.VIEW && permission==Permission.VIEW;
    }
    public Code grant(UUID actor,UUID instance,UUID target,Permission permission) {
        if(!allowed(actor,instance,Permission.OWNER))return Code.NOT_AUTHORIZED;
        if(target==null || permission==null || permission==Permission.OWNER)throw new IllegalArgumentException("INVALID_GRANT");
        var acl=grants.get(instance);
        boolean existing=acl!=null && acl.containsKey(target);
        if(!existing && ((acl!=null&&acl.size()>=MAX_ACL) || totalGrants>=MAX_TOTAL_ACL))return Code.LIMIT_EXCEEDED;
        if(acl==null){acl=new HashMap<>();grants.put(instance,acl);}
        var previous=acl.put(target,permission);
        if(!existing)totalGrants++;
        if(previous!=permission)changed.run();return Code.OK;
    }
    public Code revoke(UUID actor,UUID instance,UUID target) {
        if(!allowed(actor,instance,Permission.OWNER))return Code.NOT_AUTHORIZED;
        var acl=grants.get(instance);
        if(acl!=null && acl.remove(target)!=null) {
            totalGrants--;if(acl.isEmpty())grants.remove(instance);changed.run();
        }
        return Code.OK;
    }
    private Code available(DeviceRecord d,Kind kind) {
        if(d==null)return Code.UNKNOWN;
        if(d.quarantined())return Code.DUPLICATE_ID;
        if(d.removed())return Code.REMOVED;
        if(d.kind()!=kind)return Code.INVALID_KIND;
        return loadState(d)==LoadState.LOADED?Code.OK:Code.UNLOADED;
    }
    private Code mutationGate(UUID actor,DeviceRecord dispatcher,DeviceRecord endpoint,long expected) {
        var first=available(dispatcher,Kind.DISPATCHER);if(first!=Code.OK)return first;
        first=available(endpoint,Kind.LOGIC_INTERFACE);if(first!=Code.OK)return first;
        if(!allowed(actor,dispatcher.instanceId(),Permission.EDIT) || !allowed(actor,endpoint.instanceId(),Permission.EDIT))return Code.NOT_AUTHORIZED;
        return revision(dispatcher.deviceId())==expected?Code.OK:Code.REVISION_CONFLICT;
    }
    private long activeCount(UUID dispatcher) {
        return byClaim.getOrDefault(dispatcher,Set.of()).stream().map(records::get).filter(d->d!=null&&!d.removed()).count();
    }
    private void changeClaim(DeviceRecord endpoint,UUID next) {
        if(endpoint.claim()!=null)byClaim.getOrDefault(endpoint.claim(),Set.of()).remove(endpoint.instanceId());
        records.put(endpoint.instanceId(),endpoint.claimed(next));
        if(next!=null)byClaim.computeIfAbsent(next,key->new HashSet<>()).add(endpoint.instanceId());
    }
    /** Trusted server boundary: caller must validate current physical Grid proof in addition to this core gate. */
    public Code bind(UUID actor,UUID dispatcherId,UUID endpointId,long expected) {
        var dispatcher=record(dispatcherId).orElse(null);var endpoint=record(endpointId).orElse(null);
        var gate=mutationGate(actor,dispatcher,endpoint,expected);if(gate!=Code.OK)return gate;
        if(dispatcherId.equals(endpoint.claim()))return Code.OK;
        if(endpoint.claim()!=null)return Code.CLAIM_CONFLICT;
        if(activeCount(dispatcherId)>=MAX_ENDPOINTS)return Code.LIMIT_EXCEEDED;
        long next=Math.addExact(revision(dispatcherId),1);
        changeClaim(endpoint,dispatcherId);revisions.put(dispatcherId,next);changed.run();return Code.OK;
    }

    /** An already removed dispatcher can be replaced at the same location by its owner. */
    public boolean canRecoverClaim(UUID dispatcherId, DeviceRecord endpoint) {
        if (endpoint == null || endpoint.claim() == null || endpoint.removed() || endpoint.quarantined()) return false;
        var old = record(endpoint.claim()).orElse(null);
        var next = record(dispatcherId).orElse(null);
        return old != null && old.removed() && !old.quarantined() && old.kind() == Kind.DISPATCHER
            && next != null && !next.removed() && !next.quarantined() && next.kind() == Kind.DISPATCHER
            && next.owner() != null && next.owner().equals(old.owner()) && next.owner().equals(endpoint.owner())
            && position(old).equals(position(next));
    }

    public Code recoverClaim(UUID actor, UUID dispatcherId, UUID endpointId, long expected) {
        var dispatcher = record(dispatcherId).orElse(null);
        var endpoint = record(endpointId).orElse(null);
        var gate = mutationGate(actor, dispatcher, endpoint, expected);
        if (gate != Code.OK) return gate;
        if (!canRecoverClaim(dispatcherId, endpoint)) return Code.CLAIM_CONFLICT;
        if (activeCount(dispatcherId) >= MAX_ENDPOINTS) return Code.LIMIT_EXCEEDED;
        long nextRevision = Math.addExact(revision(dispatcherId), 1);
        changeClaim(endpoint, dispatcherId);
        revisions.put(dispatcherId, nextRevision);
        changed.run();
        return Code.OK;
    }
    public Code release(UUID actor,UUID dispatcherId,UUID endpointId,long expected) {
        var dispatcher=record(dispatcherId).orElse(null);var endpoint=record(endpointId).orElse(null);
        var gate=mutationGate(actor,dispatcher,endpoint,expected);if(gate!=Code.OK)return gate;
        if(!dispatcherId.equals(endpoint.claim()))return Code.OWNER_MISMATCH;
        long next=Math.addExact(revision(dispatcherId),1);
        changeClaim(endpoint,null);revisions.put(dispatcherId,next);changed.run();return Code.OK;
    }
    public Code transfer(UUID actor,UUID oldDispatcher,UUID newDispatcher,UUID endpointId,long expectedOld,long expectedNew) {
        if(Objects.equals(oldDispatcher,newDispatcher))return Code.CLAIM_CONFLICT;
        var old=record(oldDispatcher).orElse(null);var next=record(newDispatcher).orElse(null);var endpoint=record(endpointId).orElse(null);
        var gate=mutationGate(actor,old,endpoint,expectedOld);if(gate!=Code.OK)return gate;
        gate=mutationGate(actor,next,endpoint,expectedNew);if(gate!=Code.OK)return gate;
        if(!oldDispatcher.equals(endpoint.claim()))return Code.OWNER_MISMATCH;
        if(activeCount(newDispatcher)>=MAX_ENDPOINTS)return Code.LIMIT_EXCEEDED;
        long oldRevision=Math.addExact(revision(oldDispatcher),1),newRevision=Math.addExact(revision(newDispatcher),1);
        changeClaim(endpoint,newDispatcher);revisions.put(oldDispatcher,oldRevision);revisions.put(newDispatcher,newRevision);changed.run();return Code.OK;
    }
    public State state() {
        return new State(SCHEMA,new ArrayList<>(records.values()),revisions,grants);
    }
    public static MembershipStore restore(State state) {
        if(state.schema()!=SCHEMA || state.devices().size()>MAX_DEVICES)throw new IllegalArgumentException("UNSUPPORTED_MEMBERSHIP_STATE");
        var store=new MembershipStore();
        for(var d:state.devices()) {
            if(store.records.putIfAbsent(d.instanceId(),d)!=null || store.deviceIndex.putIfAbsent(d.deviceId(),d.instanceId())!=null)
                throw new IllegalArgumentException("DUPLICATE_SAVED_IDENTITY");
            if(!d.removed() && store.positionIndex.putIfAbsent(position(d),d.instanceId())!=null)
                throw new IllegalArgumentException("DUPLICATE_SAVED_POSITION");
            if(d.claim()!=null)store.byClaim.computeIfAbsent(d.claim(),key->new HashSet<>()).add(d.instanceId());
        }
        state.revisions().forEach((id,rev)->{if(rev<0)throw new IllegalArgumentException("NEGATIVE_REVISION");store.revisions.put(id,rev);});
        if(state.grants().size()>MAX_DEVICES)throw new IllegalArgumentException("ACL_LIMIT");
        state.grants().forEach((instance,acl)->{
            if(!store.records.containsKey(instance)||acl.size()>MAX_ACL||acl.containsValue(Permission.OWNER))throw new IllegalArgumentException("INVALID_ACL");
            store.totalGrants=Math.addExact(store.totalGrants,acl.size());
            if(store.totalGrants>MAX_TOTAL_ACL)throw new IllegalArgumentException("TOTAL_ACL_LIMIT");
            store.grants.put(instance,new HashMap<>(acl));
        });
        return store;
    }
}
