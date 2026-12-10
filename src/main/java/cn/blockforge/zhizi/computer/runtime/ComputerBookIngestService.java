package cn.blockforge.zhizi.computer.runtime;

import static cn.blockforge.zhizi.computer.api.ComputerTypes.*;
import static cn.blockforge.zhizi.computer.api.ComputerServices.*;
import cn.blockforge.zhizi.computer.books.*;
import cn.blockforge.zhizi.computer.block.ComputerMachineKind;
import cn.blockforge.zhizi.computer.blockentity.ComputerDeviceBlockEntity;
import cn.blockforge.zhizi.computer.network.NetworkProof;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;

/** One physical book in, the same components out. Called only after normal Post fresh-proof refresh. */
public final class ComputerBookIngestService implements IngestService {
    private final ComputerAuthority a;
    ComputerBookIngestService(ComputerAuthority authority) { a=authority; }
    public static boolean fits(ItemStack input, ItemStack output, int containerMax) {
        return !input.isEmpty() && (output.isEmpty() || ItemStack.isSameItemSameComponents(input,output)
                && output.getCount()<Math.min(containerMax,output.getMaxStackSize()));
    }
    public static String fingerprint(ItemStack input, net.minecraft.core.HolderLookup.Provider registries) {
        try {
            String nbt=cn.blockforge.zhizi.persistence.CompoundTags.saveItem(input.copyWithCount(1), registries).toString();
            if (nbt.length()>256*1024) throw new IllegalArgumentException("book component bound");
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(nbt.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    @Override public Result<DataTypeId> step(Endpoint endpoint, NetworkProof proof, OperationId operation) {
        var code=a.check(proof); if (code!=ResultCode.OK) return Result.refused(code);
        if (!(a.device(proof) instanceof ComputerDeviceBlockEntity be)) return Result.refused(ResultCode.DOMAIN_DENIED);
        if (be==null || be.kind()!=ComputerMachineKind.BOOK_INGESTOR || be.identityBlocked() || !be.registration().equals(endpoint.registration())
                || !GlobalPos.of(be.getLevel().dimension(),be.getBlockPos()).equals(endpoint.position())) return Result.refused(ResultCode.DOMAIN_DENIED);
        if (be.lastIngestOperation().filter(operation.value()::equals).isPresent()) return Result.refused(ResultCode.ALREADY_OWNED);
        var inv=be.physicalInventory(); var input=inv.getItem(0); var output=inv.getItem(1);
        if (input.isEmpty()) return Result.refused(ResultCode.UNSUPPORTED_BOOK);
        var item=BuiltInRegistries.ITEM.getKey(input.getItem());
        var resolved=CatalogBookProvider.resolveKnown(new BookContracts.BookStackSnapshot(item,""),a.definitions().books());
        if (resolved.code()!=ResultCode.OK) return Result.refused(resolved.code());
        var descriptor=resolved.descriptor().orElseThrow(); String hash;
        try { hash=fingerprint(input,be.getLevel().registryAccess()); }
        catch (IllegalArgumentException invalid) { return Result.refused(ResultCode.INVALID_COMMAND); }
        var prior=be.ingestIntent();
        if (prior.isPresent() && (!prior.get().operation().equals(operation.value()) || !prior.get().item().equals(item.toString())
                || !prior.get().fingerprint().equals(hash))) {
            // PREPARED has not moved/recorded anything; a player may withdraw it and supply a different book.
            if (!prior.get().state().equals("PREPARED")) return Result.refused(ResultCode.STALE_REVISION);
            be.ingestIntent(null); return Result.refused(ResultCode.STALE_REVISION);
        }
        if (!fits(input,output,inv.getMaxStackSize())) return Result.refused(ResultCode.RETURN_FULL);
        var type=descriptor.typeId(); boolean owned=a.catalogHas(proof,type);
        Reservation reservation=null;
        if (!owned) {
            var r=a.reserve(proof,type,operation); if (r.value().isEmpty()) return Result.refused(r.code()); reservation=r.value().get();
        }
        var intent=prior.orElse(new ComputerDeviceBlockEntity.IngestIntent(operation.value(),item.toString(),hash,"PREPARED"));
        be.ingestIntent(intent);
        if (!owned) {
            var value=new DataEntry(type,DataCategory.KNOWLEDGE,descriptor.nameKey(),descriptor.motifSource(),Revision.ZERO,
                    descriptor.itemId(),descriptor.itemId().toString(),descriptor.itemId(),proof.owner());
            var result=a.commit(proof,reservation,value,Revision.ZERO);
            if (result.code()!=ResultCode.OK && result.code()!=ResultCode.ALREADY_OWNED) {
                a.releaseReservation(reservation); return Result.refused(result.code());
            }
        }
        be.ingestIntent(intent.state("RECORDED"));
        // No copies are stored in authority/intent. All transfer data comes from the STILL actual input stack.
        if (a.check(proof)!=ResultCode.OK || inv.getItem(0)!=input || !fits(input,inv.getItem(1),inv.getMaxStackSize()))
            return Result.refused(ResultCode.STALE_PROOF);
        be.ingestIntent(intent.state("RETURN_PENDING"));
        var returned=input.copyWithCount(1);
        if (output.isEmpty()) inv.setItem(1,returned);
        else { var merged=output.copy(); merged.grow(1); inv.setItem(1,merged); }
        input.shrink(1); inv.setItem(0,input.isEmpty()?ItemStack.EMPTY:input);
        be.finishIngest(operation.value());
        return new Result<>(owned?ResultCode.ALREADY_OWNED:ResultCode.OK,Optional.of(type),"");
    }
    void due(ComputerDeviceBlockEntity be, NetworkProof proof) {
        if (be.physicalInventory().getItem(0).isEmpty()) return;
        var op=new OperationId(be.ingestIntent().map(ComputerDeviceBlockEntity.IngestIntent::operation).orElseGet(UUID::randomUUID));
        var result=step(new Endpoint(be.registration(),GlobalPos.of(be.getLevel().dimension(),be.getBlockPos())),proof,op);
        be.ingestStatus(result.code());
    }
}
