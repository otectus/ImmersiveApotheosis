package com.otectus.immersiveapotheosis.client;

import com.otectus.immersiveapotheosis.minigame.OutcomeBand;
import com.otectus.immersiveapotheosis.network.ForgetS2C;
import com.otectus.immersiveapotheosis.network.ResolvedS2C;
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
    private final HostRef host = new HostRef(new ResourceLocation("minecraft", "overworld"), BlockPos.ZERO, UUID.randomUUID());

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
            var item = new VisibleRole(Role.ADDITION, 0, new ResourceLocation("apotheosis", path), 1,
                    op == Op.SOCKET ? VisibleRole.MODEL_GEM : VisibleRole.MODEL_SIGIL, 0, false, null, null);
            assertEquals(op, StationScene.observerOperation(view(host, 1, Phase.READY, item)));
        }
    }
}
