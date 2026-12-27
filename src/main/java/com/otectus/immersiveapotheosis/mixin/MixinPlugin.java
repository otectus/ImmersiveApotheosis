package com.otectus.immersiveapotheosis.mixin;

import com.otectus.immersiveapotheosis.category.ApothicCuriosExclusion;
import com.otectus.immersiveapotheosis.world.StationHosts;
import net.minecraftforge.fml.loading.FMLLoader;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

import java.nio.file.Files;
import java.util.List;
import java.util.Set;

/**
 * Preflights retrofit host mixins against third-party EntityBlock conflicts and records
 * whether the optional ApothicCurios exclusion reached its target method.
 */
public class MixinPlugin implements IMixinConfigPlugin {
    private static final Logger LOGGER = LoggerFactory.getLogger("ImmersiveApotheosis/MixinPlugin");
    private static final String HANDLER = "excludeJewelry";
    private static final String ENTITY_BLOCK_INTERNAL = "net/minecraft/world/level/block/EntityBlock";

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.endsWith("DiegesisSmithingMixin")) {
            return supportsSmithingBridge(targetClassName);
        }
        if (mixinClassName.endsWith("GemCuttingHostMixin")) {
            return checkRetrofit(targetClassName, StationHosts.PROP_GEM_CUTTING_RETROFIT, "gem_cutting");
        }
        if (mixinClassName.endsWith("SmithingHostMixin")) {
            return checkRetrofit(targetClassName, StationHosts.PROP_SMITHING_RETROFIT, "smithing");
        }
        return true;
    }

    private static String version(String id) {
        var modList = FMLLoader.getLoadingModList();
        if (modList == null) return "";
        var file = modList.getModFileById(id);
        if (file == null) return "";
        return file.getMods().stream().filter(mod -> id.equals(mod.getModId()))
                .map(mod -> mod.getVersion().toString()).findFirst().orElse("");
    }

    private static boolean supportsSmithingBridge(String target) {
        try {
            String vanilla = version("handson_vanilla");
            if (vanilla.isEmpty()) return false;
            String diegesis = version("diegesis");
            boolean known = ("1.6.0".equals(vanilla) && "1.0.0-beta.31".equals(diegesis))
                    || ("1.6.2".equals(vanilla) && "1.0.0-beta.34".equals(diegesis));
            if (known) {
                // ModLauncher cannot provide untransformed classes via MixinService.
                var file = FMLLoader.getLoadingModList().getModFileById("diegesis").getFile();
                ClassNode node = new ClassNode();
                try (var stream = Files.newInputStream(file.findResource(target.replace('.', '/') + ".class"))) {
                    new ClassReader(stream).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                }
                String args = "(Lnet/minecraft/client/player/LocalPlayer;Lnet/minecraft/world/InteractionHand;"
                        + "Lnet/minecraft/world/phys/BlockHitResult;";
                String result = "Lnet/minecraft/world/InteractionResult;";
                if (hasMotionHook(node, "onUseBlock", args + ")" + result)
                        && hasMotionHook(node, "afterUseBlock", args + result + ")V")) {
                    LOGGER.info("Enabling selective smithing for Hands-On Vanilla {} and Diegesis {}", vanilla, diegesis);
                    return true;
                }
            }
            LOGGER.warn("Unverified Hands-On Vanilla {} / Diegesis {}. If smithing conflicts, set smithing_table=false",
                    vanilla, diegesis);
        } catch (Exception | LinkageError failure) {
            LOGGER.warn("Skipping optional Hands-On Vanilla smithing bridge", failure);
        }
        return false;
    }

    private static boolean hasMotionHook(ClassNode node, String name, String descriptor) {
        String owner = "com/pockyl/diegesis/impl/client/motion/Motions";
        for (MethodNode method : node.methods) {
            if (!name.equals(method.name) || !descriptor.equals(method.desc)) continue;
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && owner.equals(call.owner)
                        && "get".equals(call.name) && ("()L" + owner + ";").equals(call.desc)) return true;
            }
        }
        return false;
    }

    private static boolean checkRetrofit(String targetClassName, String prop, String hostLabel) {
        if (Boolean.getBoolean("immersive_apotheosis.disable_retrofit")) {
            System.setProperty(prop, "skipped");
            LOGGER.info("Retrofit mixin for {} disabled by system property; using native behavior", hostLabel);
            return false;
        }
        try {
            ClassNode node = MixinService.getService().getBytecodeProvider().getClassNode(targetClassName, false);
            if (node != null && node.interfaces != null && node.interfaces.contains(ENTITY_BLOCK_INTERNAL)) {
                System.setProperty(prop, "skipped");
                LOGGER.warn("Target {} already implements EntityBlock (provided by another mod); skipping {} retrofit",
                        targetClassName, hostLabel);
                return false;
            }
        } catch (Throwable t) {
            LOGGER.debug("Could not preflight {} bytecode ({}); proceeding normally", targetClassName, t.toString());
        }
        System.setProperty(prop, "applied");
        return true;
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        if (!mixinClassName.endsWith("ApothicCuriosMixin")) return;
        boolean applied = false;
        for (MethodNode method : targetClass.methods) {
            if (!method.name.equals("getEquippedCurios")) continue;
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call && call.name.contains(HANDLER)) applied = true;
            }
        }
        System.setProperty(ApothicCuriosExclusion.PROPERTY, applied ? "applied" : "failed");
    }

    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
