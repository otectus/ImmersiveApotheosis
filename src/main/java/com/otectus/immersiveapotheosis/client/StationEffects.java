package com.otectus.immersiveapotheosis.client;

import com.otectus.immersiveapotheosis.config.ClientConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Rate-limited local sound, particle, and accessibility narration cues (§2.4 & §6.2).
 * Separate continuous-loop (>=8 ticks) and urgent-milestone (>=2 ticks) audio channels prevent
 * background tool loops from muting strikes, beats, or overheat warnings; particles stay strictly
 * bounded to <= 4 per burst and <= 16 particles/sec per station.
 */
public final class StationEffects {

    private static final ParticleOptions CRYSTAL_DUST = new net.minecraft.core.particles.DustParticleOptions(
            new org.joml.Vector3f(.47f,.87f,1f),.32f);
    private static final ParticleOptions METAL_DUST = new net.minecraft.core.particles.DustParticleOptions(
            new org.joml.Vector3f(1f,.68f,.24f),.28f);
    private static final Map<BlockPos, ParticleBudget> PARTICLE_BUDGETS = new ConcurrentHashMap<>();

    public static final int PARTICLE_FLAME = 1;
    public static final int PARTICLE_SPARK = 2;
    public static final int PARTICLE_ELECTRIC = 3;
    public static final int PARTICLE_SMOKE = 4;
    public static final int PARTICLE_ENCHANT = 5;
    public static final int PARTICLE_END_ROD = 6;
    public static final int PARTICLE_WITCH = 7;
    public static final int PARTICLE_ASH = 8;
    public static final int PARTICLE_POOF = 9;
    public static final int PARTICLE_CRYSTAL = 10;
    public static final int PARTICLE_LAVA = 11;

    private static final class ParticleBudget {
        long lastLoopSoundTick = -100L;
        long lastMilestoneSoundTick = -100L;
        long windowStartTick;
        int emitted;
    }

    public static void playToolSound(BlockPos pos, SoundEvent sound, float baseVolume, float pitch) {
        playLoopSound(pos, sound, baseVolume, pitch, 6L);
    }

