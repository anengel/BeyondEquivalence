package com.zhuyuhang.beyondemc.chain;

import com.zhuyuhang.beyondemc.BeyondEmc;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.*;
import top.theillusivec4.curios.api.SlotContext;
import top.theillusivec4.curios.api.type.capability.ICurioItem;

public final class ChainItem extends Item implements ICurioItem {
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(BeyondEmc.MOD_ID);
    public static final DeferredItem<ChainItem> ITEM=ITEMS.register("dimension_chain",ChainItem::new);
    private ChainItem(){ super(new Properties().stacksTo(1)); }
    public static void register(IEventBus bus){
        ITEMS.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent e)->{
            if(e.getTabKey()==CreativeModeTabs.TOOLS_AND_UTILITIES)e.accept(ITEM.get());
        });
        NeoForge.EVENT_BUS.register(ChainRuntime.class);
    }
    @Override public InteractionResultHolder<ItemStack> use(Level level, Player p, InteractionHand hand){
        ItemStack stack=p.getItemInHand(hand);
        if(p instanceof ServerPlayer player && !p.isSpectator())ChainPackets.open(player,hand==InteractionHand.MAIN_HAND?1:2);
        return InteractionResultHolder.sidedSuccess(stack,level.isClientSide);
    }
    @Override public boolean canEquip(SlotContext ctx,ItemStack stack){
        return ctx.identifier().equals("necklace") && !ctx.cosmetic() && ctx.entity() instanceof Player p
                && ChainRuntime.worn(p).isEmpty() && !ChainRuntime.expanded(ctx);
    }
    @Override public boolean canUnequip(SlotContext ctx,ItemStack stack){
        return ICurioItem.super.canUnequip(ctx,stack) && (!(ctx.entity() instanceof ServerPlayer p)
                || ChainRuntime.removable(p));
    }
    @Override public boolean canEquipFromUse(SlotContext ctx,ItemStack stack){return false;}
}
