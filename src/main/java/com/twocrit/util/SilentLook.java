package com.twocrit.util;

import com.twocrit.module.MoveFix;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovementInput;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * The rotation the server is told to believe, shared by every module that aims somewhere
 * other than the camera.
 *
 * Modules used to hand the server a look packet of their own before an action and another
 * one to put the camera back afterwards. That is two extra position updates inside a single
 * tick, which packet rate checks read as a timer violation, and the immediate flip back made
 * the attack look like it was thrown facing away from the target.
 *
 * Instead the aim is written into the player's rotation for the one moment vanilla builds
 * its movement packet: Forge fires PlayerTickEvent.END at the end of EntityPlayer#onUpdate,
 * and EntityPlayerSP#onUpdate calls onUpdateWalkingPlayer right afterwards. The camera is put
 * back at the end of the client tick, before anything is rendered, and the packet that went
 * out carries the aim. Modules then act at the end of the tick, so their own packet follows
 * the rotation the server has just been given rather than the previous one.
 *
 * Nothing is injected at all. When vanilla sends a movement packet the aim rides along with
 * it, and when vanilla sends no look packet that is because the rotation is already exactly
 * the one the server holds, so there is nothing left to tell it.
 *
 * <p>An earlier version sent a position-and-look packet for those unchanged ticks. That put
 * two flying packets inside one tick, and Vulcan reads both of them: Timer (D) credits 50 ms
 * per flying packet, so the duplicate banked half a tick every tick, and Flight (A/B) predicts
 * the Y delta from the previous one, so the duplicate's unchanged Y read as a zero delta while
 * airborne. Aura therefore flagged Timer and Flight without ever moving the player.</p>
 *
 * <p>Movement correction lives in the MoveFix module. None leaves the walk on the camera: the
 * aim replaces the player's rotation only after vanilla has computed the walk, for the
 * movement packet alone. Silent and Strict install the aim before the walk. Silent turns the
 * sampled keys back onto the camera direction, so the player walks where the keys point while
 * the server sees the aim. Strict leaves the keys alone, so that tick moves along the aim.</p>
 */
public final class SilentLook {

    private static final Minecraft mc = Minecraft.getMinecraft();

    private static SilentLook instance;

    private static volatile float aimYaw;
    private static volatile float aimPitch;
    private static volatile boolean requested;
    /** Per-request movement mode; null keeps the global MoveFix module's mode. */
    private static volatile String requestedMovement;
    /** True while the camera rotation has been replaced by the aim for the packet. */
    private static volatile boolean applied;
    /** True while movement is being computed on the aim instead of the camera. */
    private static volatile boolean strictApplied;
    /** True when an aim went out last tick; the next walk follows the sent aim. */
    private static volatile boolean followSentAim;
    /** A Strict aim solved after a walk; the next walk uses it and the next packet repeats it. */
    private static volatile boolean pendingStrict;
    private static volatile float pendingStrictYaw;
    private static volatile float pendingStrictPitch;
    /** A Silent aim solved after a walk; the next walk uses it and the next packet repeats it. */
    private static volatile boolean pendingSilent;
    private static volatile float pendingSilentYaw;
    private static volatile float pendingSilentPitch;
    /** True when this tick's walk was computed on an aim. The packet repeats that aim. */
    private static volatile boolean walkOnAim;
    /** True after this player tick's walk, while a Scaffold-style request can still arrive. */
    private static volatile boolean walkCompleted;
    /** The pitch of that aim; the yaw is read from the player before the camera is restored. */
    private static volatile float walkPitch;
    /** True while the movement window turns the keys onto the camera direction. */
    private static volatile boolean silentWindow;

    private static volatile float savedYaw;
    private static volatile float savedPitch;
    private static volatile float savedPrevYaw;
    private static volatile float savedPrevPitch;
    private static volatile float savedHeadYaw;
    private static volatile float savedPrevHeadYaw;
    private static volatile float savedRenderYawOffset;
    private static volatile float savedPrevRenderYawOffset;
    /** The first-person arm smoothing vanilla updates inside the strict-aim window. */
    private static volatile float savedRenderArmYaw;
    private static volatile float savedRenderArmPitch;
    private static volatile float savedPrevRenderArmYaw;
    private static volatile float savedPrevRenderArmPitch;

