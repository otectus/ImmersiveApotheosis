package com.otectus.immersiveapotheosis.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.otectus.immersiveapotheosis.ImmersiveApotheosis;
import com.otectus.immersiveapotheosis.config.ClientConfig;
import com.otectus.immersiveapotheosis.minigame.WorkInput;
import com.otectus.immersiveapotheosis.network.StationIntentC2S;
import com.otectus.immersiveapotheosis.world.StationHosts;
import com.otectus.immersiveapotheosis.world.StationKind;
import com.otectus.immersiveapotheosis.world.StationLayout;
import com.otectus.immersiveapotheosis.world.StationRecord;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.settings.IKeyConflictContext;
import org.lwjgl.glfw.GLFW;

/**
 * Active-station input router: remappable keys, mouse-delta capture, world-ray projection,
 * accessible keyboard cursor, toggle-hold, button swap, and double-Escape abandonment (§2.4 & §6.3).
 */
@EventBusSubscriber(modid = ImmersiveApotheosis.MOD_ID, value = Dist.CLIENT)
public final class StationInput {
    private static final String CATEGORY = "key.categories.immersive_apotheosis";

    /** Active work/focus key conflict context for gesture tools and virtual cursor movement. */
    public static final IKeyConflictContext STATION_CONTEXT = new IKeyConflictContext() {
        @Override
        public boolean isActive() {
            return StationClient.isEngaged();
        }
        @Override
        public boolean conflicts(IKeyConflictContext other) {
            return other == this;
        }
    };

    /** Station inspection/selection context active while looking at a station host, holding an owner view, or viewing a verdict. */
    public static final IKeyConflictContext STATION_LOOK_CONTEXT = new IKeyConflictContext() {
        @Override
        public boolean isActive() {
            return StationClient.isEngaged() || StationClient.isAimingAtStation() || StationCache.anchoredVerdict() != null;
        }
        @Override
        public boolean conflicts(IKeyConflictContext other) {
            return other == this || other == STATION_CONTEXT;
        }
    };

    // Preserved legacy key translation IDs (migrated from GUI context to active-station context) + §6.3 bindings.
    public static final KeyMapping PERFORM = new KeyMapping("key.immersive_apotheosis.perform",
            STATION_CONTEXT, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_R, CATEGORY);
    public static final KeyMapping CONTEXT = new KeyMapping("key.immersive_apotheosis.context",
            STATION_CONTEXT, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_G, CATEGORY);
    public static final KeyMapping NEXT = new KeyMapping("key.immersive_apotheosis.next",
            STATION_LOOK_CONTEXT, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT_BRACKET, CATEGORY);
    public static final KeyMapping PREVIOUS = new KeyMapping("key.immersive_apotheosis.previous",
            STATION_LOOK_CONTEXT, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_BRACKET, CATEGORY);
    public static final KeyMapping CONFIRM = new KeyMapping("key.immersive_apotheosis.confirm",
            STATION_LOOK_CONTEXT, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_ENTER, CATEGORY);
    public static final KeyMapping EXIT = new KeyMapping("key.immersive_apotheosis.exit",
            STATION_LOOK_CONTEXT, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_BACKSPACE, CATEGORY);
    public static final KeyMapping DETAILS = new KeyMapping("key.immersive_apotheosis.details",
            STATION_LOOK_CONTEXT, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_ALT, CATEGORY);
    public static final KeyMapping CURSOR_UP = new KeyMapping("key.immersive_apotheosis.cursor_up",
            STATION_CONTEXT, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UP, CATEGORY);
    public static final KeyMapping CURSOR_DOWN = new KeyMapping("key.immersive_apotheosis.cursor_down",
            STATION_CONTEXT, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_DOWN, CATEGORY);
    public static final KeyMapping CURSOR_LEFT = new KeyMapping("key.immersive_apotheosis.cursor_left",
            STATION_CONTEXT, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_LEFT, CATEGORY);
    public static final KeyMapping CURSOR_RIGHT = new KeyMapping("key.immersive_apotheosis.cursor_right",
            STATION_CONTEXT, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_RIGHT, CATEGORY);
    public static final KeyMapping FINE = new KeyMapping("key.immersive_apotheosis.fine",
            STATION_CONTEXT, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_LEFT_CONTROL, CATEGORY);
    public static final KeyMapping FOCUS = new KeyMapping("key.immersive_apotheosis.focus",
            STATION_LOOK_CONTEXT, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_V, CATEGORY);

