package cn.blockforge.zhizi.transfer;

import cn.blockforge.zhizi.access.ResourcePort;
import cn.blockforge.zhizi.logic.Evaluator;
import java.util.Objects;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;

/** One bounded operation, not a program runner. World adapters supply fresh authorization on every callback. */
public final class TypedTransferEngine {
    enum PortResult { UNOBSERVED, ACCEPTED, REJECTED }
    private final RecoveryLedger ledger;private final TargetArbiter arbiter;
    public TypedTransferEngine(RecoveryLedger ledger,TargetArbiter arbiter) {this.ledger=Objects.requireNonNull(ledger);this.arbiter=Objects.requireNonNull(arbiter);}
    private static TransferReceipt empty(TransferReceipt r,String error) {return r.amounts(r.key(),0,0,0,error);}
    private static boolean valid(ResourcePort.Result<?> r,long max) {return r!=null&&r.status()==ResourcePort.Status.KNOWN&&r.actual()>=0&&r.actual()<=max&&r.actualKey()!=null&&(r.actual()==0||r.actualKey().isPresent());}
    private static boolean ordinaryStop(ResourcePort.Result<?> r) {return r!=null&&r.actual()==0&&r.status()!=ResourcePort.Status.KNOWN&&r.status()!=ResourcePort.Status.PROVIDER_VIOLATION;}
    private static String status(ResourcePort.Result<?> r) {return r==null?"PROVIDER_VIOLATION":r.status().name();}
    @SuppressWarnings("unchecked")
    private static ResourcePort<ResourcePort.Key> typed(ResourcePort<?> port) {return (ResourcePort<ResourcePort.Key>)port;}
    public TransferReceipt transferSingle(UUID id,TransferReceipt intent,ResourcePort<?> rawSource,ResourcePort<?> rawTarget,
        TargetArbiter.Target sourceId,TargetArbiter.Target targetId,BooleanSupplier gate,Evaluator.Budget budget) {
        return transferSingle(id, intent, rawSource, rawTarget, sourceId, targetId, gate, budget, null);
    }

