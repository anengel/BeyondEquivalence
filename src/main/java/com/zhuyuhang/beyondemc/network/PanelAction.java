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
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record PanelAction(int netId,int action,String item,long amount) implements CustomPacketPayload {
    public static final int CATALOGUE=0, HISTORY=1, PIN=2, KEEP=3, RESERVE=4, PERMISSION=5, DISPLAY=6, EMITTER=7;
    public static final Type<PanelAction> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath(BeyondEmc.MOD_ID,"panel_action"));
    public static final StreamCodec<RegistryFriendlyByteBuf,PanelAction> CODEC=StreamCodec.composite(
            ByteBufCodecs.VAR_INT,PanelAction::netId,ByteBufCodecs.VAR_INT,PanelAction::action,
            ByteBufCodecs.stringUtf8(256),PanelAction::item,ByteBufCodecs.VAR_LONG,PanelAction::amount,PanelAction::new);
    public Type<PanelAction> type(){ return TYPE; }
    public static void handle(PanelAction a, IPayloadContext context) {
        context.enqueueWork(()->{
            if (!(context.player() instanceof ServerPlayer player)) return;
            if(a.action==EMITTER) {
                com.zhuyuhang.beyondemc.DimensionHooks.cycleEmitter(player,a.netId);
                return;
            }
            var net=KnowledgeSyncNotifier.viewing(player);
            if (net==null || net.getId()!=a.netId || !ExchangeService.canAccess(player,net)) return;
            if (a.action==CATALOGUE) { PanelPacket.catalogue(player,net); return; }
            if (a.action==HISTORY) { PanelPacket.settings(player,net,true); return; }
            if (!net.isOwner(player) && !net.isManager(player)) return;
            var data=NetworkData.of(net);
            String id=a.item;
            if (a.action==PIN || a.action==KEEP) {
                var location=ResourceLocation.tryParse(id);
                if(location==null || BuiltInRegistries.ITEM.get(location)==Items.AIR) return;
                id=location.toString();
                if(a.action==PIN && a.amount!=0 && NetKnowledgeStore.snapshot(net).stream()
                        .noneMatch(i->NetworkData.id(i).equals(location.toString()))) {
                    player.displayClientMessage(Component.literal("请先在该网络学习此物品或任一变体"),false);
                    return;
                }
            } else if(a.action==RESERVE) id="";
            if(!data.update(a.action,id,a.amount)) return;
            net.setDirty();
            if(a.action==PIN) {
                com.zhuyuhang.beyondemc.materialize.ItemMaterializer.invalidate(net);
                com.zhuyuhang.beyondemc.materialize.ItemMaterializer.scheduleRefresh(net);
            }
            PanelPacket.delta(player.getServer(),net,a.action,id,a.amount);
        });
    }
}