    public static final KeyMapping CENTER = new KeyMapping("key.immersive_apotheosis.center",
            STATION_CONTEXT, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_HOME, CATEGORY);
    private static boolean keyboardCursor;
    private static boolean exitHeld;
    private static boolean closing;
    private static boolean swallowLeft, swallowRight;

    static void closeControls() {
        swallowLeft |= primaryMouseDown;
        swallowRight |= secondaryMouseDown;
        closing = true;
        clearHeldStates();
    }

    public static final KeyMapping[] ALL_KEYS = {
            PERFORM, CONTEXT, NEXT, PREVIOUS, CONFIRM, EXIT, DETAILS,
            CURSOR_UP, CURSOR_DOWN, CURSOR_LEFT, CURSOR_RIGHT, FINE, FOCUS, CENTER
    };

    private static double cursorX = 2048.0;
    private static double cursorY = 2048.0;
    private static int keyboardMoveSteps = 0;

    private static boolean primaryMouseDown;
    private static boolean secondaryMouseDown;
    private static boolean togglePrimary;
    private static boolean toggleSecondary;
    private static boolean prevPerformKey;
    private static boolean prevContextKey;

    private static long escapeConfirmUntilTick = -1L;
    private static boolean escapeHeld;

    public static int cursorX() { return (int) Math.round(Math.max(0.0, Math.min(4095.0, cursorX))); }
    public static int cursorY() { return (int) Math.round(Math.max(0.0, Math.min(4095.0, cursorY))); }

    public static void resetCursor() {
        cursorX = 2048.0;
        cursorY = 2048.0;
        keyboardMoveSteps = 0;
        keyboardCursor = false;
        closing = false;
        clearHeldStates();
    }

    public static void clearHeldStates() {
        primaryMouseDown = false;
        secondaryMouseDown = false;
        togglePrimary = false;
        toggleSecondary = false;
        prevPerformKey = false;
        prevContextKey = false;
        escapeConfirmUntilTick = -1L;
        escapeHeld = false;
    }

    public static boolean areControlsReleased() {
        return !primaryMouseDown && !secondaryMouseDown && !PERFORM.isDown() && !CONTEXT.isDown()
                && !togglePrimary && !toggleSecondary;
    }

    public static boolean isDetailsHeld() {
        return DETAILS.isDown();
    }

    public static boolean isEscapeConfirmPending(long clientTick) {
        return escapeConfirmUntilTick >= 0L && clientTick <= escapeConfirmUntilTick;
    }

    /** Called by {@code StationMouseMixin} when focused to steer the virtual work cursor instead of turning the player. */
    public static boolean consumeMouseTurn(double dx, double dy) {
        if (Math.abs(dx) + Math.abs(dy) > 0.001) keyboardCursor = false;
        if (!StationFocus.isCapturingMouse()) return false;
        double sens = ClientConfig.get(ClientConfig.SENSITIVITY) * 4.5;
        cursorX = Math.max(0.0, Math.min(4095.0, cursorX + dx * sens));
        cursorY = Math.max(0.0, Math.min(4095.0, cursorY + dy * sens));
        return true;
    }

    /** Called by {@code StationEscapeMixin} before {@code Minecraft#pauseGame} on fresh GLFW_PRESS. Returns true if consumed. */
    public static boolean consumeEscape(int action) {
        if (action == GLFW.GLFW_RELEASE) {
            escapeHeld = false;
            return false;
        }
        if (action == GLFW.GLFW_REPEAT || escapeHeld) {
            return StationClient.isEngaged() || StationFocus.isFocused();
        }
        Minecraft mc = Minecraft.getInstance();
        escapeHeld = true;
        return requestExit(mc);
    }