    TransferReceipt transferSingle(UUID id,TransferReceipt intent,ResourcePort<?> rawSource,ResourcePort<?> rawTarget,
        TargetArbiter.Target sourceId,TargetArbiter.Target targetId,BooleanSupplier gate,Evaluator.Budget budget,
        BiConsumer<PortResult, PortResult> feedback) {
        var prior=ledger.receipt(id,intent.opId());if(prior!=null)return prior;
        if(!ledger.enter(id))return empty(intent,"BUSY_OR_SEALED");
        var sourceResult = PortResult.UNOBSERVED;
        var targetResult = PortResult.UNOBSERVED;
        boolean extractionStarted=false;
        try {
            if(ledger.faulted(id))return empty(intent,"PROVIDER_VIOLATION");
            if(!ledger.pending(id).isEmpty())return empty(intent,"RECOVERY_PENDING");
            if(intent.requested()<=0)return empty(intent,"INVALID_AMOUNT");
            if(!gate.getAsBoolean())return empty(intent,"BLOCKED");
            var lock=arbiter.acquire(sourceId,targetId);if(lock.isEmpty())return empty(intent,"BUSY_OR_SELF_TRANSFER");
            try(var lease=lock.get()) {
                var source=typed(rawSource);var target=typed(rawTarget);var key=intent.key();
                long capacity=switch(key.kind()){case ITEM->Math.multiplyExact((long)RecoveryLedger.ITEM_SLOTS,key.maxStackSize());case FLUID->(long)RecoveryLedger.FLUID_PARTITIONS*RecoveryLedger.MB_PER_PARTITION;case FE->RecoveryLedger.FE_CAPACITY;case SOURCE,MANA->RecoveryLedger.MAGIC_CAPACITY;case CHEMICAL->(long)RecoveryLedger.CHEMICAL_PARTITIONS*RecoveryLedger.UNITS_PER_CHEMICAL_PARTITION;default->0;};
                if(capacity<=0)return empty(intent,"UNSUPPORTED_RESOURCE");long bounded=Math.min(intent.requested(),capacity);
                var simulated=source.simulateExtract(key,bounded,budget);
                sourceResult = observe(simulated, key, bounded, sourceResult);
                if(!valid(simulated,bounded))return empty(intent,status(simulated).equals("KNOWN")?"PROVIDER_VIOLATION":status(simulated));
                if(simulated.actual()>0&&!key.equals(simulated.actualKey().orElse(null)))return empty(intent,"PROVIDER_VIOLATION");
                long requested=simulated.actual();if(requested==0)return empty(intent,"SOURCE_EMPTY_OR_BLOCKED");
                if(!gate.getAsBoolean())return empty(intent,"BLOCKED");
                var insert=target.simulateInsert(key,requested,budget);
                targetResult = observe(insert, key, requested, targetResult);
                if(!valid(insert,requested))return empty(intent,status(insert).equals("KNOWN")?"PROVIDER_VIOLATION":status(insert));
                if(insert.actual()>0&&!key.equals(insert.actualKey().orElse(null)))return empty(intent,"PROVIDER_VIOLATION");
                requested=Math.min(requested,insert.actual());if(requested==0)return empty(intent,"TARGET_BLOCKED");
                int insertCalls = target.preparedInsertCalls();
                if (!budget.hasCapabilityCalls(insertCalls + 1)) return empty(intent,"BUDGET_EXHAUSTED");
                if(!ledger.reserve(id,intent.opId(),key,requested))return empty(intent,"BUFFER_FULL");
                if(!gate.getAsBoolean()){ledger.releaseReservation(id,intent.opId());return empty(intent,"BLOCKED");}
                // Keep the simulated destination's write budget available while the source revalidates.
                var extractionBudget = new Evaluator.Budget() {
                    public boolean consumeStep() { return budget.consumeStep(); }
                    public boolean consumeScannedSlot() { return budget.consumeScannedSlot(); }
                    public boolean consumeCapability() {
                        return hasCapabilityCalls(1) && budget.consumeCapability();
                    }
                    public boolean hasCapabilityCalls(int count) {
                        return budget.hasCapabilityCalls(insertCalls + count);
                    }
                };
                extractionStarted=true;var actual=source.extract(key,requested,extractionBudget);
                sourceResult = observe(actual, key, requested, sourceResult);
                if(actual==null||actual.actual()<0||actual.actualKey()==null||(actual.actual()>0&&actual.actualKey().isEmpty())) {
                    var unknown=empty(intent,"EXTRACTION_RECEIPT_UNKNOWN");ledger.recordExtracted(id,unknown);ledger.fault(id,"EXTRACTION_RECEIPT_UNKNOWN");return unknown;
                }
                if(actual.status()!=ResourcePort.Status.KNOWN&&actual.actual()==0) {ledger.releaseReservation(id,intent.opId());return empty(intent,status(actual));}
                var actualKey=actual.actualKey().orElse(key);
                var receipt=intent.amounts(actualKey,actual.actual(),0,0,"RECOVERY_PENDING");
                // First authoritative record, before any other external callback, including a second gate query.
                ledger.recordExtracted(id,receipt);
                if(actual.actual()>requested||!actualKey.equals(key)||actual.status()!=ResourcePort.Status.KNOWN) {
                    ledger.fault(id,"EXTRACTION_RECEIPT_INVALID");receipt=receipt.amounts(actualKey,actual.actual(),0,0,"PROVIDER_VIOLATION");ledger.update(id,receipt);return receipt;
                }
                if(actual.actual()==0){receipt=receipt.amounts(key,0,0,0,"SOURCE_EMPTY_OR_BLOCKED");ledger.update(id,receipt);return receipt;}
                if(gate.getAsBoolean()) {
                    var accepted=target.insert(actualKey,receipt.pending(),budget);
                    targetResult = observe(accepted, actualKey, receipt.pending(), targetResult);
                    if(ordinaryStop(accepted)) {
                        receipt=receipt.amounts(actualKey,receipt.extracted(),0,0,status(accepted));
                        ledger.update(id,receipt);
                        return refund(id,receipt,source,gate,budget);
                    }
                    if(!valid(accepted,receipt.pending())||(accepted.actual()>0&&!actualKey.equals(accepted.actualKey().orElse(null)))) {
                        noteReturn(id,receipt.opId(),accepted);ledger.fault(id,"INSERTION_RECEIPT_INVALID:"+(accepted==null?"null":accepted.actual()));receipt=receipt.amounts(actualKey,receipt.extracted(),0,0,"PROVIDER_VIOLATION");ledger.update(id,receipt);return receipt;
                    }
                    receipt=receipt.amounts(actualKey,receipt.extracted(),accepted.actual(),0,
                        accepted.actual()==receipt.extracted()?"":"RECOVERY_PENDING");ledger.update(id,receipt);
                    if (accepted.actual() == 0) {
                        var refunded = refund(id,receipt,source,gate,budget);
                        if (refunded.pending() == 0 && refunded.errorCode().isEmpty()) {
                            refunded = refunded.amounts(actualKey,refunded.extracted(),0,refunded.returned(),"TARGET_BLOCKED");
                            ledger.update(id,refunded);
                        }
                        return refunded;
                    }
                }
                return refund(id,receipt,source,gate,budget);
            }
        } catch(RuntimeException ex) {
            ledger.fault(id,"PROVIDER_EXCEPTION:"+ex.getClass().getSimpleName());
            var r=ledger.receipt(id,intent.opId());
            if(r!=null){r=r.amounts(r.key(),r.extracted(),r.delivered(),r.returned(),"PROVIDER_EXCEPTION_UNCERTAIN");ledger.update(id,r);return r;}
            if(extractionStarted) {var uncertain=empty(intent,"PROVIDER_EXCEPTION_UNCERTAIN");ledger.recordExtracted(id,uncertain);return uncertain;}
            ledger.releaseReservation(id,intent.opId());return empty(intent,"PROVIDER_EXCEPTION_UNCERTAIN");
        } finally {
            ledger.leave(id);
            if (feedback != null) feedback.accept(sourceResult, targetResult);
        }
    }