    public static void playLoopSound(BlockPos pos, SoundEvent sound, float baseVolume, float pitch, long minIntervalTicks) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        float volumeScale = (float) ClientConfig.get(ClientConfig.TOOL_VOLUME);
        if (volumeScale <= 0.001F) return;
        long now = mc.level.getGameTime();
        ParticleBudget budget = budget(pos, now);
        if (now - budget.lastLoopSoundTick < minIntervalTicks) return;
        budget.lastLoopSoundTick = now;
        mc.level.playLocalSound(pos.getX() + 0.5, pos.getY() + 0.9, pos.getZ() + 0.5,
                sound, SoundSource.BLOCKS, Math.min(1.0F, baseVolume * volumeScale), pitch, false);
    }

    public static void playMilestoneSound(BlockPos pos, SoundEvent sound, float baseVolume, float pitch) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        float volumeScale = (float) ClientConfig.get(ClientConfig.TOOL_VOLUME);
        if (volumeScale <= 0.001F) return;
        long now = mc.level.getGameTime();
        ParticleBudget budget = budget(pos, now);
        if (now - budget.lastMilestoneSoundTick < 2L) return;
        budget.lastMilestoneSoundTick = now;
        mc.level.playLocalSound(pos.getX() + 0.5, pos.getY() + 0.9, pos.getZ() + 0.5,
                sound, SoundSource.BLOCKS, Math.min(1.0F, baseVolume * volumeScale), pitch, false);
    }

    /** Plays escalating countdown bells (0.78 -> 0.92 -> 1.08 -> 1.40 ready chime) + enchant motes. */
    public static void playCountdownCue(BlockPos pos, int stepIdx, boolean ready) {
        if (ready) {
            playMilestoneSound(pos, SoundEvents.NOTE_BLOCK_CHIME.value(), 0.72F, 1.40F);
            emitTypedParticles(pos, Vec3.atCenterOf(pos).add(0.0, 0.50, 0.0), PARTICLE_ENCHANT, 3);
        } else {
            float pitch = 0.78F + Math.min(2, Math.max(0, stepIdx)) * 0.14F;
            playMilestoneSound(pos, SoundEvents.NOTE_BLOCK_BELL.value(), 0.62F, pitch);
            emitTypedParticles(pos, Vec3.atCenterOf(pos).add(0.0, 0.45, 0.0), PARTICLE_ENCHANT, 2);
        }
    }

    /** Plays warm completion chime or celebratory Perfect chord. */
    public static void playCompletionFanfare(BlockPos pos, boolean perfect) {
        if (perfect) {
            playMilestoneSound(pos, SoundEvents.PLAYER_LEVELUP, 0.36F, 1.35F);
            Minecraft mc = Minecraft.getInstance();
            float volumeScale = (float) ClientConfig.get(ClientConfig.TOOL_VOLUME);
            if (mc.level != null && volumeScale > 0.001F) {
                mc.level.playLocalSound(pos.getX() + 0.5, pos.getY() + 0.9, pos.getZ() + 0.5,
                        SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, Math.min(1.0F, 0.70F * volumeScale), 1.32F, false);
            }
        } else {
            playMilestoneSound(pos, SoundEvents.AMETHYST_BLOCK_CHIME, 0.65F, 1.05F);
        }
    }

    public static void playCueSound(BlockPos pos, int fxCue) {
        switch (fxCue) {
            case 1 -> playLoopSound(pos, SoundEvents.FIRE_AMBIENT, 0.55F, 1.15F, 8L);
            case 2 -> playMilestoneSound(pos, SoundEvents.LAVA_EXTINGUISH, 0.32F, 1.60F);
            case 3 -> playMilestoneSound(pos, SoundEvents.AMETHYST_BLOCK_CHIME, 0.60F, 1.25F);
            case 4 -> playMilestoneSound(pos, SoundEvents.ANVIL_LAND, 0.55F, 1.18F);
            case 5 -> playLoopSound(pos, SoundEvents.GRINDSTONE_USE, 0.35F, 1.32F, 8L);
            case 6 -> playLoopSound(pos, SoundEvents.CHAIN_STEP, 0.42F, 1.15F, 8L);
            case 7 -> playMilestoneSound(pos, SoundEvents.STONE_BUTTON_CLICK_ON, 0.55F, 1.05F);
            case 8 -> playLoopSound(pos, SoundEvents.PISTON_EXTEND, 0.28F, 1.15F, 8L);
            case 9 -> playMilestoneSound(pos, SoundEvents.LEVER_CLICK, 0.55F, 1.35F);
            case 10 -> playLoopSound(pos, SoundEvents.GRINDSTONE_USE, 0.42F, 1.10F, 8L);
            case 11 -> playLoopSound(pos, SoundEvents.AMETHYST_BLOCK_STEP, 0.40F, 1.40F, 8L);
            case 12 -> playLoopSound(pos, SoundEvents.NOTE_BLOCK_CHIME.value(), 0.45F, 1.00F, 8L);
            case 13 -> playMilestoneSound(pos, SoundEvents.NOTE_BLOCK_BELL.value(), 0.62F, 1.15F);
            case 14 -> playMilestoneSound(pos, SoundEvents.NOTE_BLOCK_BASS.value(), 0.55F, 0.68F);
            case 15 -> playMilestoneSound(pos, SoundEvents.AMETHYST_BLOCK_CHIME, 0.68F, 1.18F);
            case 16 -> playMilestoneSound(pos, SoundEvents.STONE_HIT, 0.65F, 0.72F);
            case 17 -> playMilestoneSound(pos, SoundEvents.NOTE_BLOCK_BELL.value(), 0.60F, 0.92F);
            case 18 -> playMilestoneSound(pos, SoundEvents.NOTE_BLOCK_CHIME.value(), 0.70F, 1.38F);
            default -> { }
        }
    }

    public static void emitMilestoneParticles(BlockPos pos, Vec3 worldPoint, int fxCue, int requestedCount) {
        int type = switch (fxCue) {
            case 1 -> PARTICLE_FLAME;
            case 2, 14, 16 -> PARTICLE_SMOKE;
            case 4 -> PARTICLE_LAVA;
            case 5, 10 -> PARTICLE_SPARK;
            case 11, 15 -> PARTICLE_END_ROD;
            case 12, 13, 18 -> PARTICLE_ENCHANT;
            default -> PARTICLE_SPARK;
        };
        emitTypedParticles(pos, worldPoint, type, requestedCount);
    }

    public static void emitTypedParticles(BlockPos pos, Vec3 worldPoint, int particleKind, int requestedCount) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        double density = ClientConfig.get(ClientConfig.PARTICLES);
        if (density <= 0.001) return;
        if (ClientConfig.get(ClientConfig.REDUCED_MOTION) || mc.options.particles().get()==net.minecraft.client.ParticleStatus.MINIMAL) return;

        int capped = Math.min(mc.gameRenderer.getMainCamera().getPosition().distanceToSqr(worldPoint) < 6 ? 1 : 2, Math.max(0, (int) Math.round(requestedCount * density)));
        if (capped <= 0) return;

        long now = mc.level.getGameTime();
        ParticleBudget budget = budget(pos, now);
        if (now - budget.windowStartTick >= 20L) {
            budget.windowStartTick = now;
            budget.emitted = 0;
        }
        int allowed = Math.min(capped, Math.max(0, 16 - budget.emitted));
        if (allowed <= 0) return;
        budget.emitted += allowed;

        // Vanilla expanding spark sprites can hide a whole facet at shoulder distance.
        ParticleOptions type = switch (particleKind) {
            case PARTICLE_SMOKE, PARTICLE_ASH, PARTICLE_POOF -> ParticleTypes.ASH;
            case PARTICLE_WITCH, PARTICLE_CRYSTAL, PARTICLE_END_ROD -> CRYSTAL_DUST;
            default -> METAL_DUST;
        };
        Vec3 outward = worldPoint.subtract(Vec3.atCenterOf(pos)).multiply(1,0,1).normalize();
        if (outward.lengthSqr()<.1) outward=new Vec3(1,0,0);
        for (int i=0;i<allowed;i++) {
            Vec3 dir=outward.yRot((mc.level.random.nextFloat()-.5f)*1.3f);
            mc.level.addParticle(type, worldPoint.x+dir.x*.28,worldPoint.y+.035,worldPoint.z+dir.z*.28,
                    dir.x*.035,.018,dir.z*.035);
        }
    }

    private static ParticleBudget budget(BlockPos pos, long now) {
        if (PARTICLE_BUDGETS.size()>128)
            PARTICLE_BUDGETS.values().removeIf(b -> now-Math.max(b.windowStartTick,Math.max(b.lastMilestoneSoundTick,b.lastLoopSoundTick))>60);
        return PARTICLE_BUDGETS.computeIfAbsent(pos.immutable(), k -> new ParticleBudget());
    }

    public static void narrateIfEnabled(Component message) {
        if (!ClientConfig.get(ClientConfig.NARRATE)) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.getNarrator() != null) {
            mc.getNarrator().sayNow(message);
        }
    }

    public static void clearAll() {
        PARTICLE_BUDGETS.clear();
    }

    private StationEffects() {}
}
