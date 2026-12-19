package com.zhuyuhang.beyondemc.client;

import com.wintercogs.beyonddimensions.common.menu.DimensionsNetMenu;
import com.zhuyuhang.beyondemc.BeyondEmc;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

@EventBusSubscriber(modid=BeyondEmc.MOD_ID,value=Dist.CLIENT)
public final class GuideButton {
    @SubscribeEvent
    public static void init(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> screen)
                || !(screen.getMenu() instanceof DimensionsNetMenu menu) || menu.clientNetStorage==null) return;
        int x=Math.max(2,screen.getGuiLeft()-68);
        event.addListener(Button.builder(Component.literal("合成"),button -> {
            if (ClientKnowledgeCache.get()!=null)
                Minecraft.getInstance().pushGuiLayer(new CraftScreen());
        }).bounds(x,Math.max(2,screen.getGuiTop()+6)+20,36,18).build());
        event.addListener(Button.builder(Component.literal("图鉴"),button -> {
            if (ClientKnowledgeCache.get()!=null)
                Minecraft.getInstance().pushGuiLayer(new GuideScreen(menu.storage));
        }).bounds(x,Math.max(2,screen.getGuiTop()+6),36,18).build());
    }
}
