package com.otectus.immersiveapotheosis.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.minigame.*;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationLayout;
import com.otectus.immersiveapotheosis.world.StationRecord.Op;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.phys.Vec3;

/** Small machined pieces in the table's 16-unit coordinate system. No inventory or independent clock. */
final class StationFixtures {
    private static final RenderType SURFACE = RenderType.entityCutoutNoCull(
            ImmersiveApotheosis.id("textures/station/burnished.png"));
    private static final int IRON=0xb4c5d0, BRASS=0xffbd59, INK=0x272333, RUNE=0xcd89ff, JADE=0x50ead4;
    private final VertexConsumer mesh;
    private final PoseStack pose;
    private final StationKind kind;
    private final int light;

    private StationFixtures(StationKind kind, PoseStack pose, MultiBufferSource buffers, int light) {
        this.kind = kind;
        this.pose = pose;
        this.light = light;
        mesh = buffers.getBuffer(SURFACE);
    }

    static void render(StationKind kind, byte facing, StationClient.ActiveWork w, PoseStack pose,
                       MultiBufferSource buffers, int light) {
        pose.pushPose();
        try {
            pose.translate(.5, kind.inlayHeight/16, .5);
            pose.mulPose(Axis.YP.rotationDegrees(-StationScene.facingDegrees(facing)));
            pose.scale(.0625f,.0625f,.0625f);
            pose.translate(-8,0,-8);
            var parts = new StationFixtures(kind,pose,buffers,light);
            var state = w.sim.legacyState();
            if (state instanceof ReforgeState r) parts.forge(r);
            if (state instanceof CuttingState c) parts.cut(c);
            if (state instanceof SalvageState s) parts.salvage(s);
            if (state instanceof SocketState s) parts.smith(s,w.start.op());
            if (w.sim.customState() instanceof AugmentState a) parts.augment(a);
            if (w.sim.customState() instanceof ShortSeverSimulation q) {
                double gap = .67 + q.progress()*.28;
                for (int side : new int[]{-1,1}) {
                    parts.block(8+side*gap,8,.18,1.07,2.05,.33,IRON);
                    parts.block(8+side*gap,8,.52,.32,1.56,.09,q.progress() == 1 ? JADE : BRASS);
                }
            }
        } finally { pose.popPose(); }
    }

    private Vec3 at(WorkPoint p) { return StationLayout.workToLocal(kind,p.x(),p.y()); }

    private void forge(ReforgeState r) {
        boolean full = kind == StationKind.REFORGING;
        for (var a : r.anchors()) {
            Vec3 p = at(a.point());
            double size = a.struck() ? 1.08 : .73;
            double height = a.struck() ? .16 : .39;
            block(p.x,p.z,.13,1.27,1.27,.16,full ? IRON : 0x9d6240);
            block(p.x,p.z,.29,size,size,height,a.struck() ? full ? RUNE : BRASS :
                    a.heat() > r.heatHigh() ? 0xff6840 : a.heatLocked() ? BRASS : IRON);
            if (a.struck()) {
                block(p.x+.64*(a.alignment()-.5),p.z,.46,.16,.81,.06,INK);
            } else if (a.index()==r.activeAnchor()) {
                gauge(p,r.heat(),r.heatLow(),r.heatHigh(),1,0xff8c38);
                if (r.stage()==WorkStage.STRIKE_ANCHORS)
                    gauge(p,r.hammerCharge(),a.targetForce()-r.forceTolerance(),a.targetForce()+r.forceTolerance(),-1,full ? RUNE : IRON);
            }
        }
        int n=(int)(r.traceProgress()*r.sealPath().size());
        for (int i=0;i<n;i+=2) {
            Vec3 p=at(r.sealPath().get(i));
            block(p.x,p.z,.34,.43,.43,.1,full ? RUNE : BRASS);
        }
    }

    private void salvage(SalvageState s) {
        for (var part : s.components()) {
            Vec3 p=at(part.center());
            block(p.x,p.z,.06,1.75,1.42,.09,INK);
            if (part.removed()) continue;
            Vec3 grip=p.lerp(at(part.extractionTarget()),part.extractionProgress());
            double h=.18+part.seamProgress()*.22+part.extractionProgress()*.22;
            int shape=part.index()%3;
            block(grip.x,grip.z,h,shape==1?.72:1.54,shape==0?.72:1.27,.20,shape==2?BRASS:IRON);
            block(grip.x,grip.z,h+.2,.46,.48,.12,part.seamProgress()>=1?JADE:INK);
        }
    }

    private void cut(CuttingState c) {
        block(8,8,.035,5.6,5.6,.12,0x23343e);
        for (var f : c.facets()) {
            Vec3 p=at(f.contact());
            double fraction=Math.min(1, f.depth()/f.targetDepth());
            int strips = (int)(fraction*4);
            block(p.x,p.z,.16,1.04,1.04,.16,INK);
            for (int i=0;i<strips;i++) {
                block(p.x-.33+i*.22,p.z,.32,.21,.82,.08+i*.044,f.locked()?JADE:IRON);
            }
            if (f.locked()) block(p.x+.36,p.z,.55,.17,.67,.06,0xffffff);
            if (f.index()==c.activeFacet() && c.stage()==WorkStage.GRIND_FACETS) {
                gauge(p,fraction,.9,1,-1,JADE);
                gauge(p,c.heat(),.76,.94,1,0xff8933);
            }
        }
    }