    /** The aim the movement packet carried this tick, or -1 when no aim was requested. */
    private static volatile int sentAimTick = -1;
    private static volatile float sentAimYaw;
    private static volatile float sentAimPitch;
    /** The yaw the last movement packet carried, used to keep the next one continuous. */
    private static volatile float lastRotationYaw;
    private static volatile boolean lastRotationKnown;
    /**
     * Work that must run after the aim has been put on the player but before the movement
     * packet is built. Nuker is the user: it starts the break before the C03 that moves
     * the player, so the server sees the click on the block it is still standing beside.
     */
    private static volatile Runnable afterAim;

    private SilentLook() {
    }

    /**
     * Asks for this tick's server rotation. Renew it every tick that a module is aiming;
     * a tick without a request simply leaves the camera rotation in place.
     *
     * <p>The request takes the tick through {@link CombatArbiter} first. Only one aim fits
     * into the packet, so a module whose claim loses is told its rotation will not be used
     * instead of silently overwriting the module that got there first.
     *
     * @param source   the module asking; the arbiter reports it as the tick's owner
     * @param priority how badly that module needs the tick, see the CombatArbiter constants
     * @return true when this aim owns the tick's rotation; a Silent aim solved after the walk
     * is carried by the next movement packet
     */
    public static boolean request(String source, int priority, float yaw, float pitch) {
        return request(source, priority, yaw, pitch, null);
    }

    /**
     * Requests a silent aim with an optional per-request movement-correction mode. A null
     * mode leaves the global MoveFix module in charge.
     */
    public static boolean request(String source, int priority, float yaw, float pitch,
                                  String movementMode) {
        if (!CombatArbiter.claimRotation(source, priority)) return false;
        register();
        // Modules hand over angles in every range: atan2 results, wrapped target aims, block
        // rotations. Put the aim on the same turn as the last packet so crossing ±180 is a
        // small step and never the near-full-circle jump Grim's AimModulo360 flags.
        EntityPlayerSP player = mc.thePlayer;
        float reference = lastRotationKnown ? lastRotationYaw
                : player == null ? yaw : player.rotationYaw;
        aimYaw = RotationUtil.continueYaw(yaw, reference);
        aimPitch = MathHelper.clamp_float(pitch, -90.0F, 90.0F);
        requestedMovement = movementMode;
        requested = true;
        // Scaffold solves its aim after this tick's walk has been computed. Remember the aim
        // so the next tick's walk is built on it and this tick's packet repeats the walk's
        // aim: the server never gets a rotation the walk did not follow.
        if (MoveFix.MODE_SILENT.equals(movementMode)) {
            if (walkCompleted) {
                pendingSilent = true;
                pendingSilentYaw = aimYaw;
                pendingSilentPitch = aimPitch;
            } else {
                followSentAim = true;
            }
        } else if (MoveFix.MODE_STRICT.equals(movementMode)) {
            // Brutality solves its aim before the movement, so its packet and its walk agree.
            // Scaffold solves after the walk, so the aim waits for the next walk: this tick's
            // packet keeps the rotation the walk it describes was built on.
            pendingStrict = true;
            pendingStrictYaw = aimYaw;
            pendingStrictPitch = aimPitch;
        }
        return true;
    }

    /** Whether any module owns this tick's server rotation. */
    public static boolean isRequested() {
        return requested;
    }

    /**
     * The tick the aim was written into the packet build, or -1 when no module aimed.
     *
     * Modules that display the server rotation read this instead of comparing outgoing
     * packets against the camera: an ordinary look and a silent aim look the same in the
     * pipeline, and the camera read on the Netty thread is not the one the packet was built
     * from. A tick with no entry here is a tick with no silent rotation, full stop.
     */
    public static int sentAimTick() {
        return sentAimTick;
    }

    public static float sentAimYaw() {
        return sentAimYaw;
    }

    public static float sentAimPitch() {
        return sentAimPitch;
    }

    /** The rotation the player is really looking along, ignoring any silent aim. */
    public static float cameraYaw() {
        if (applied || strictApplied) return savedYaw;
        EntityPlayerSP player = mc.thePlayer;
        return player == null ? 0.0F : player.rotationYaw;
    }

    public static float cameraPitch() {
        if (applied || strictApplied) return savedPitch;
        EntityPlayerSP player = mc.thePlayer;
        return player == null ? 0.0F : player.rotationPitch;
    }

