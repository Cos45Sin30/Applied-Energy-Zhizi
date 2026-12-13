package cn.blockforge.zhizi.transfer;

import cn.blockforge.zhizi.access.ResourcePort;
import java.util.List;
import java.util.UUID;

/** Sole resource-balance authority. A world SavedData owns one RecoveryStore, BEs hold its IDs only. */
public interface RecoveryLedger {
    List<Balance> pending(UUID ledgerId);
    boolean reserve(UUID ledgerId,UUID opId,ResourcePort.Key key,long requested);
    void recordExtracted(UUID ledgerId,TransferReceipt actualReceipt);
    TransferReceipt receipt(UUID ledgerId,UUID opId);
    void update(UUID ledgerId,TransferReceipt receipt);
    void releaseReservation(UUID ledgerId,UUID opId);
    boolean retryDue(UUID ledgerId,UUID opId,long tick);
    void attempted(UUID ledgerId,UUID opId,long tick);
    boolean faulted(UUID ledgerId);
    void fault(UUID ledgerId,String diagnostic);
    void obligation(UUID ledgerId,UUID operation,ResourcePort.Key actualReturnedKey,long amount,String diagnostic);
    boolean enter(UUID ledgerId);
    void leave(UUID ledgerId);
    record Balance(UUID opId,ResourcePort.Key key,long amount,UUID originalSource,String reason,int retryDelayTicks) { }
    int ITEM_SLOTS=9,FLUID_PARTITIONS=4,MB_PER_PARTITION=4000;
    /** Chemical units are native Mek amounts; never share the fluid mB partitions. */
    int CHEMICAL_PARTITIONS=4,UNITS_PER_CHEMICAL_PARTITION=4000;
    long FE_CAPACITY=100000L;
    long MAGIC_CAPACITY=1_000_000L;
}