    private void augment(AugmentState a) {
        for (var node : a.nodes()) {
            Vec3 p=at(node.point());
            boolean active=node.index()==a.activeNode();
            double h=active?.42:.18;
            int tint=node.bound()?JADE:a.reroll()?RUNE:BRASS;
            block(p.x,p.z,.08,1.24,1.24,h,node.attuned()?tint:INK);
            block(p.x,p.z+.16,h+.09,.22,.66,.08,tint);
            if (a.reroll()) {
                block(p.x-.25,p.z-.23,h+.09,.18,.41,.08,tint);
                block(p.x+.25,p.z-.23,h+.09,.18,.41,.08,tint);
            } else block(p.x,p.z-.24,h+.09,.72,.23,.08,tint);
            if (active && !node.attuned()) gauge(p,node.charge(),.75,1,1,tint);
            if (node.bound()) block(p.x,p.z,h+.18,.36,.36,.08,0xffffff);
        }
    }

    private void smith(SocketState s, Op op) {
        Vec3 seat=at(s.seat());
        double x=seat.x, z=seat.z;
        int tint=switch(op) {case ADD -> BRASS; case WITHDRAW -> IRON; case UNNAME -> RUNE; default -> JADE;};
        if (op==Op.UNNAME) {
            block(x,z,.1,5,1.75,.17,0x805443);
            for (int i=(int)(s.progress()*10);i<10;i++) block(x-2+i*.44,z,.28,.23,.66+.35*(i%2),.08,BRASS);
        } else {
            for (int i=0;i<12;i++) {
                double a=i*Math.PI/6;
                double radius=op==Op.ADD?1.12:1.48;
                if (op==Op.WITHDRAW && i%6==0) continue;
                block(x+Math.cos(a)*radius,z+Math.sin(a)*radius,.12,.63,.63,
                        .18+.19*s.seating(),i<12*s.progress()?tint:IRON);
            }
            if (op==Op.WITHDRAW) {
                block(x+3.8,z,.12,1.9,1.9,.22,IRON);
                block(x+3.8,z,.35,1.34,1.34,.05,INK);
                block(x,z,.38+Math.max(0,s.progress()-.4)*2,.92,.92,.53,JADE);
            }
        }
        if (s.stage()!=WorkStage.BEND_PRONGS) return;
        for (var jaw:s.prongs()) {
            Vec3 from=at(jaw.hinge()), to=at(jaw.target());
            Vec3 p=from.lerp(to,Math.min(1,jaw.bend()));
            Vec3 d=to.subtract(from).normalize();
            double tilt=Math.max(-.15,Math.min(.15,s.tiltX()*d.x+s.tiltY()*d.z));
            boolean active=jaw.index()==s.activeProng();
            block(p.x,p.z,.15,.91,.91,.34+tilt,active?tint:IRON);
            block(p.x+d.x*.3,p.z+d.z*.3,.5+tilt,.38,.38,.12,INK);
            if (active) {
                gauge(to,jaw.pressure()/1.3,s.pressureLow()/1.3,s.pressureHigh()/1.3,to.z>8?-1:1,tint);
                for (int sign:new int[]{-1,1}) block(to.x-d.x*.33+sign*d.z*.22,to.z-d.z*.33-sign*d.x*.22,.64,.24,.24,.08,0xffffff);
            }
        }
    }

    /** Offset scale with paired physical stops. Does not enlarge the simulation's contact region. */
    private void gauge(Vec3 point,double value,double low,double high,int side,int color) {
        double x=Math.max(2,Math.min(14,point.x)),z=point.z+side*1.31;
        block(x,z,.61,3.54,.42,.10,INK);
        double fill=Math.min(1,Math.max(0,value))*3.25;
        if (fill>.01) block(x-1.625+fill*.5,z,.72,fill,.26,.07,color);
        for (double mark:new double[]{low,high}) block(x-1.625+mark*3.25,z,.8,.11,.67,.07,0xffffff);
    }

    private void block(double x,double z,double y,double width,double depth,double height,int color) {
        float l=(float)(x-width*.5),r=(float)(x+width*.5),b=(float)y,t=(float)(y+height);
        float n=(float)(z-depth*.5),f=(float)(z+depth*.5);
        face(l,t,n,r,t,f,0,1,0,color);
        face(l,b,n,r,t,n,0,0,-1,color);
        face(r,b,f,l,t,f,0,0,1,color);
        face(l,b,f,l,t,n,-1,0,0,color);
        face(r,b,n,r,t,f,1,0,0,color);
    }

    private void face(float x,float y,float z,float u,float v,float w,int nx,int ny,int nz,int color) {
        vertex(x,y,z,0,0,nx,ny,nz,color);
        vertex(u,y,ny==1?z:w,1,0,nx,ny,nz,color);
        vertex(u,v,w,1,1,nx,ny,nz,color);
        vertex(x,v,ny==1?w:z,0,1,nx,ny,nz,color);
    }

    private void vertex(float x,float y,float z,float u,float v,int nx,int ny,int nz,int color) {
        var p=pose.last();
        mesh.vertex(p.pose(),x,y,z).color(color>>16&255,color>>8&255,color&255,255).uv(u,v)
                .overlayCoords(OverlayTexture.NO_OVERLAY).uv2(color==0xffffff?LightTexture.FULL_BRIGHT:light)
                .normal(p.normal(),nx,ny,nz).endVertex();
    }
}