    @SubscribeEvent
    public static void onKey(InputEvent.Key event) {
        if (event.getKey() == GLFW.GLFW_KEY_ESCAPE && event.getAction() == GLFW.GLFW_RELEASE) escapeHeld = false;
    }

    private static boolean requestExit(Minecraft mc) {
        long tick = mc.level != null ? mc.level.getGameTime() : 0L;

        if (StationClient.isArming()) {
            closeControls();
            StationClient.sendCancel();
            return true;
        }
        if (StationClient.isWorking()) {
            if (escapeConfirmUntilTick >= 0L && tick <= escapeConfirmUntilTick) {
                closeControls();
                StationClient.sendCancel();
            } else {
                escapeConfirmUntilTick = tick + 40L;
                StationEffects.narrateIfEnabled(StationPresentation.abandon(StationClient.activeWork()));
            }
            return true;
        }
        if (StationFocus.isFocused()) {
            StationFocus.beginExit();
            return true;
        }
        if (StationCache.anchoredVerdict() != null) {
            StationCache.dismissVerdict();
            return true;
        }
        return false;
    }

    /** Advances cursor (keyboard or WORLD view ray projection) and returns one WorkInput sample for a 20 ms step. */
    public static WorkInput sampleStep(BlockPos pos, StationKind kind, byte facing, double assistance) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !mc.isWindowActive() || mc.screen != null) {
            clearHeldStates();
            return WorkInput.IDLE;
        }

        if (closing) return WorkInput.IDLE;

        // Toggle-hold support when both server and client enable it.
        boolean allowToggle = StationCache.rules().allowToggleHold() && ClientConfig.get(ClientConfig.TOGGLE_HOLD);
        boolean keyP = PERFORM.isDown();
        boolean keyS = CONTEXT.isDown();
        if (allowToggle) {
            if (keyP && !prevPerformKey) togglePrimary = !togglePrimary;
            if (keyS && !prevContextKey) toggleSecondary = !toggleSecondary;
        } else {
            togglePrimary = false;
            toggleSecondary = false;
        }
        prevPerformKey = keyP;
        prevContextKey = keyS;

        boolean rawPrimary = primaryMouseDown || (allowToggle ? togglePrimary : keyP);
        boolean rawSecondary = secondaryMouseDown || (allowToggle ? toggleSecondary : keyS);
        boolean swap = ClientConfig.get(ClientConfig.SWAP_BUTTONS);
        boolean primary = swap ? rawSecondary : rawPrimary;
        boolean secondary = swap ? rawPrimary : rawSecondary;
        int actions = (primary ? WorkInput.PRIMARY : 0) | (secondary ? WorkInput.SECONDARY : 0);

        // Keyboard cursor movement (§2.4)
        if (!ClientConfig.get(ClientConfig.KEYBOARD_CURSOR)) keyboardCursor = false;
        if (ClientConfig.get(ClientConfig.KEYBOARD_CURSOR)) {
            int dx = (CURSOR_RIGHT.isDown() ? 1 : 0) - (CURSOR_LEFT.isDown() ? 1 : 0);
            int dy = (CURSOR_DOWN.isDown() ? 1 : 0) - (CURSOR_UP.isDown() ? 1 : 0);
            if (dx != 0 || dy != 0) {
                keyboardCursor = true;
                keyboardMoveSteps++;
                double speed = FINE.isDown() ? Math.min(12.0, 12.0 * assistance) : (actions == 0 && keyboardMoveSteps > 15 ? 88.0 : 48.0);
                if (actions != 0) {
                    speed = Math.min(speed, Math.floor(110.0 * assistance));
                }
                double len = Math.hypot(dx, dy);
                cursorX = Math.max(0.0, Math.min(4095.0, cursorX + (dx / len) * speed));
                cursorY = Math.max(0.0, Math.min(4095.0, cursorY + (dy / len) * speed));
            } else {
                keyboardMoveSteps = 0;
            }
        }

        // In WORLD mode without active keyboard movement, project the player's view ray onto the work plane.
        if (!keyboardCursor && !StationFocus.isCapturingMouse()) {
            Vec3 eye = mc.player.getEyePosition();
            Vec3 look = mc.player.getLookAngle();
            Vec3 lo = StationLayout.worldToLocal(pos, facing, eye);
            Vec3 ld = StationLayout.worldDirToLocal(facing, look);
            if (Math.abs(ld.y) > 1e-6) {
                double t = (kind.inlayHeight + 0.15 - lo.y) / ld.y;
                if (t > 0.0 && t < 160.0) {
                    double u = lo.x + ld.x * t;
                    double v = lo.z + ld.z * t;
                    int[] mapped = StationLayout.localToWork(u, v);
                    if (mapped != null) {
                        cursorX = mapped[0];
                        cursorY = mapped[1];
                    } else {
                        // Outside the plane releases the tool (§2.4).
                        actions = 0;
                    }
                }
            }
        }

        return WorkInput.normalized(cursorX(), cursorY(), actions);
    }

    /** Processes non-work hotkeys once per client tick (next/prev, confirm, exit, focus, staging marks). */
    public static void tickHotkeys() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null || mc.screen != null) {
            clearHeldStates();
            return;
        }
        while (FOCUS.consumeClick()) {
            if (StationClient.activePos() != null && StationClient.activeKind() != null) {
                StationFocus.toggleManualFocus(StationClient.activePos(), StationClient.activeKind(), StationClient.activeFacing());
            } else if (mc.hitResult instanceof BlockHitResult bhr && bhr.getType() == HitResult.Type.BLOCK) {
                StationKind k = StationHosts.kindOf(mc.level.getBlockState(bhr.getBlockPos()));
                if (k != null) {
                    var view = StationCache.getPublicView(mc.level, bhr.getBlockPos());
                    byte f = view != null ? view.facing() : StationLayout.computeFacing(bhr.getBlockPos(), mc.player.getEyePosition());
                    StationFocus.toggleManualFocus(bhr.getBlockPos(), k, f);
                }
            }
        }
        boolean exitClick = false;
        while (EXIT.consumeClick()) exitClick = true;
        if (exitClick && !exitHeld && EXIT.getKey().getValue() != GLFW.GLFW_KEY_ESCAPE) requestExit(mc);
        exitHeld = EXIT.isDown();
        while (CENTER.consumeClick()) {
            if (StationClient.isWorking() && ClientConfig.get(ClientConfig.KEYBOARD_CURSOR)) {
                cursorX = cursorY = 2048.0;
                keyboardCursor = true;
                keyboardMoveSteps = 0;
            }
        }
        while (NEXT.consumeClick()) {
            if (StationClient.hasOwnerView() && !StationClient.isArming() && !StationClient.isWorking()) {
                if (DETAILS.isDown()) StationClient.sendIntent(StationIntentC2S.ACTION_NEXT_DETAIL_PAGE, 0);
                else if (mc.player.isShiftKeyDown()) StationClient.sendIntent(StationIntentC2S.ACTION_NEXT_STAGING_MARK, 0);
                else StationClient.sendIntent(StationIntentC2S.ACTION_NEXT, 0);
            }
        }
        while (PREVIOUS.consumeClick()) {
            if (StationClient.hasOwnerView() && !StationClient.isArming() && !StationClient.isWorking()) {
                if (mc.player.isShiftKeyDown()) StationClient.sendIntent(StationIntentC2S.ACTION_PREV_STAGING_MARK, 0);
                else StationClient.sendIntent(StationIntentC2S.ACTION_PREV, 0);
            }
        }
        while (CONFIRM.consumeClick()) {
            if (StationClient.isArming()) {
                StationClient.tryConfirmBind();
            } else if (StationClient.hasOwnerView()) {
                var ov = StationCache.ownerView();
                if (ov != null && ov.markRole() != 255) {
                    StationClient.sendIntent(StationIntentC2S.ACTION_USE_HIGHLIGHTED, mc.player.isShiftKeyDown() ? 1 : 0);
                }
            } else if (StationCache.anchoredVerdict() != null) {
                StationCache.dismissVerdict();
            }
        }
    }

    @SubscribeEvent
    public static void onInteractionKey(InputEvent.InteractionKeyMappingTriggered event) {
        if (!StationClient.isWorking() && !StationClient.isArming()) return;
        if (event.isAttack() || event.isUseItem()) {
            if (StationClient.isArming() && event.isAttack()) {
                StationClient.tryConfirmBind();
            }
            event.setCanceled(true);
            event.setSwingHand(false);
        }
    }

    @SubscribeEvent
    public static void onMouseButton(InputEvent.MouseButton.Pre event) {
        Minecraft mc = Minecraft.getInstance();
        if (event.getButton()==GLFW.GLFW_MOUSE_BUTTON_LEFT && swallowLeft) {
            swallowLeft=false;
            if (event.getAction()==GLFW.GLFW_RELEASE) { event.setCanceled(true); return; }
        }
        if (event.getButton()==GLFW.GLFW_MOUSE_BUTTON_RIGHT && swallowRight) {
            swallowRight=false;
            if (event.getAction()==GLFW.GLFW_RELEASE) { event.setCanceled(true); return; }
        }
        if (mc.screen != null) return;
        boolean down = event.getAction() == GLFW.GLFW_PRESS;
        boolean up = event.getAction() == GLFW.GLFW_RELEASE;
        if (event.getButton() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            if (down) primaryMouseDown = true;
            if (up) primaryMouseDown = false;
        } else if (event.getButton() == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            if (down) secondaryMouseDown = true;
            if (up) secondaryMouseDown = false;
        }

        if (StationClient.isWorking()) {
            if (event.getButton() == GLFW.GLFW_MOUSE_BUTTON_LEFT || event.getButton() == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                event.setCanceled(true);
            }
        } else if (StationClient.isArming() && down && event.getButton() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            StationClient.tryConfirmBind();
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        if (!ClientConfig.get(ClientConfig.WHEEL_SELECTION) || StationClient.isArming() || StationClient.isWorking()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || !StationClient.hasOwnerView()) return;
        // Modifier + wheel cycles enabled choice ONLY while focused or aiming directly at our active station (§2.4).
        if (!mc.player.isShiftKeyDown() && !DETAILS.isDown()) return;
        BlockPos active = StationClient.activePos();
        boolean aimedAtHost = StationFocus.isFocused()
                || (active != null && mc.hitResult instanceof BlockHitResult bhr
                        && bhr.getType() == HitResult.Type.BLOCK && bhr.getBlockPos().equals(active));
        if (!aimedAtHost) return;
        if (Math.abs(event.getScrollDeltaY()) < 0.01) return;
        StationClient.sendIntent(event.getScrollDeltaY() > 0 ? StationIntentC2S.ACTION_PREV : StationIntentC2S.ACTION_NEXT, 0);
        event.setCanceled(true);
    }

    /** Suppresses conflicting native jump/sneak ONLY when a carried-over Space/Shift mapping is actively working (§6.3). */
    @SubscribeEvent
    public static void onMovementInput(MovementInputUpdateEvent event) {
        if (!StationClient.isWorking()) return;
        Minecraft mc = Minecraft.getInstance();
        var jumpKey = mc.options.keyJump.getKey();
        var shiftKey = mc.options.keyShift.getKey();
        if ((PERFORM.isDown() && PERFORM.getKey().equals(jumpKey))
                || (CONTEXT.isDown() && CONTEXT.getKey().equals(jumpKey))) {
            event.getInput().jumping = false;
        }
        if ((PERFORM.isDown() && PERFORM.getKey().equals(shiftKey))
                || (CONTEXT.isDown() && CONTEXT.getKey().equals(shiftKey))) {
            event.getInput().shiftKeyDown = false;
        }
    }

    private StationInput() {}
}
