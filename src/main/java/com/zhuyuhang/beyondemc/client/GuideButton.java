package com.zhuyuhang.beyondemc.client;

import androidx.compose.runtime.Composer;
import com.wintercogs.beyonddimensions.client.ui.component.BdWindowKt;
import com.wintercogs.beyonddimensions.common.menu.DimensionsNetMenu;
import kotlin.Unit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import java.lang.reflect.Method;

/** Extra actions are part of the same scrolling rail as BD's workbench. */
public final class GuideButton {
    // Kotlin mangles the inline Color parameter, so Java cannot name this method directly.
    private static final Method ICON = java.util.Arrays.stream(dev.compixel.ui.ore.display.OreIconKt.class.getMethods())
            .filter(m -> m.getName().startsWith("OreIcon-") && m.getParameterCount()==8
                    && m.getParameterTypes()[0]==String.class).findFirst().orElseThrow();

    public static void add(Composer composer, boolean guide) {
        String name = guide ? "knowledge" : "craft";
        BdWindowKt.BdRailAction(Component.translatable("rail.beyondemc."+name).getString(), () -> {
            Minecraft mc = Minecraft.getInstance();
            mc.execute(() -> {
                if (mc.screen instanceof AbstractContainerScreen<?> screen
                        && screen.getMenu() instanceof DimensionsNetMenu menu && menu.clientNetStorage!=null
                        && ClientKnowledgeCache.get()!=null)
                    mc.pushGuiLayer(guide ? new GuideScreen(menu.storage) : new CraftScreen());
            });
            return Unit.INSTANCE;
        }, (c, changed) -> {
            try {
                ICON.invoke(null, "beyondemc:icons/16/"+name+".svg", null, 0L, null, null, c, 6, 30);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Compixel icon", e);
            }
            return Unit.INSTANCE;
        }, composer, 0);
    }
}