    private static void register() {
        if (instance != null) return;
        instance = new SilentLook();
        MinecraftForge.EVENT_BUS.register(instance);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onTickStart(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        requested = false;
        requestedMovement = null;
        sentAimTick = -1;
        afterAim = null;
        silentWindow = false;
        walkOnAim = false;
        unwrapInput();
        // The player cannot be restored if it was replaced mid-tick, so never stay applied.
        if (applied) restore();
        else if (strictApplied) restoreStrict();
        if (mc.thePlayer == null || mc.theWorld == null) {
            pendingStrict = false;
            pendingSilent = false;
            walkCompleted = false;
        }
    }

    /**
     * The movement window for Strict.
     *
     * Strict hands {@code Entity#moveRelative} the server rotation instead of the camera yaw,
     * so the velocity this tick matches the look packet the server already received. The aim is
     * written only for the window Forge opens around a player update:
     * {@code PlayerTickEvent.START} runs before {@code EntityLivingBase#onUpdate} computes the
     * walk, and {@code END} runs straight after it, before {@code EntityPlayerSP#onUpdate}
     * builds the packet. Silent uses the same window and turns the sampled keys, so the walk
     * keeps the camera direction. A Silent aim sent at the end of the last tick is followed on
     * the next walk, because Scaffold solves its aim after that tick's movement.
     *
     * Every rotation the swap can leak into is saved, and the camera is back in place before
     * the rest of the tick and before anything is rendered.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onPlayerTickStart(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;

        // A Silent aim requested at the end of the last tick is the rotation the server
        // holds now. Follow it for this walk, so the movement is computed on the aim the
        // last packet carried; Scaffold solves its next aim only after this movement.
        boolean followSent = followSentAim;
        followSentAim = false;
        boolean strictPending = pendingStrict;
        pendingStrict = false;
        boolean silentPending = pendingSilent;
        pendingSilent = false;
        // A module that already claimed this tick before the walk owns the rotation; the
        // pending aim from the last walk waits no longer and must not override it.
        if (requested) {
            strictPending = false;
            silentPending = false;
        }
        if (!requested && !followSent && !strictPending && !silentPending
                && !MoveFix.isAlwaysActive()) return;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null || event.player != player || player.movementInput == null) return;
        if (player.isRiding() || mc.currentScreen != null) return;
        if (strictApplied) return;

        if (strictPending) {
            // The aim solved at the end of the last tick steers this walk, and the packet at
            // the end of this tick repeats exactly this rotation.
            saveRotation(player);
            player.rotationYaw = pendingStrictYaw;
            strictApplied = true;
            walkOnAim = true;
            walkPitch = pendingStrictPitch;
            return;
        }

        if (silentPending) {
            // The Silent aim solved after the last walk steers this walk with the keys turned
            // back onto the camera, and this tick's packet repeats exactly this aim.
            saveRotation(player);
            player.rotationYaw = pendingSilentYaw;
            strictApplied = true;
            walkOnAim = true;
            walkPitch = pendingSilentPitch;
            silentWindow = true;
            wrapInput();
            return;
        }

        if (followSent && !requested) {
            // A module asked for this aim with the Silent correction in the request itself.
            // That request is the authority: the shared MoveFix toggle must not turn the
            // correction off for it, or the walk follows the aim and the keys are wrong.
            if (!RotationManager.hasServerRotation()) return;
            saveRotation(player);
            player.rotationYaw = RotationManager.serverYaw();
            strictApplied = true;
            silentWindow = true;
            wrapInput();
            return;
        }

        if (!requested) {
            // Only When Rotating is off. The walk already runs on the camera, so the fix
            // snaps the sampled keys to the same eight directions and changes no aim.
            saveRotation(player);
            strictApplied = true;
            silentWindow = true;
            wrapInput();
            return;
        }

        if (!movementCorrected()) return;
        saveRotation(player);
        player.rotationYaw = aimYaw;
        strictApplied = true;
        if (movementSilent()) {
            silentWindow = true;
            wrapInput();
        }
        walkOnAim = true;
        walkPitch = aimPitch;
    }

    /** True when this tick's aim is asked to steer the walk, not only the packet. */
    private static boolean movementStrict() {
        if (requestedMovement == null) return MoveFix.isStrict();
        return MoveFix.MODE_STRICT.equals(requestedMovement);
    }

    /** True when this tick's aim asks for the keys to be turned into the aim's frame. */
    private static boolean movementSilent() {
        if (requestedMovement == null) return MoveFix.isSilent();
        return MoveFix.MODE_SILENT.equals(requestedMovement);
    }

    /** True when the walk is computed on the aim instead of the camera. */
    private static boolean movementCorrected() {
        return movementStrict() || movementSilent();
    }

    /** Marks the end of the walk before modules solve an aim for the next tick. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onPlayerTickEndMarker(TickEvent.PlayerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.player == mc.thePlayer) {
            walkCompleted = true;
        }
    }

    /** Runs after the player's own update and before vanilla builds the movement packet. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onPlayerTickEnd(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (applied) {
            afterAim = null;
            return;
        }
        if (!requested && !walkOnAim) {
            // No aim this tick: put the camera back before the packet is built.
            if (strictApplied) restoreStrict();
            afterAim = null;
            return;
        }

        EntityPlayerSP player = mc.thePlayer;
        if (player == null || event.player != player) return;
        // A riding player sends its look from a code path this cannot reach.
        if (player.isRiding() || mc.currentScreen != null) {
            afterAim = null;
            return;
        }

        // Movement is done. Take the aim back out of the player so the rest of the tick and
        // the renderer only ever see the camera, then put it back for the packet alone.
        boolean fromWalk = walkOnAim;
        float walkYaw = player.rotationYaw;
        if (strictApplied) restoreStrict();
        if (!fromWalk && movementStrict()) {
            // A Strict aim solved after this walk cannot be in the packet: the packet carries
            // the position this walk produced, so a different rotation would describe a turn
            // the walk never made. It waits for the next walk instead.
            afterAim = null;
            return;
        }
        if (!fromWalk && pendingSilent) {
            // The same rule for a Silent aim solved after this walk. It waits for the next
            // walk; this packet keeps the camera rotation the walk was built on.
            afterAim = null;
            return;
        }
        saveRotation(player);
        player.rotationYaw = fromWalk ? walkYaw : aimYaw;
        player.rotationPitch = fromWalk ? walkPitch : aimPitch;
        applied = true;
        // This is the rotation the movement packet is about to be built with.
        sentAimTick = player.ticksExisted;
        sentAimYaw = player.rotationYaw;
        sentAimPitch = player.rotationPitch;

        // The aim is exactly what the server will hold once the packet is built. Run any
        // action that has to precede that packet now, while the camera is still the aim.
        Runnable action = afterAim;
        afterAim = null;
        if (action != null) action.run();
    }

    /**
     * Runs {@code action} after this tick's silent aim is installed on the player and before
     * EntityPlayerSP builds its movement packet. The action is dropped if this tick has no
     * silent aim, so a caller never places from a rotation the packet will not carry.
     */
    public static void afterAim(Runnable action) {
        if (requested) afterAim = action;
    }

    /** Puts the camera back before the frame is rendered. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onTickEndRestore(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        boolean hadAim = applied;
        if (hadAim) {
            lastRotationYaw = sentAimYaw;
            lastRotationKnown = true;
        }
        if (applied) restore();
        else if (strictApplied) restoreStrict();
        if (!hadAim) {
            // No silent aim this tick: the packet carried the camera, so that is the rotation
            // the next aim has to stay continuous with.
            EntityPlayerSP player = mc.thePlayer;
            if (player == null) {
                lastRotationKnown = false;
            } else {
                lastRotationYaw = player.rotationYaw;
                lastRotationKnown = true;
            }
        }
        walkCompleted = false;
    }

    private static void saveRotation(EntityPlayerSP player) {
        savedYaw = player.rotationYaw;
        savedPitch = player.rotationPitch;
        savedPrevYaw = player.prevRotationYaw;
        savedPrevPitch = player.prevRotationPitch;
        savedHeadYaw = player.rotationYawHead;
        savedPrevHeadYaw = player.prevRotationYawHead;
        savedRenderYawOffset = player.renderYawOffset;
        savedPrevRenderYawOffset = player.prevRenderYawOffset;
        savedRenderArmYaw = player.renderArmYaw;
        savedRenderArmPitch = player.renderArmPitch;
        savedPrevRenderArmYaw = player.prevRenderArmYaw;
        savedPrevRenderArmPitch = player.prevRenderArmPitch;
    }

    private static void restore() {
        boolean strict = strictApplied;
        applied = false;
        strictApplied = false;
        silentWindow = false;
        unwrapInput();
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return;
        player.rotationYaw = savedYaw;
        player.rotationPitch = savedPitch;
        player.prevRotationYaw = savedPrevYaw;
        player.prevRotationPitch = savedPrevPitch;
        player.rotationYawHead = savedHeadYaw;
        player.prevRotationYawHead = savedPrevHeadYaw;
        player.renderYawOffset = savedRenderYawOffset;
        player.prevRenderYawOffset = savedPrevRenderYawOffset;
        restoreArmSway(player, strict);
    }

    /**
     * Ends the Strict window without touching the aim the packet still has to carry.
     *
     * The previous rotation is put back along with the current one on purpose. The player's
     * update copies rotationYaw into prevRotationYaw while the Strict aim is in place, and the
     * renderer interpolates the camera from prevRotationYaw to rotationYaw every frame. Left
     * alone, that interpolation starts at the aim and runs to the camera each tick: the view
     * is dragged onto the target and snapped back twenty times a second, which is exactly what
     * made Strict impossible to steer. Silent rotations never leaked this way because their
     * aim is written after the copy has already happened.
     */
    private static void restoreStrict() {
        strictApplied = false;
        silentWindow = false;
        unwrapInput();
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return;
        player.rotationYaw = savedYaw;
        player.rotationPitch = savedPitch;
        player.prevRotationYaw = savedPrevYaw;
        player.prevRotationPitch = savedPrevPitch;
        player.rotationYawHead = savedHeadYaw;
        player.prevRotationYawHead = savedPrevHeadYaw;
        player.renderYawOffset = savedRenderYawOffset;
        player.prevRenderYawOffset = savedPrevRenderYawOffset;
        restoreArmSway(player, true);
    }

    /**
     * Vanilla updates the first-person arm toward the player's current rotation inside the same
     * player update the strict aim is installed for. Restoring only the rotation would leave
     * {@code renderArmYaw}/{@code renderArmPitch} pulled toward the aim, making the viewmodel
     * drift on screen while the camera itself never moves. When the strict aim was installed,
     * recompute the arm smoothing vanilla would have produced from the camera; when it was not,
     * put back the values saved before the packet-only aim.
     */
    private static void restoreArmSway(EntityPlayerSP player, boolean strict) {
        boolean armUpdated = strict && mc.getRenderViewEntity() == player
                && !player.isPlayerSleeping() && player.getHealth() > 0.0F;
        if (armUpdated) {
            player.prevRenderArmYaw = savedRenderArmYaw;
            player.renderArmYaw = savedRenderArmYaw
                    + (savedYaw - savedRenderArmYaw) * 0.5F;
            player.prevRenderArmPitch = savedRenderArmPitch;
            player.renderArmPitch = savedRenderArmPitch
                    + (savedPitch - savedRenderArmPitch) * 0.5F;
            return;
        }

        player.prevRenderArmYaw = savedPrevRenderArmYaw;
        player.renderArmYaw = savedRenderArmYaw;
        player.prevRenderArmPitch = savedPrevRenderArmPitch;
        player.renderArmPitch = savedRenderArmPitch;
    }

    /** Registers the Silent key rotation on the shared movement-input stack. */
    private static void wrapInput() {
        MovementInputStack.install("SilentLook", MovementInputStack.PRIORITY_MOVEMENT_FIX,
                SilentInput::new);
    }

    private static void unwrapInput() {
        MovementInputStack.uninstall("SilentLook");
    }

    /**
     * One tick's input with the Silent correction applied. The delegate samples the keys
     * against the camera; the aim is already on rotationYaw for the walk, so turning the key
     * vector by camera - aim keeps the direction the player asked for while the keys match
     * the rotation the server was sent.
     */
    private static final class SilentInput extends MovementInput {

        private final MovementInput delegate;

        private SilentInput(MovementInput delegate) {
            this.delegate = delegate;
        }

        @Override
        public void updatePlayerMoveState() {
            delegate.updatePlayerMoveState();
            moveStrafe = delegate.moveStrafe;
            moveForward = delegate.moveForward;
            // Take the fresh key samples. Copying this layer's own flags dated them back to
            // the last tick, so Scaffold's sneak and MoveFix's sneak speed were a tick late.
            jump = delegate.jump;
            sneak = MovementInputStack.isSneakForced()
                    ? MovementInputStack.forcedSneak() : delegate.sneak;
            if (silentWindow) turnKeysOntoAim();
        }

        private void turnKeysOntoAim() {
            // The aim is on the player for this walk, so read it from there: a follow window
            // uses the last sent aim, which can differ from this tick's request.
            EntityPlayerSP player = mc.thePlayer;
            float aim = player == null ? aimYaw : player.rotationYaw;
            MoveFix.correct(this, savedYaw, aim);
        }
    }
}
