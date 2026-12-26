package com.zhuyuhang.beyondemc.client;

import com.zhuyuhang.beyondemc.chain.ChainPackets;
import net.minecraft.client.*;
import net.minecraft.nbt.CompoundTag;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid="beyondemc",value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
public final class ChainKey {
    @SubscribeEvent public static void register(RegisterKeyMappingsEvent event){
        if(!ModList.get().isLoaded("curios"))return;
        KeyMapping key=new KeyMapping("key.beyondemc.chain",GLFW.GLFW_KEY_SEMICOLON,"key.categories.inventory");
        event.register(key);
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post tick)->{
            while(key.consumeClick()){
                var mc=Minecraft.getInstance();
                if(mc.screen==null && mc.player!=null)
                    PacketDistributor.sendToServer(new ChainPackets.Request(ChainPackets.OPEN,new CompoundTag()));
            }
        });
    }
}
