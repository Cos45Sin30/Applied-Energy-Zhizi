package cn.blockforge.zhizi.transfer;

import cn.blockforge.zhizi.access.ResourcePort;
import java.util.*;

/** Pure validated core used directly by RecoverySavedData, not a second balance model. */
public final class RecoveryStore implements RecoveryLedger {
    public static final int SCHEMA=1,MAX_LEDGERS=16384,MAX_OPERATIONS=512,HISTORY=256;
    public record Reservation(ResourcePort.Key key,long amount) { }
    public record Operation(TransferReceipt receipt,int delay,long nextAttempt) { }
    /** Faulted, non-spendable physical returns/uncertainties, retained for explicit reconciliation. */
    public record Obligation(UUID operation,ResourcePort.Key key,long amount,String diagnostic) { }
    public record LedgerState(UUID id,UUID dispatcher,UUID instance,UUID owner,boolean sealed,UUID nonce,String fault,
        Map<UUID,Reservation> reservations,List<Operation> operations,UUID powerLedgerId,List<Obligation> obligations) {
        public LedgerState { reservations=Map.copyOf(reservations);operations=List.copyOf(operations);obligations=List.copyOf(obligations); }
    }
    public record State(int schema,List<LedgerState> ledgers) { public State { ledgers=List.copyOf(ledgers); } }
    private static final class Entry {
        UUID dispatcher,instance,owner,nonce,powerLedgerId;boolean sealed,busy;String fault="";
        final LinkedHashMap<UUID,Reservation> reservations=new LinkedHashMap<>();
        final LinkedHashMap<UUID,Operation> operations=new LinkedHashMap<>();
        final List<Obligation> obligations=new ArrayList<>();
    }
    private final Map<UUID,Entry> entries=new LinkedHashMap<>();
    private Runnable changed=()->{};
    public RecoveryStore() { }
    public void onChange(Runnable callback) { changed=Objects.requireNonNull(callback); }
    public UUID create(UUID dispatcher,UUID instance,UUID owner) {
        Objects.requireNonNull(dispatcher);Objects.requireNonNull(instance);
        if(entries.size()>=MAX_LEDGERS)throw new IllegalStateException("LEDGER_LIMIT");
        UUID id=UUID.randomUUID();var e=new Entry();e.dispatcher=dispatcher;e.instance=instance;e.owner=owner;entries.put(id,e);dirty();return id;
    }
    public boolean matches(UUID id,UUID dispatcher,UUID instance) {var e=entries.get(id);return e!=null&&!e.sealed&&e.dispatcher.equals(dispatcher)&&e.instance.equals(instance);}
    public void attachPower(UUID id,UUID power) {entry(id).powerLedgerId=power;dirty();}
    public UUID powerLedger(UUID id) {return entry(id).powerLedgerId;}
    /** Metadata only. Recovery records must never obtain another spendable balance copy. */
    public record Binding(UUID dispatcher,UUID instance,UUID owner,UUID powerLedgerId,boolean sealed,UUID nonce,boolean busy) { }
    public Binding binding(UUID id) {
        var e=entries.get(id);return e==null?null:new Binding(e.dispatcher,e.instance,e.owner,e.powerLedgerId,e.sealed,e.nonce,e.busy);
    }
    /** Pure preflight; fault and original proofs intentionally survive authorized reassignment. */
    public boolean canClaim(UUID id,UUID nonce,UUID owner) {
        var e=entries.get(id);return e!=null&&!e.busy&&e.sealed&&nonce!=null&&nonce.equals(e.nonce)&&owner!=null&&owner.equals(e.owner);
    }
    public boolean canSeal(UUID id,UUID dispatcher,UUID instance,UUID owner) {
        var e=entries.get(id);return e!=null&&e.dispatcher.equals(dispatcher)&&e.instance.equals(instance)&&owner!=null&&owner.equals(e.owner);
    }
    /** A new host may already have allocated an unused ledger. Never overwrite any history or fault. */
    public boolean emptyForHost(UUID id,UUID dispatcher,UUID instance,UUID owner) {
        var e=entries.get(id);return e!=null&&!e.busy&&!e.sealed&&e.dispatcher.equals(dispatcher)&&e.instance.equals(instance)
            &&owner!=null&&owner.equals(e.owner)&&e.fault.isEmpty()&&e.reservations.isEmpty()&&e.operations.isEmpty()&&e.obligations.isEmpty();
    }
    private Entry entry(UUID id) {var e=entries.get(id);if(e==null)throw new IllegalArgumentException("UNKNOWN_LEDGER");return e;}
    private void dirty() {changed.run();}
    @Override public boolean enter(UUID id) {var e=entries.get(id);if(e==null||e.busy||e.sealed)return false;e.busy=true;return true;}
    @Override public void leave(UUID id) {entry(id).busy=false;}
    @Override public boolean faulted(UUID id) {var e=entries.get(id);return e==null||!e.fault.isEmpty();}
    @Override public void fault(UUID id,String diagnostic) {var e=entry(id);e.fault=diagnostic.length()>256?diagnostic.substring(0,256):diagnostic;dirty();}
    @Override public void obligation(UUID id,UUID op,ResourcePort.Key key,long amount,String diagnostic) {
        var e=entry(id);if(e.obligations.size()>=16)throw new IllegalStateException("OBLIGATION_LIMIT");
        if(amount<=0||key==null)throw new IllegalArgumentException("INVALID_OBLIGATION");
        e.obligations.add(new Obligation(op,key,amount,diagnostic));fault(id,"UNEXPECTED_RETURN_QUARANTINED");
    }
    public List<Obligation> obligations(UUID id){return List.copyOf(entry(id).obligations);}
    @Override public List<Balance> pending(UUID id) {
        var e=entry(id);var result=new ArrayList<Balance>();
        for(var op:e.operations.values()) {var r=op.receipt();if(r.pending()>0)result.add(new Balance(r.opId(),r.key(),r.pending(),r.sourceEndpoint(),r.errorCode(),op.delay()));}
        return List.copyOf(result);
    }
    @Override public boolean reserve(UUID id,UUID op,ResourcePort.Key key,long requested) {
        var e=entries.get(id);
        if(e==null||e.sealed||!e.fault.isEmpty()||requested<=0||key==null||e.operations.containsKey(op)||e.reservations.containsKey(op)
            ||e.reservations.size()+e.operations.size()>=MAX_OPERATIONS)return false;
        var quantities=quantities(e);try {quantities.merge(key,requested,Math::addExact);}catch(ArithmeticException ex){return false;}
        if(!fits(quantities))return false;e.reservations.put(op,new Reservation(key,requested));dirty();return true;
    }
    private static Map<ResourcePort.Key,Long> quantities(Entry e) {
        var q=new HashMap<ResourcePort.Key,Long>();
        for(var r:e.reservations.values())q.merge(r.key(),r.amount(),Math::addExact);
        for(var op:e.operations.values())if(op.receipt().pending()>0)q.merge(op.receipt().key(),op.receipt().pending(),Math::addExact);
        return q;
    }
    private static boolean fits(Map<ResourcePort.Key,Long> quantities) {
        long slots=0,tanks=0,chemicals=0,fe=0,source=0,mana=0;
        try {for(var row:quantities.entrySet()) {
            long n=row.getValue();if(n<0)return false;if(n==0)continue;
            switch(row.getKey().kind()) {
                case ITEM -> {int max=row.getKey().maxStackSize();if(max<1||max>99)return false;slots=Math.addExact(slots,1+(n-1)/max);}
                case FLUID -> tanks=Math.addExact(tanks,1+(n-1)/MB_PER_PARTITION);
                case CHEMICAL -> chemicals=Math.addExact(chemicals,1+(n-1)/UNITS_PER_CHEMICAL_PARTITION);
                case FE -> fe=Math.addExact(fe,n);
                case SOURCE -> source=Math.addExact(source,n);
                case MANA -> mana=Math.addExact(mana,n);
                default -> {return false;}
            }
        }}catch(ArithmeticException ex){return false;}
        return slots<=ITEM_SLOTS&&tanks<=FLUID_PARTITIONS&&chemicals<=CHEMICAL_PARTITIONS&&fe<=FE_CAPACITY&&source<=MAGIC_CAPACITY&&mana<=MAGIC_CAPACITY;
    }
    private static void valid(TransferReceipt r) {
        Objects.requireNonNull(r);Objects.requireNonNull(r.opId());Objects.requireNonNull(r.key());
        if(r.requested()<0||r.extracted()<0||r.delivered()<0||r.returned()<0||r.pending()<0
            ||Math.addExact(Math.addExact(r.delivered(),r.returned()),r.pending())!=r.extracted())throw new IllegalArgumentException("INVALID_RECEIPT");
    }
    @Override public void recordExtracted(UUID id,TransferReceipt receipt) {
        valid(receipt);var e=entry(id);
        if(e.operations.containsKey(receipt.opId()))throw new IllegalArgumentException("DUPLICATE_OPERATION");
        var reservation=e.reservations.remove(receipt.opId());
        if(reservation==null)throw new IllegalArgumentException("MISSING_RESERVATION");
        e.operations.put(receipt.opId(),new Operation(receipt,1,receipt.gameTime()==Long.MAX_VALUE?Long.MAX_VALUE:receipt.gameTime()+1));
        // Unexpected keys/counts remain bounded operation obligations, even if a malicious provider exceeds physical capacity.
        if(!reservation.key().equals(receipt.key())||receipt.extracted()>reservation.amount()||!fits(quantities(e)))e.fault="PROVIDER_VIOLATION";
        trim(e);dirty();
    }
    @Override public TransferReceipt receipt(UUID id,UUID op) {var value=entry(id).operations.get(op);return value==null?null:value.receipt();}
    @Override public void update(UUID id,TransferReceipt r) {
        valid(r);var e=entry(id);var old=e.operations.get(r.opId());if(old==null)throw new IllegalArgumentException("UNKNOWN_OPERATION");
        var previous=old.receipt();
        if(!previous.key().equals(r.key())||r.extracted()!=previous.extracted()||r.delivered()<previous.delivered()||r.returned()<previous.returned())throw new IllegalArgumentException("NON_MONOTONIC_RECEIPT");
        e.operations.put(r.opId(),new Operation(r,old.delay(),old.nextAttempt()));trim(e);dirty();
    }
    private static void trim(Entry e) {
        int completed=0;for(var op:e.operations.values())if(op.receipt().pending()==0)completed++;
        var iterator=e.operations.entrySet().iterator();while(completed>HISTORY&&iterator.hasNext())if(iterator.next().getValue().receipt().pending()==0){iterator.remove();completed--;}
    }
    @Override public void releaseReservation(UUID id,UUID op) {if(entry(id).reservations.remove(op)!=null)dirty();}
    @Override public boolean retryDue(UUID id,UUID op,long tick) {var o=entry(id).operations.get(op);return o!=null&&o.receipt().pending()>0&&tick>=o.nextAttempt();}
    @Override public void attempted(UUID id,UUID op,long tick) {
        var e=entry(id);var o=e.operations.get(op);if(o==null)return;
        int delay=Math.min(200,Math.max(1,o.delay()*2));long next=tick>Long.MAX_VALUE-delay?Long.MAX_VALUE:tick+delay;
        e.operations.put(op,new Operation(o.receipt(),delay,next));dirty();
    }
    public UUID seal(UUID id,UUID dispatcher,UUID instance) {
        var e=entry(id);if(!e.dispatcher.equals(dispatcher)||!e.instance.equals(instance))throw new IllegalArgumentException("WRONG_LEDGER_BINDING");
        if(!e.sealed){e.sealed=true;e.nonce=UUID.randomUUID();if(!e.busy)e.reservations.clear();dirty();}return e.nonce;
    }
    public boolean claim(UUID id,UUID nonce,UUID owner,UUID dispatcher,UUID instance) {
        var e=entries.get(id);if(e==null||e.busy||!e.sealed||nonce==null||!nonce.equals(e.nonce)||owner==null||!owner.equals(e.owner))return false;
        e.dispatcher=Objects.requireNonNull(dispatcher);e.instance=Objects.requireNonNull(instance);e.sealed=false;e.nonce=null;dirty();return true;
    }
    public State state() {
        var rows=new ArrayList<LedgerState>();entries.forEach((id,e)->rows.add(new LedgerState(id,e.dispatcher,e.instance,e.owner,e.sealed,e.nonce,e.fault,e.reservations,new ArrayList<>(e.operations.values()),e.powerLedgerId,e.obligations)));
        return new State(SCHEMA,rows);
    }
    public static RecoveryStore restore(State state) {
        if(state.schema()!=SCHEMA||state.ledgers().size()>MAX_LEDGERS)throw new IllegalArgumentException("LEDGER_SCHEMA_OR_LIMIT");
        var store=new RecoveryStore();
        for(var row:state.ledgers()) {
            var e=new Entry();e.dispatcher=Objects.requireNonNull(row.dispatcher());e.instance=Objects.requireNonNull(row.instance());e.owner=row.owner();
            e.sealed=row.sealed();e.nonce=row.nonce();e.fault=Objects.requireNonNull(row.fault());e.powerLedgerId=row.powerLedgerId();
            if(e.fault.length()>256||e.sealed!=(e.nonce!=null)||row.operations().size()+row.reservations().size()>MAX_OPERATIONS)throw new IllegalArgumentException("INVALID_LEDGER_STATE");
            for(var operation:row.operations()) {
                valid(operation.receipt());if(operation.delay()<1||operation.delay()>200||e.operations.putIfAbsent(operation.receipt().opId(),operation)!=null)throw new IllegalArgumentException("INVALID_OPERATION");
            }
            if(row.obligations().size()>16)throw new IllegalArgumentException("OBLIGATION_LIMIT");
            for(var obligation:row.obligations()) {
                if(obligation.operation()==null||obligation.key()==null||obligation.amount()<=0||obligation.diagnostic()==null||obligation.diagnostic().length()>256||e.fault.isEmpty())throw new IllegalArgumentException("INVALID_OBLIGATION");
                e.obligations.add(obligation);
            }
            // Reservations have no extracted resource. A normal reload releases them, never re-extracts an operation.
            for(var reservation:row.reservations().entrySet())if(reservation.getValue().amount()<=0||reservation.getValue().key()==null)throw new IllegalArgumentException("INVALID_RESERVATION");
            if(!fits(quantities(e))&&e.fault.isEmpty())throw new IllegalArgumentException("LEDGER_CAPACITY");
            if(store.entries.putIfAbsent(Objects.requireNonNull(row.id()),e)!=null)throw new IllegalArgumentException("DUPLICATE_LEDGER");
        }
        return store;
    }
}
