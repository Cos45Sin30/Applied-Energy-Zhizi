package cn.blockforge.zhizi.computer.payload;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;

/** History stores only a bounded public type identity; decoding grants no owned data or authority. */
public final class PublicKnowledgeIdCodec {
    private PublicKnowledgeIdCodec(){}
    public static final Codec<String> CODEC=Codec.STRING.validate(id->
        id.length()<=240&&!id.contains("..")&&id.matches("[a-z0-9_.-]+:[a-z0-9/._-]+")
            ?DataResult.success(id):DataResult.error(()->"Invalid public knowledge identity"));
}
