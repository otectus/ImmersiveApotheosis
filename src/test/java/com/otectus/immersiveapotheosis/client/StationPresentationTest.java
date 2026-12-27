package com.otectus.immersiveapotheosis.client;

import com.otectus.immersiveapotheosis.minigame.OutcomeBand;
import com.otectus.immersiveapotheosis.network.ForgetS2C;
import com.otectus.immersiveapotheosis.network.ResolvedS2C;
import com.otectus.immersiveapotheosis.network.RulesS2C;
import com.otectus.immersiveapotheosis.network.StationViewS2C;
import com.otectus.immersiveapotheosis.network.StationWire.HostRef;
import com.otectus.immersiveapotheosis.network.StationWire.VisibleRole;
import com.otectus.immersiveapotheosis.station.StationReason;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecord.*;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class StationPresentationTest {
    private final HostRef host = new HostRef(ResourceLocation.withDefaultNamespace("overworld"), BlockPos.ZERO, UUID.randomUUID());

    @AfterEach
    void reset() { StationCache.clearAll(); }

    private StationViewS2C view(HostRef ref, int revision, Phase phase, VisibleRole... visible) {
        return new StationViewS2C(ref, revision, 1, StationKind.SOCKETING, (byte) 0, phase, false,
                List.of(visible), 0, 0, 0, revision, 0, 0, 0);
    }

    private ResolvedS2C interrupted(int sigils) {
        return new ResolvedS2C(host, UUID.randomUUID(), UUID.randomUUID(), 10, ResolvedS2C.DISP_INTERRUPTED,
                OutcomeBand.SHATTERED, 0, StationReason.OK, new int[]{1, sigils, 3, 0});
    }

    @Test
    void staleEmptyCannotRemoveResultAndRestagingSupersedesIt() {
        var result = interrupted(2);
        StationCache.putPublicView(view(host, 10, Phase.OUTPUT));
        assertTrue(StationCache.recordVerdictIfNew(result, Op.UPGRADE, null, 1));
        StationCache.putPublicView(view(host, 9, Phase.EMPTY));
        assertNotNull(StationCache.anchoredVerdict());
        StationCache.putPublicView(view(host, 11, Phase.STAGED));
        assertNull(StationCache.anchoredVerdict());
        assertFalse(StationCache.recordVerdictIfNew(result, Op.UPGRADE, null, 2));
        assertFalse(StationCache.recordVerdictIfNew(interrupted(1), Op.REROLL, null, 3));
    }

    @Test
    void forgetAndReplacementRespectIncarnation() {
        var result = interrupted(1);
        assertTrue(StationCache.recordVerdictIfNew(result, Op.REROLL, null, 1));
        StationCache.forget(new ForgetS2C(host, 9, StationReason.OK));
        assertNotNull(StationCache.anchoredVerdict());
        StationCache.forget(new ForgetS2C(host, 10, StationReason.OK));
        assertNull(StationCache.anchoredVerdict());
        var replacement = new HostRef(host.dimension(), host.pos(), UUID.randomUUID());
        assertTrue(StationCache.superseded(result, view(replacement, 1, Phase.OUTPUT)));
    }

    @Test
    void interruptedReceiptReflectsPaymentAndDisposition() {
        for (Op op : List.of(Op.UPGRADE, Op.REROLL)) {
            int paid = op == Op.UPGRADE ? 2 : 1;
            var receipt = (TranslatableContents) StationPresentation.receipt(interrupted(paid), op).getContents();
            assertTrue(receipt.getKey().endsWith(".kept"));
            assertEquals(paid, receipt.getArgs()[1]);
        }
        var cut = (TranslatableContents) StationPresentation.receipt(interrupted(0), Op.CUT).getContents();
        assertTrue(cut.getKey().endsWith(".uncut"));
        assertArrayEquals(new Object[]{3, 1}, cut.getArgs());
    }

    @Test
    void observerUsesOnlyPublicAddition() {
        for (var op : List.of(Op.WITHDRAW, Op.UNNAME, Op.ADD, Op.SOCKET)) {
            String path = switch (op) {
                case WITHDRAW -> "sigil_of_withdrawal";
                case UNNAME -> "sigil_of_unnaming";
                case SOCKET -> "gem";
                default -> "custom_sigil";
            };
            var item = new VisibleRole(Role.ADDITION, 0, ResourceLocation.fromNamespaceAndPath("apotheosis", path), 1,
                    op == Op.SOCKET ? VisibleRole.MODEL_GEM : VisibleRole.MODEL_SIGIL, 0, false, null, null);
            assertEquals(op, StationScene.observerOperation(view(host, 1, Phase.READY, item)));
        }
    }

    @Test
    void syncedRulesTrackSigilsOnlyModeAndLiveReloadEpochs() {
        assertFalse(StationCache.hasSyncedRules());

        // socketing bit OFF, sigils flag ON -> smithing station remains active for sigils only.
        int noSocketingMask = 0x3F & ~StationKind.SOCKETING.bitMask();
        RulesS2C sigilsOnly = new RulesS2C(2L, noSocketingMask, false, true, true,
                1000, 40, 600, 1200, 100, 450, RulesS2C.FLAG_HANDS_ON_SIGILS);
        StationCache.putRules(sigilsOnly);
        assertTrue(StationCache.hasSyncedRules());
        assertFalse(StationCache.rules().isEnabled(StationKind.SOCKETING));
        assertTrue(StationCache.rules().handsOnSigils());
        assertTrue(StationCache.rules().isStationActive(StationKind.SOCKETING));

        // Stale lower-epoch packet cannot revert live config changes.
        RulesS2C stale = new RulesS2C(1L, 0x3F, false, true, true,
                1000, 40, 600, 1200, 100, 450, RulesS2C.FLAG_HANDS_ON_SIGILS);
        StationCache.putRules(stale);
        assertEquals(2L, StationCache.rules().epoch());
        assertFalse(StationCache.rules().isEnabled(StationKind.SOCKETING));

        // Live server reload disabling both socketing and sigils takes effect immediately.
        RulesS2C bothOff = new RulesS2C(3L, noSocketingMask, false, true, true,
                1000, 40, 600, 1200, 100, 450, 0);
        StationCache.putRules(bothOff);
        assertFalse(StationCache.rules().isStationActive(StationKind.SOCKETING));

        // Disabled Adventure module gates both station flags and sigils.
        RulesS2C noAdventure = new RulesS2C(4L, 0x3F, false, false, true,
                1000, 40, 600, 1200, 100, 450, RulesS2C.FLAG_HANDS_ON_SIGILS);
        StationCache.putRules(noAdventure);
        assertFalse(StationCache.rules().handsOnSigils());
        assertFalse(StationCache.rules().isStationActive(StationKind.SOCKETING));
        assertFalse(StationCache.rules().isStationActive(StationKind.REFORGING));

        StationCache.clearAll();
        assertFalse(StationCache.hasSyncedRules());
    }

    @Test
    void skillTitleTransformClearsTopCardChatAndCenterWorkpiece() {
        int[][] sizes = {
                {320, 180}, // 720p GUI scale 4
                {427, 240}, // 720p GUI scale 3 (Runecraft default)
                {640, 360}, // 720p GUI scale 2
                {960, 540}  // 1080p GUI scale 2
        };
        for (int[] size : sizes) {
            int w = size[0], h = size[1];
            StationHud.SkillTitleTransform tf = StationHud.skillTitleTransform(w, h);
            assertTrue(tf.scale() >= 0.35F && tf.scale() <= 0.58F, w + "x" + h);

            // OverlayTitleGui draws centered at x = w / 2 (+/- ~90 unscaled) and y in [h/4 - 11.25, h/4 + 18].
            float left = tf.tx() + (w * 0.5F - 90.0F) * tf.scale();
            float right = tf.tx() + (w * 0.5F + 90.0F) * tf.scale();
            float top = tf.ty() + (h * 0.25F - 11.25F) * tf.scale();
            float bottom = tf.ty() + (h * 0.25F + 18.0F) * tf.scale();

            assertTrue(left >= 0.0F, "Clipped left at " + w + "x" + h + ": " + left);
            assertTrue(right < w * 0.30F, "Overlaps center workpiece at " + w + "x" + h + ": " + right);
            assertTrue(top > h * 0.22F, "Overlaps top station card at " + w + "x" + h + ": " + top);
            assertTrue(bottom < h * 0.40F, "Overlaps bottom-left chat at " + w + "x" + h + ": " + bottom);
        }
    }
}
