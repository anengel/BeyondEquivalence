package com.zhuyuhang.beyondemc.mixedtest;

import com.zhuyuhang.beyondemc.BeyondEmc;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.registries.RegisterEvent;

@EventBusSubscriber(modid = BeyondEmc.MOD_ID, bus = EventBusSubscriber.Bus.MOD)
public final class TestItems {
    static final int N = Integer.getInteger("mixed.count", 3000);
    @SubscribeEvent
    public static void register(RegisterEvent event) {
        event.register(Registries.ITEM, helper -> {
            for (String group : new String[]{"priced_", "plain_"}) {
                for (int i = 0; i < N; i++) {
                    helper.register(ResourceLocation.fromNamespaceAndPath(BeyondEmc.MOD_ID, group + i),
                            new Item(new Item.Properties()));
                }
            }
        });
    }
}
