package com.zhuyuhang.beyondemc.client;

import com.wintercogs.beyonddimensions.common.menu.NetStockEmitterMenu;
import com.zhuyuhang.beyondemc.BeyondEmc;
import com.zhuyuhang.beyondemc.network.*;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@EventBusSubscriber(modid=BeyondEmc.MOD_ID,value=Dist.CLIENT)
public final class EmitterButton {
    private static final String[] MODES={"实物库存","可兑换量","实物 + 可兑换"};
    @SubscribeEvent
    public static void draw(ScreenEvent.Render.Post event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> s)
                || !(s.getMenu() instanceof NetStockEmitterMenu m)) return;
        var g=event.getGuiGraphics();
        g.fill(4,4,104,23,0xff183840);
        g.drawCenteredString(net.minecraft.client.Minecraft.getInstance().font,
                MODES[EmitterMode.read(m.be)]+"  ▸",54,9,0xff6ae8cc);
    }
    @SubscribeEvent
    public static void click(ScreenEvent.MouseButtonPressed.Pre event) {
        if (!(event.getScreen() instanceof AbstractContainerScreen<?> s)
                || !(s.getMenu() instanceof NetStockEmitterMenu m) || event.getButton()!=0) return;
        if (event.getMouseX()>=4 && event.getMouseX()<104 && event.getMouseY()>=4 && event.getMouseY()<23) {
            event.setCanceled(true);
            PacketDistributor.sendToServer(new PanelAction(m.containerId,PanelAction.EMITTER,"",0));
        }
    }
}
