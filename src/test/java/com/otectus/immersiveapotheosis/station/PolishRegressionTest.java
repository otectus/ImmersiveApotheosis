package com.otectus.immersiveapotheosis.station;

import com.otectus.immersiveapotheosis.client.StationArt;
import com.otectus.immersiveapotheosis.minigame.WorkStage;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationRecord;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pure JUnit regressions covering P0/P1 polish audit fixes:
 * non-negative Quote.Entry VarInt safety, WORK_TIMEOUT wire ID preservation, and stage-driven tool selection.
 */
class PolishRegressionTest {

    @Test
    void quoteEntryClampsNegativeCountsToPreventOwnerViewEncodeCrash() {
        Quote.Entry e = new Quote.Entry(
                -1, new ResourceLocation("apotheosis", "withdrawal"), null,
                -2, -3, -4, -5, -6, true, -1, -2, -1, -1, List.of());
        assertEquals(0, e.index());
        assertEquals(0, e.matCost());
        assertEquals(0, e.sigilCost());
        assertEquals(0, e.dustCost());
        assertEquals(0, e.requiredLevel());
        assertEquals(0, e.pointsCost());
        assertEquals(0, e.sockets());
        assertEquals(0, e.alternatives());
        assertEquals(0, e.minYield());
        assertEquals(0, e.maxYield());
    }

    @Test
    void workTimeoutPreservesFrozenWireIdsZeroThroughFortyNine() {
        assertEquals(0, StationReason.OK.wireId());
        assertEquals(49, StationReason.EMPTY_OUTPUT.wireId());
        assertEquals(50, StationReason.WORK_TIMEOUT.wireId());
        assertEquals(StationReason.WORK_TIMEOUT, StationReason.byWireId(50));
    }

    @Test
    void stageDrivenToolSelectionCoversTongsBellowsStylusWheelPolisherAndSigils() {
        assertEquals(StationArt.Tool.CUTTER, StationArt.toolFor(StationKind.SALVAGING, StationRecord.Op.SALVAGE, WorkStage.CUT_SEAMS, 1));
        assertEquals(StationArt.Tool.TONGS, StationArt.toolFor(StationKind.SALVAGING, StationRecord.Op.SALVAGE, WorkStage.EXTRACT_COMPONENTS, 1));
        assertEquals(StationArt.Tool.TONGS, StationArt.toolFor(StationKind.SALVAGING, StationRecord.Op.SALVAGE, WorkStage.EXTRACT_COMPONENTS, 0));

        assertEquals(StationArt.Tool.BELLOWS, StationArt.toolFor(StationKind.REFORGING, StationRecord.Op.REFORGE, WorkStage.HEAT_BINDINGS, 0));
        assertEquals(StationArt.Tool.HAMMER, StationArt.toolFor(StationKind.REFORGING, StationRecord.Op.REFORGE, WorkStage.STRIKE_ANCHORS, 1));
        assertEquals(StationArt.Tool.BELLOWS, StationArt.toolFor(StationKind.REFORGING, StationRecord.Op.REFORGE, WorkStage.STRIKE_ANCHORS, 2));
        assertEquals(StationArt.Tool.STYLUS, StationArt.toolFor(StationKind.REFORGING, StationRecord.Op.REFORGE, WorkStage.TRACE_SEAL, 1));

        assertEquals(StationArt.Tool.TONGS, StationArt.toolFor(StationKind.GEM_CUTTING, StationRecord.Op.CUT, WorkStage.ALIGN_FACETS, 2));
        assertEquals(StationArt.Tool.WHEEL, StationArt.toolFor(StationKind.GEM_CUTTING, StationRecord.Op.CUT, WorkStage.GRIND_FACETS, 1));
        assertEquals(StationArt.Tool.POLISHER, StationArt.toolFor(StationKind.GEM_CUTTING, StationRecord.Op.CUT, WorkStage.POLISH_FACETS, 0));

        assertEquals(StationArt.Tool.PRESS, StationArt.toolFor(StationKind.SOCKETING, StationRecord.Op.SOCKET, WorkStage.BEND_PRONGS, 1));
        assertEquals(StationArt.Tool.PULLER, StationArt.toolFor(StationKind.SOCKETING, StationRecord.Op.WITHDRAW, WorkStage.BEND_PRONGS, 1));
        assertEquals(StationArt.Tool.STAMP, StationArt.toolFor(StationKind.SOCKETING, StationRecord.Op.UNNAME, WorkStage.BEND_PRONGS, 1));
    }
}