    static boolean cannotAccess(ResourcePort.Status status) {
        return status == ResourcePort.Status.UNSUPPORTED || status == ResourcePort.Status.UNAVAILABLE;
    }

    private static PortResult observe(ResourcePort.Result<?> result, ResourcePort.Key key, long offered, PortResult prior) {
        if (valid(result, offered)) {
            if (result.actual() == 0) return PortResult.REJECTED;
            if (key.equals(result.actualKey().orElse(null))) return PortResult.ACCEPTED;
        } else if (result != null && result.actual() == 0 && cannotAccess(result.status())) {
            return PortResult.REJECTED;
        }
        return prior;
    }
    private void noteReturn(UUID id,UUID op,ResourcePort.Result<?> result) {
        if(result!=null&&result.unexpectedReturn()!=null&&result.unexpectedReturn().isPresent()) {
            var returned=result.unexpectedReturn().orElseThrow();ledger.obligation(id,op,returned.key(),returned.amount(),"UNEXPECTED_NATIVE_RETURN");
        }
    }
    private TransferReceipt refund(UUID id,TransferReceipt r,ResourcePort<ResourcePort.Key> source,BooleanSupplier gate,Evaluator.Budget budget) {
        if(r.pending()==0||!gate.getAsBoolean())return r;
        var accepted=source.insert(r.key(),r.pending(),budget);
        if(ordinaryStop(accepted))return r;
        if(!valid(accepted,r.pending())||(accepted.actual()>0&&!r.key().equals(accepted.actualKey().orElse(null)))) {
            noteReturn(id,r.opId(),accepted);ledger.fault(id,"REFUND_RECEIPT_INVALID:"+(accepted==null?"null":accepted.actual()));r=r.amounts(r.key(),r.extracted(),r.delivered(),r.returned(),"PROVIDER_VIOLATION");
        } else {
            String outcome = r.errorCode();
            if (accepted.actual() == r.pending() && outcome.equals("RECOVERY_PENDING")) outcome = "";
            r=r.amounts(r.key(),r.extracted(),r.delivered(),Math.addExact(r.returned(),accepted.actual()),outcome);
        }
        ledger.update(id,r);return r;
    }
    public TransferReceipt retryPending(UUID id,UUID op,ResourcePort<?> source,BooleanSupplier gate,long tick,Evaluator.Budget budget) {
        var r=ledger.receipt(id,op);if(r==null)throw new IllegalArgumentException("UNKNOWN_OPERATION");
        if(!ledger.enter(id))return r;
        try {
            if(ledger.faulted(id)||!ledger.retryDue(id,op,tick)||!gate.getAsBoolean())return r;
            var p=r.proof();var sourceId=p==null?new TargetArbiter.Target("recovery:"+r.sourceEndpoint(),0,0,0,r.key().kind()):new TargetArbiter.Target(p.dimension(),p.sourceX(),p.sourceY(),p.sourceZ(),r.key().kind());
            var lock=arbiter.acquire(sourceId,new TargetArbiter.Target("operation:"+op,0,0,0,r.key().kind()));if(lock.isEmpty())return r;
            try(var lease=lock.get()){ledger.attempted(id,op,tick);return refund(id,r,typed(source),gate,budget);}
        }catch(RuntimeException ex){ledger.fault(id,"RECOVERY_EXCEPTION:"+ex.getClass().getSimpleName());return r;}
        finally {ledger.leave(id);}
    }
}
