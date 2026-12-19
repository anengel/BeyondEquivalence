package com.zhuyuhang.beyondemc;

import com.wintercogs.beyonddimensions.api.dimensionnet.UnifiedStorage;
import com.wintercogs.beyonddimensions.api.dimensionnet.rule.InsertPlan;
import com.wintercogs.beyonddimensions.api.dimensionnet.rule.UnifiedStorageRules;
import com.wintercogs.beyonddimensions.api.menu.interaction.SlotClick;
import com.wintercogs.beyonddimensions.api.menu.interaction.SlotInteractions;
import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.wintercogs.beyonddimensions.common.menu.DimensionsNetMenu;
import com.zhuyuhang.beyondemc.emc.EmcDepositHandler;
import com.zhuyuhang.beyondemc.emc.EmcItemKey;
import com.zhuyuhang.beyondemc.emc.EmcStackKey;
import com.zhuyuhang.beyondemc.exchange.ExchangeIntent;
import com.zhuyuhang.beyondemc.exchange.ExchangeRequestPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

public final class DimensionHooks {
    public static final boolean MODERN = true;

    public static String formatCount(long count) {
        return com.wintercogs.beyonddimensions.util.StringFormat.formatCompact(count);
    }

    public static void cycleEmitter(net.minecraft.server.level.ServerPlayer player,int menuId) {
        if(player.containerMenu instanceof com.wintercogs.beyonddimensions.common.menu.NetStockEmitterMenu m
                && m.containerId==menuId && m.stillValid(player) && !player.isSpectator()
                && m.be.getLevel()==player.level() && player.distanceToSqr(m.be.getBlockPos().getCenter())<=64) {
            var mode=new com.zhuyuhang.beyondemc.network.EmitterMode(m.be);
            mode.set((mode.get()+1)%3);
            m.broadcastChanges();
        }
    }

    static void register() {
        var id = ResourceLocation.fromNamespaceAndPath(BeyondEmc.MOD_ID, "exchange");
        UnifiedStorageRules.insertMatching(id, key -> key instanceof ItemStackKey, request -> {
            var quote = EmcDepositHandler.quote(new KeyAmount(request.key(), request.amount()), request.net());
            if (quote.info() == null) return null;
            return InsertPlan.convert(1).add(EmcStackKey.INSTANCE, quote.price())
                    .onCommit((input, accepted) -> EmcDepositHandler.committed(input.net(), quote, accepted));
        });
        SlotInteractions.register(id, new SlotInteractions.Interaction() {
            @Override
            public boolean applies(SlotClick click) {
                return click.menu() instanceof DimensionsNetMenu && click.kind() == SlotClick.Kind.STORAGE
                        && click.storage() instanceof UnifiedStorage && click.player() instanceof ServerPlayer
                        && (click.isLeft() || click.isRight()) && !click.drop()
                        && (click.clicked().key() instanceof EmcItemKey
                        || (click.clicked().key() instanceof ItemStackKey && (click.clicked().amount() == 0 || (click.menu().getCarried().isEmpty() &&
                                com.zhuyuhang.beyondemc.knowledge.NetKnowledgeStore.knows(((UnifiedStorage)click.storage()).getNet(),
                                moze_intel.projecte.api.ItemInfo.fromStack(((ItemStackKey)click.clicked().key()).getReadOnlyStack()))))));
            }

            @Override
            public boolean perform(SlotClick click) {
                var net = ((UnifiedStorage) click.storage()).getNet();
                if (net == null) return true;
                var key = click.clicked().key();
                ItemStack stack = key instanceof EmcItemKey entry
                        ? entry.info().createStack() : ((ItemStackKey) key).getReadOnlyStack();
                long available = key instanceof EmcItemKey ? click.clicked().amount() : click.sent().amount();
                int count = key instanceof ItemStackKey && click.clicked().amount()>0 ? stack.getMaxStackSize() : (int) Math.min(stack.getMaxStackSize(), available);
                if (click.requested() > 0) count = (int) Math.min(count, click.requested());
                else if (!click.shift() && click.isRight()) count = (count + 1) / 2;
                if (count <= 0) return true;
                var intent = click.shift() ? ExchangeIntent.QUICK_MOVE_TO_INVENTORY : ExchangeIntent.PICKUP_TO_CURSOR;
                ExchangeRequestPacket.execute((ServerPlayer) click.player(),
                        new ExchangeRequestPacket(net.getId(), stack, count, intent));
                return true;
            }
        }, SlotInteractions.first());
    }
}
