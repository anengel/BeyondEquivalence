package com.zhuyuhang.beyondemc.network;

import com.zhuyuhang.beyondemc.BeyondEmc;
import com.zhuyuhang.beyondemc.exchange.*;
import com.zhuyuhang.beyondemc.knowledge.NetKnowledgeStore;
import moze_intel.projecte.api.ItemInfo;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record PanelAction(int netId,int action,String item,long amount) implements CustomPacketPayload {
    public static final int CATALOGUE=0, HISTORY=1, PIN=2, KEEP=3, RESERVE=4;
    public static final Type<PanelAction> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(BeyondEmc.MOD_ID,"panel_action"));
    public static final StreamCodec<RegistryFriendlyByteBuf,PanelAction> CODEC=StreamCodec.composite(
            ByteBufCodecs.VAR_INT,PanelAction::netId,ByteBufCodecs.VAR_INT,PanelAction::action,
            ByteBufCodecs.stringUtf8(256),PanelAction::item,ByteBufCodecs.VAR_LONG,PanelAction::amount,PanelAction::new);
    public Type<PanelAction> type(){ return TYPE; }
    public static void handle(PanelAction a, IPayloadContext context) {
        context.enqueueWork(()->{
            if (!(context.player() instanceof ServerPlayer player)) return;
            var net=KnowledgeSyncNotifier.viewing(player);
            if (net==null || net.getId()!=a.netId || !ExchangeService.canAccess(player,net)) return;
            if (a.action==CATALOGUE) { PanelPacket.catalogue(player,net); return; }
            if (a.action==HISTORY) { PanelPacket.settings(player,net,true); return; }
            if (!net.isOwner(player) && !net.isManager(player)) return;
            var data=NetworkData.of(net);
            if (a.action==RESERVE && a.amount>=0) data.setReserve(a.amount);
            else {
                var id=ResourceLocation.tryParse(a.item);
                if (id==null) return;
                var item=BuiltInRegistries.ITEM.get(id);
                if (item==Items.AIR) return;
                if (a.action==PIN && (a.amount==0 || NetKnowledgeStore.knows(net,ItemInfo.fromItem(item)))) {
                    data.pin(id.toString(),a.amount!=0);
                } else if (a.action==KEEP && a.amount>=-1) data.setKeep(id.toString(),a.amount);
                else return;
            }
            data.changed(net);
        });
    }
}
