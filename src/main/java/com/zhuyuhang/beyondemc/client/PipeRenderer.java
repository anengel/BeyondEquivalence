package com.zhuyuhang.beyondemc.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.zhuyuhang.beyondemc.station.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.Direction;
import net.minecraft.world.item.DyeColor;

/** The static body is a multipart baked model. Only configured collars and active paths draw here. */
final class PipeRenderer implements BlockEntityRenderer<PipeEntity> {
    private static final Direction[] SIDES=Direction.values();
    @Override public void render(PipeEntity pipe,float delta,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        float phase=((pipe.getLevel().getGameTime()%14)+delta)/14;
        renderAtPhase(pipe,phase,pose,buffers);
    }
    void renderAtPhase(PipeEntity pipe,float phase,PoseStack pose,MultiBufferSource buffers){
        var state=pipe.getBlockState();
        if(!state.is(Station.PIPE.get()))return;
        for(var d:SIDES){
            int i=d.ordinal();
            if(!state.getValue(PipeBlock.ARMS[i]))continue;
            int flow=pipe.flowDirection(d);
            int mask=0;
            for(int k=0;k<4;k++)mask|=pipe.rings[4*i+k];
            boolean closed=mask==0 && (pipe.sockets&(1<<i))!=0;
            if(flow==0 && mask==0 && !closed)continue;
            pose.pushPose();pose.translate(.5,.5,.5);pose.mulPose(d.getRotation());
            pose.scale(.0625f,.0625f,.0625f);
            for(int j=0;j<4;j++){
                pose.mulPose(Axis.YP.rotationDegrees(90));
                if(closed)quad(pose,buffers,-3,6.7f,6,.7f,3.02f,0xff86a4af);
                if((flow&1)!=0)quad(pose,buffers,flow==3?-1.4f:-.64f,3+(1-phase)*2.5f,1.28f,.8f,2.67f,0xffaaffee);
                if((flow&2)!=0)quad(pose,buffers,flow==3?.12f:-.64f,3+phase*2.5f,1.28f,.8f,2.67f,flow==3?0xffffdc88:0xffaaffee);
                for(int k=0;k<4;k++){
                    int ring=pipe.rings[4*i+k];
                    if(ring==0)continue;
                    int color=ring>>2,dir=ring&3;
                    int tint=color==0?0xffb1d8da:0xff000000|DyeColor.byId(color-1).getTextureDiffuseColor();
                    quad(pose,buffers,-3,6.55f+k*.36f,6,.35f,3.02f,tint);
                    float u=-2.25f+k*1.5f;
                    for(int n=0;n<3;n++){
                        float y=dir==1?3.45f+n*.53f:4.51f-n*.53f;
                        float width=dir==3?1.06f:.42f+n*.43f;
                        quad(pose,buffers,u-width/2,y,width,.53f,2.69f,tint);
                    }
                }
            }
            pose.popPose();
        }
    }
    private void quad(PoseStack pose,MultiBufferSource buffers,float x,float y,float w,float h,float z,int tint){
        var v=buffers.getBuffer(RenderType.debugQuads());
        var m=pose.last().pose();
        v.addVertex(m,x,y,z).setColor(tint);
        v.addVertex(m,x+w,y,z).setColor(tint);
        v.addVertex(m,x+w,y+h,z).setColor(tint);
        v.addVertex(m,x,y+h,z).setColor(tint);
    }
}
