package com.zhuyuhang.beyondemc.network;

import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.zhuyuhang.beyondemc.BeyondEmc;
import com.zhuyuhang.beyondemc.client.ClientKnowledgeCache;
import moze_intel.projecte.api.ItemInfo;
import moze_intel.projecte.api.proxy.IEMCProxy;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.*;

// 仅下行。图鉴按需发送，按注册名同步，避免依赖本地物品数字编号。
public record PanelPacket(int netId, boolean catalogue, CompoundTag data) implements CustomPacketPayload {
    public static final Type<PanelPacket> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(BeyondEmc.MOD_ID,"panel"));
    public static final StreamCodec<RegistryFriendlyByteBuf,PanelPacket> CODEC=StreamCodec.composite(
            ByteBufCodecs.VAR_INT,PanelPacket::netId,ByteBufCodecs.BOOL,PanelPacket::catalogue,
            ByteBufCodecs.COMPOUND_TAG,PanelPacket::data,PanelPacket::new);
    public Type<PanelPacket> type(){return TYPE;}
    private static List<CompoundTag> pages;
    public static void invalidate() { pages=null; }
    public static void delta(net.minecraft.server.MinecraftServer server, DimensionsNet net,int action,String id,long value) {
        sendDelta(server.getPlayerList().getPlayers(),net,action,id,value,
                (viewer,packet)->PacketDistributor.sendToPlayer(viewer,packet));
    }
    public static void sendDelta(Iterable<ServerPlayer> viewers,DimensionsNet net,int action,String id,long value,
                                 java.util.function.BiConsumer<ServerPlayer,PanelPacket> send) {
        var tag=new CompoundTag();
        tag.putInt("action",action);
        tag.putString("item",id);
        tag.putLong("value",value);
        var packet=new PanelPacket(net.getId(),false,tag);
        for(var viewer:viewers)
            if(com.zhuyuhang.beyondemc.exchange.KnowledgeSyncNotifier.viewing(viewer)==net)
                send.accept(viewer,packet);
    }

    public static void settings(ServerPlayer player,DimensionsNet net,boolean ledger) {
        var tag=NetworkData.of(net).save(ledger);
        tag.putBoolean("manager",net.isOwner(player)||net.isManager(player));
        PacketDistributor.sendToPlayer(player,new PanelPacket(net.getId(),false,tag));
    }
    public static void catalogue(ServerPlayer player, DimensionsNet net) {
        if (!com.zhuyuhang.beyondemc.core.EmcAvailability.isReady()) return;
        if (pages==null) {
            var result=new ArrayList<CompoundTag>();
            var page=new CompoundTag();
            for (var item : BuiltInRegistries.ITEM) {
                if (item==Items.AIR) continue;
                long price;
                try { price=IEMCProxy.INSTANCE.getValue(ItemInfo.fromItem(item)); }
                catch (RuntimeException ignored) { continue; }
                if (price<=0) continue;
                page.putLong(BuiltInRegistries.ITEM.getKey(item).toString(),price);
                if (page.size()==512) { result.add(page); page=new CompoundTag(); }
            }
            result.add(page);
            pages=result;
        }
        for (var page:pages) PacketDistributor.sendToPlayer(player,new PanelPacket(net.getId(),true,page));
    }
    public static void handle(PanelPacket packet,IPayloadContext context) {
        context.enqueueWork(()->packet.apply(ClientKnowledgeCache.get()));
    }
    public void apply(ClientKnowledgeCache.Entry entry) {
        if (entry==null || entry.netId()!=netId) return;
        var tag=data;
        if (tag.contains("action")) {
            entry.settings.update(tag.getInt("action"),tag.getString("item"),tag.getLong("value"));
        } else if (catalogue) {
            for (String id : tag.getAllKeys()) {
                var item=BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
                if (item!=Items.AIR) entry.catalogue.put(ItemInfo.fromItem(item),tag.getLong(id));
            }
        } else {
            entry.settings.read(tag);
            entry.manager=tag.getBoolean("manager");
        }
    }
}
