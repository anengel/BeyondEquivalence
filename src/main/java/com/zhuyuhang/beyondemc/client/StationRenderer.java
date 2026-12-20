package com.zhuyuhang.beyondemc.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.zhuyuhang.beyondemc.station.Station;
import com.zhuyuhang.beyondemc.station.StationEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.Direction;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

@EventBusSubscriber(modid="beyondemc",value=Dist.CLIENT,bus=EventBusSubscriber.Bus.MOD)
public final class StationRenderer implements BlockEntityRenderer<StationEntity> {
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers e){
        e.registerBlockEntityRenderer(Station.PIPE_TYPE.get(),context->new PipeRenderer());
        e.registerBlockEntityRenderer(Station.TYPE.get(),context->new StationRenderer());
    }
    @Override public void render(StationEntity station,float delta,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        var font=Minecraft.getInstance().font;
        for(Direction d:Direction.values()){
            int dir=station.arrows(d);
            if(dir==0)continue;
            pose.pushPose();pose.translate(.5,.5,.5);
            pose.mulPose(d.getRotation());
            pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees(-90));
            pose.translate(0,0,.502);
            pose.scale(.046f,-.046f,.046f);
            String mark=dir==1?"→":dir==2?"←":"↔";
            font.drawInBatch(mark,-font.width(mark)/2f,-4,dir==1?0xff68ffdd:dir==2?0xffffc36a:0xfffafaff,
                    true,pose.last().pose(),buffers,Font.DisplayMode.NORMAL,0xc0102230,0xf000f0);
            pose.popPose();
        }
    }
}
