package cn.blockforge.zhizi.computer.menu;

import static cn.blockforge.zhizi.computer.api.ComputerTypes.*;
import cn.blockforge.zhizi.computer.core.TypedDocumentCodec;
import com.google.gson.JsonObject;
import java.util.*;
import net.minecraft.resources.ResourceLocation;

/** Typed public command builders for UI/validation. Hardware installation uses real vanilla slots. */
public final class ComputerCommands {
    private ComputerCommands(){}
    public sealed interface Command permits Refresh,SelectHost,Page,SetRef,ClearRef,SelectRecipe,Recipes,Preview,StartInference,ReadDocument,Save,StartTask,StopTask {}
    public record Refresh() implements Command{}
    public record SelectHost(HostId host,Revision expectedRevision) implements Command{}
    public record Page(CatalogFilter filter,Optional<String> cursor,int limit) implements Command{}
    public record SetRef(int position,DataRef reference,Revision draftRevision) implements Command{}
    public record ClearRef(int position,Revision draftRevision) implements Command{}
    public record SelectRecipe(ResourceLocation recipe,Revision draftRevision) implements Command{}
    public record Recipes(int page) implements Command{}
    public record Preview() implements Command{}
    public record StartInference(Revision draftRevision,OperationId operation) implements Command{}
    public record ReadDocument(DataTypeId type) implements Command{}
    public record Save(EncodingMode mode,TypedDraft draft,Revision expectedRevision,OperationId operation) implements Command{}
    public record StartTask(DataTypeId type,TaskParameters parameters,OperationId operation) implements Command{}
    public record StopTask(TaskId task) implements Command{}
    public static JsonObject encode(Command command){JsonObject o;
        if(command instanceof Refresh)o=ComputerWire.command("refresh");
        else if(command instanceof SelectHost c){o=ComputerWire.command("select_host");o.addProperty("host",c.host().value().toString());o.addProperty("selection",c.expectedRevision().value());}
        else if(command instanceof Page c){if(c.filter().category().isPresent())throw new IllegalArgumentException("CATEGORY_NOT_IN_WIRE");o=ComputerWire.command("page");o.addProperty("search",c.filter().search());o.addProperty("cursor",c.cursor().orElse(""));o.addProperty("limit",c.limit());}
        else if(command instanceof SetRef c){o=ComputerWire.command("set_ref");o.addProperty("position",c.position());o.add("ref",TypedDocumentCodec.ref(c.reference()));o.addProperty("draft",c.draftRevision().value());}
        else if(command instanceof ClearRef c){o=ComputerWire.command("clear_ref");o.addProperty("position",c.position());o.addProperty("draft",c.draftRevision().value());}
        else if(command instanceof SelectRecipe c){o=ComputerWire.command("recipe");o.addProperty("recipe",c.recipe().toString());o.addProperty("draft",c.draftRevision().value());}
        else if(command instanceof Recipes c){o=ComputerWire.command("recipes");o.addProperty("page",c.page());}
        else if(command instanceof Preview)o=ComputerWire.command("preview");
        else if(command instanceof StartInference c){o=ComputerWire.command("start_inference");o.addProperty("draft",c.draftRevision().value());o.addProperty("operation",c.operation().value().toString());}
        else if(command instanceof ReadDocument c){o=ComputerWire.command("read_document");o.addProperty("type",c.type().value().toString());}
        else if(command instanceof Save c){String mode=c.draft() instanceof SoftwareDraft?"SOFTWARE":c.draft() instanceof ScoreDraft?"SCORE":"LOGIC";if(!c.mode().name().equals(mode))throw new IllegalArgumentException("MODE");o=ComputerWire.command("save");o.add("document",TypedDocumentCodec.encode(c.draft()));o.addProperty("entryRevision",c.expectedRevision().value());o.addProperty("operation",c.operation().value().toString());}
        else if(command instanceof StartTask c){if(!c.parameters().values().isEmpty())throw new IllegalArgumentException("TASK_PARAMETERS");o=ComputerWire.command("start_task");o.addProperty("type",c.type().value().toString());o.addProperty("operation",c.operation().value().toString());}
        else if(command instanceof StopTask c){o=ComputerWire.command("stop_task");o.addProperty("task",c.task().value().toString());}
        else throw new IllegalArgumentException("COMMAND");return ComputerWire.decode(ComputerJson.bytes(o,16000));
    }
}
