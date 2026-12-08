package cn.blockforge.zhizi.logic;

import cn.blockforge.zhizi.config.ExecutionLimits;
import java.util.*;
import java.util.function.Predicate;

/** One dispatcher authority. Unknown/corrupt persisted bytes stay intact and cannot execute. */
public final class ProgramRepository {
    private static final int MAX_BYTES=65536;
    private final UUID dispatcher;
    private final Predicate<UUID> authority;
    private final Runnable changed;
    private ProgramCodec codec;
    private byte[] raw=new byte[0];
    private long revision;
    private ProgramValidator.CompiledPlan compiled;
    private List<ProgramValidator.Diagnostic> diagnostics=List.of();
    private String status="NO_PROGRAM";
    public ProgramRepository(UUID dispatcher,ProgramCodec codec,Predicate<UUID> authority,Runnable changed){
        this.dispatcher=Objects.requireNonNull(dispatcher);this.codec=Objects.requireNonNull(codec);
        this.authority=Objects.requireNonNull(authority);this.changed=Objects.requireNonNull(changed);
    }
    public long revision(){return revision;}
    public byte[] raw(){return raw.clone();}
    public boolean enabled(){return compiled!=null&&compiled.source().enabled();}
    public Optional<ProgramValidator.CompiledPlan> compiled(){return Optional.ofNullable(compiled);}
    public List<ProgramValidator.Diagnostic> diagnostics(){return diagnostics;}
    public String status(){return status;}
    public boolean publish(UUID actor,long expectedRevision,Program draft){
        if(actor==null||!authority.test(actor)||expectedRevision!=revision||revision==Long.MAX_VALUE||draft==null)return false;
        if(draft.revision()!=expectedRevision)return false;
        try {
            Program next=new Program(draft.schemaVersion(),draft.programId(),revision+1,draft.enabled(),draft.variables(),draft.rules(),draft.workspace());
            var result=new LogicValidator().validate(next,ProgramValidator.Catalog.standard(dispatcher),ExecutionLimits.DEFAULT);
            if(result.plan().isEmpty())return false;
            byte[] bytes=codec.encode(next);
            if(bytes.length>MAX_BYTES)return false;
            // The codec is a representation boundary as well: never publish bytes with different IR/revision.
            var decoded=codec.decode(bytes);
            if(!(decoded.result() instanceof EvalResult.Known<Program> known)||!next.equals(known.value()))return false;
            raw=bytes.clone();revision=next.revision();compiled=result.plan().orElseThrow();diagnostics=List.of();status=next.enabled()?"READY":"DISABLED";
        }catch(RuntimeException ex){return false;}
        changed.run();return true;
    }
    public void load(byte[] bytes,long authorityRevision){
        raw=Objects.requireNonNull(bytes).clone();revision=authorityRevision;compiled=null;diagnostics=List.of();status="DISABLED_DATA";
        compile();
    }
    /** Registry-aware codec becomes available only on the server; no extra program copy is created. */
    public void useCodec(ProgramCodec codec){this.codec=Objects.requireNonNull(codec);compile();}
    private void compile(){
        compiled=null;diagnostics=List.of();
        if(raw.length==0){status="NO_PROGRAM";return;}
        if(raw.length>MAX_BYTES||revision<0){status="INVALID_PERSISTED_PROGRAM";return;}
        try {
            var decoded=codec.decode(raw);
            if(!(decoded.result() instanceof EvalResult.Known<Program> known)){
                status=decoded.result() instanceof EvalResult.Error<Program> error?error.code():"DISABLED_DATA";return;
            }
            if(known.value().revision()!=revision){status="REVISION_MISMATCH";return;}
            var result=new LogicValidator().validate(known.value(),ProgramValidator.Catalog.standard(dispatcher),ExecutionLimits.DEFAULT);
            if (result.plan().isPresent() && decoded.migrated()) {
                raw = codec.encode(known.value());
                changed.run();
            }
            diagnostics=result.diagnostics();compiled=result.plan().orElse(null);
            status=compiled==null?"INVALID_PROGRAM":compiled.source().enabled()?"READY":"DISABLED";
        }catch(RuntimeException ex){status="PROGRAM_LOAD_ERROR";}
    }
}
