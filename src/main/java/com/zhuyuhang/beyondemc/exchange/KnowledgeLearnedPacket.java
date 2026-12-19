package com.zhuyuhang.beyondemc.exchange;

import com.zhuyuhang.beyondemc.BeyondEmc;
import com.zhuyuhang.beyondemc.client.ClientKnowledgeCache;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import org.jetbrains.annotations.NotNull;

/** 每个网络每刻合并，按批次发送新增或续传的知识。 */
public record KnowledgeLearnedPacket(int netId, java.util.List<KnowledgeSyncPacket.LearnedEntry> entries)
        implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<KnowledgeLearnedPacket> TYPE =
            new CustomPacketPayload.Type<>(
                    ResourceLocation.fromNamespaceAndPath(BeyondEmc.MOD_ID, "knowledge_learned"));

    public static final StreamCodec<RegistryFriendlyByteBuf, KnowledgeLearnedPacket> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, KnowledgeLearnedPacket::netId,
                    KnowledgeSyncPacket.LearnedEntry.STREAM_CODEC.apply(ByteBufCodecs.list(256)), KnowledgeLearnedPacket::entries,
                    KnowledgeLearnedPacket::new);

    @Override
    public @NotNull Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(KnowledgeLearnedPacket packet, IPayloadContext context) {
        context.enqueueWork(() -> packet.entries().forEach(entry -> ClientKnowledgeCache.add(packet.netId(),entry)));
    }
}
