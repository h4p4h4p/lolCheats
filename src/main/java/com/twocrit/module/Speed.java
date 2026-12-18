package com.twocrit.module;

import com.twocrit.TwoCrit;
import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.PlayerUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.AxisAlignedBB;
import com.twocrit.util.CombatArbiter;
import com.twocrit.util.MotionArbiter;
import com.twocrit.util.MovementInputStack;
import com.twocrit.util.PacketBus;
import com.twocrit.util.SilentLook;
import net.minecraft.block.Block;
import net.minecraft.block.BlockCarpet;
import net.minecraft.block.BlockFence;
import net.minecraft.block.BlockFenceGate;
import net.minecraft.block.BlockSlab;
import net.minecraft.block.BlockStairs;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.network.play.server.S12PacketEntityVelocity;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MovementInput;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;


public class Speed extends Module {

    public static final String MODE_VANILLA = "Vanilla";
    public static final String MODE_LEGIT_HOP = "Legit Hop";
    public static final String MODE_NCP = "NCP";
    public static final String MODE_45_STRAFE = "45 Strafe";
    public static final String MODE_VULCAN = "Vulcan";
    public static final String MODE_WATCHDOG = "Watchdog";
    public static final String MODE_VERUS = "Verus";
    public static final String MODE_INTAVE = "Intave";
    public static final String MODE_WATCHDOG_YPORT = "Watchdog YPort";
    public static final String MODE_NCP_HCLIP = "NCP hClip";

    // Rise's NCP Y-port Hop: the motion Y its fifth air tick snaps to, and how close the
    // carried motion has to be before the snap applies.
    private static final double WATCHDOG_YPORT_MOTION = -0.09800000190734864D;
    private static final double WATCHDOG_YPORT_TOLERANCE = 0.12D;

    // OpenAdjust's NCP constants, from its NcpSpeedMode.
    private static final double NCP_BASE_SPEED = 0.2873D;
    private static final double NCP_BASE_POTION_STEP = 0.2D;
    private static final double NCP_INITIAL_SPEED = 0.329014D;
    private static final double NCP_INITIAL_POTION_FACTOR = 1.18D;
    private static final double NCP_INITIAL_POTION_BACKOFF = 0.01D;
    private static final double NCP_AIR_KEEP = 0.76D;
    private static final double NCP_AIR_KEEP_FAST = 0.66D;
    private static final double NCP_FRICTION_DIVISOR = 159.0D;
    private static final double NCP_GROUND_BOOST = 1.6D;
    private static final double NCP_CORRECTION_DIVISOR = 1.27D;
    // Its damage boost reads the server's knockback; this is the fall limit it accepts.
    private static final float NCP_DAMAGE_FALL_LIMIT = 2.5F;

    // Moon Client's NCP hClip constants, from its kh speed mode.
    private static final double NCP_HCLIP_DECAY = 158.0D;
    private static final double NCP_HCLIP_CLIP_NO_SPEED = 0.4D;
    private static final double NCP_HCLIP_CLIP_SPEED = 0.45D;

    // New modes are appended: ModeSetting stores the selected index, so inserting one before
    // an existing mode would change the mode an old config loads.
    private final ModeSetting modeSetting = new ModeSetting("Mode",
            new String[]{MODE_VANILLA, MODE_LEGIT_HOP, MODE_NCP, MODE_45_STRAFE, MODE_VULCAN,
                    MODE_WATCHDOG, MODE_VERUS, MODE_INTAVE, MODE_WATCHDOG_YPORT,
                    MODE_NCP_HCLIP}, 0);
    private final SliderSetting speedSetting = new SliderSetting("Speed Multiplier", "Speed", 1.2, 0.5, 5.0, 0.05);
    private final BooleanSetting autoJumpSetting = new BooleanSetting("Auto Jump", true);
    private final BooleanSetting hypixelLowHopSetting =
            new BooleanSetting("Hypixel Low Hop", true);
    private final SliderSetting hypixelSpeedSetting =
            new SliderSetting("Hypixel Speed", 0.33D, 0.2D, 0.6D, 0.01D);
    private final SliderSetting verusSpeedSetting =
            new SliderSetting("Verus Speed", 0.33D, 0.2D, 0.6D, 0.01D);
    // LB's Intave-14: steer without changing the carried speed, plus a tiny ascending
    // boost. No absolute ground speed is written, so Intave's simulation sees the vanilla
    // acceleration it predicts.
    private final BooleanSetting intaveStrafeSetting =
            new BooleanSetting("Intave Strafe", true);
    private final SliderSetting intaveStrengthSetting =
            new SliderSetting("Intave Strength", 0.27D, 0.01D, 0.27D, 0.01D);
    private final BooleanSetting intaveAirBoostSetting =
            new BooleanSetting("Intave Air Boost", "Intave AirBoost", true);
    // SlackOpen's VanillaSpeed settings: an absolute speed in blocks per tick, and whether the
    // air phase keeps the speed it carries instead of being re-strafed to that value.
    private final SliderSetting vanillaSpeedSetting =
            new SliderSetting("Vanilla Speed", 1.0D, 0.0D, 3.0D, 0.01D);
    private final BooleanSetting vanillaGroundSetting =
            new BooleanSetting("Vanilla Only Ground", false);
    // The three settings its NcpSpeedMode exposes.
    private final BooleanSetting ncpFastSetting = new BooleanSetting("Fast", false);
    private final BooleanSetting ncpDamageBoostSetting = new BooleanSetting("Damage Boost", false);
    private final SliderSetting ncpJumpTicksSetting = new SliderSetting("Jump Ticks", 10, 8, 11, 1);
    private final BooleanSetting ncpHclipLowerJumpSetting =
            new BooleanSetting("Lower Jump Motion", "NCP hClip Lower Jump Motion", false);
    private final BooleanSetting ncpHclipFastFallSetting =
            new BooleanSetting("Fast Fall", "NCP hClip Fast Fall", false);

    private final Minecraft mc = Minecraft.getMinecraft();
    private static Speed instance;
    private int ncpPlayerId = -1;
    private int speedAirTicks;
    private int intaveAirTicks;

    // NCP state, mirroring its NcpSpeedState.
    private int ncpOffGroundTicks;
    private double ncpLastDistance;
    private double ncpSpeed;
    private int ncpWaitTicks;
    private int ncpJumpTicks = 10;
    private boolean ncpHclipWasOnGround;
    private boolean ncpHclipAnchored;
    private boolean ncpHclipStartGround;
    private double ncpHclipMoveSpeed;
    private double ncpHclipAnchorX;
    private double ncpHclipAnchorY;
    private double ncpHclipAnchorZ;
    private float ncpHclipEntryFall;
    private boolean ncpDamaged;
    private boolean ncpJumped;
    private boolean ncpJumpRequested;
    private boolean ncpLowHopPinned;
    private volatile Double ncpPendingSpeed;
    // Ticks since the server last corrected our position; its movementPredictor equivalent.
    private volatile int ncpSinceCorrection;

    public Speed() {
        super("Speed", Category.MOVEMENT);
        instance = this;
        settings.add(modeSetting);
        settings.add(speedSetting);
        settings.add(autoJumpSetting);
        settings.add(hypixelLowHopSetting);
        settings.add(hypixelSpeedSetting);
        settings.add(verusSpeedSetting);
        settings.add(intaveStrafeSetting);
        settings.add(intaveStrengthSetting);
        settings.add(intaveAirBoostSetting);
        settings.add(vanillaSpeedSetting);
        settings.add(vanillaGroundSetting);
        settings.add(ncpFastSetting);
        settings.add(ncpDamageBoostSetting);
        settings.add(ncpJumpTicksSetting);
        settings.add(ncpHclipLowerJumpSetting);
        settings.add(ncpHclipFastFallSetting);
        MinecraftForge.EVENT_BUS.register(this);
        PacketBus.subscribe("Speed", PacketBus.Direction.INBOUND, 100, this::onNcpPacket);
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == speedSetting) {
            return !vanilla() && !fortyFiveStrafe() && !legitHop() && !ncp()
                    && !ncpHclip() && !watchdog() && !watchdogYPort() && !verus() && !intave();
        }
        if (setting == autoJumpSetting) {
            return !vanilla() && !legitHop() && !ncp() && !ncpHclip();
        }
        if (setting == hypixelLowHopSetting || setting == hypixelSpeedSetting) {
            return watchdog() || watchdogYPort();
        }
        if (setting == verusSpeedSetting) return verus();
        if (setting == intaveStrengthSetting) return intave() && intaveStrafeSetting.getValue();
        if (setting == intaveStrafeSetting || setting == intaveAirBoostSetting) return intave();
        if (setting == vanillaSpeedSetting || setting == vanillaGroundSetting) {
            return vanilla();
        }
        if (setting == ncpFastSetting || setting == ncpDamageBoostSetting
                || setting == ncpJumpTicksSetting) {
            return ncp();
        }
        if (setting == ncpHclipLowerJumpSetting || setting == ncpHclipFastFallSetting) {
            return ncpHclip();
        }
        return super.isSettingVisible(setting);
    }

    private String mode() {
        return modeSetting.getValue();
    }

    private boolean vanilla() {
        return MODE_VANILLA.equals(mode());
    }

    private boolean legitHop() {
        return MODE_LEGIT_HOP.equals(mode());
    }

    private boolean ncp() {
        return MODE_NCP.equals(mode());
    }

    private boolean ncpHclip() {
        return MODE_NCP_HCLIP.equals(mode());
    }

    private boolean fortyFiveStrafe() {
        return MODE_45_STRAFE.equals(mode());
    }

    private boolean vulcan() {
        return MODE_VULCAN.equals(mode());
    }

    private boolean watchdog() {
        return MODE_WATCHDOG.equals(mode());
    }

    private boolean watchdogYPort() {
        return MODE_WATCHDOG_YPORT.equals(mode());
    }

    /** Rise's NCP Y-port Hop is skipped while Scaffold is enabled. */
    private boolean scaffoldActive() {
        Module scaffold = TwoCrit.INSTANCE.moduleManager.getModule("Scaffold");
        return scaffold != null && scaffold.isEnabled();
    }

    private boolean verus() {
        return MODE_VERUS.equals(mode());
    }

    private boolean intave() {
        return MODE_INTAVE.equals(mode());
    }

    /** Scaffold asks this before it overwrites the walk with its own tower movement. */
    public static boolean isActive() {
        return instance != null && instance.isEnabled();
    }

    /**
     * Declares Speed's claim on the tick before any movement module writes. Flight and LongJump
     * outrank it because they replace the whole tick rather than tune the walk.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onDeclareMotion(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        if (event.player == null || event.player != mc.thePlayer) return;
        if (!isEnabled()) return;
        MotionArbiter.request("Speed", MotionArbiter.PRIORITY_SPEED);
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        if (!isEnabled()) return;

        // Every player entity fires this event; only the local player drives the module.
        EntityPlayer player = event.player;
        if (player == null || player != mc.thePlayer) return;

        if (!ncp()) {
            resetNcp();
        }
        if (!ncpHclip()) {
            resetNcpHclip();
        }
        if (player.capabilities.isFlying || player.isInWater() || player.isInLava()) {
            resetNcp();
            resetNcpHclip();
            return;
        }

        // Another movement module outranks Speed this tick and owns the motion. Start fresh
        // when the tick comes back, so a stale hop speed cannot carry over.
        if (!MotionArbiter.owns("Speed")) {
            resetNcp();
            resetNcpHclip();
            return;
        }

        if (vanilla()) {
            tickVanilla((EntityPlayerSP) player);
            return;
        }

        if (vulcan()) {
            tickVulcan((EntityPlayerSP) player);
            return;
        }

        if (watchdog() || watchdogYPort()) {
            tickWatchdog((EntityPlayerSP) player);
            return;
        }

        if (verus()) {
            tickVerus((EntityPlayerSP) player);
            return;
        }

        if (intave()) {
            tickIntave((EntityPlayerSP) player);
            return;
        }

        if (legitHop()) {
            // Bunny hop off vanilla movement; no strafe override, so sprint jumps keep their momentum.
            if (player.onGround && PlayerUtil.isMoving(player) && !vanillaJumps()) {
                player.jump();
            }
            return;
        }

        if (ncp()) {
            tickNcp((EntityPlayerSP) player);
            return;
        }

        if (ncpHclip()) {
            beginNcpHclip((EntityPlayerSP) player);
            return;
        }

        if (fortyFiveStrafe()) {
            tick45Strafe((EntityPlayerSP) player);
            return;
        }
    }

    /**
     * True when vanilla is about to jump on its own this tick. The player tick runs before the
     * player's update, so the key state read here is the one vanilla will use; a module jump
     * on the same tick would add the sprint boost a second time.
     */
    private boolean vanillaJumps() {
        if (mc.thePlayer == null) return false;
        if (mc.gameSettings != null && mc.gameSettings.keyBindJump.isKeyDown()) return true;
        return mc.thePlayer.movementInput != null && mc.thePlayer.movementInput.jump;
    }

    // ---- Vanilla: SlackOpen's VanillaSpeed ---------------------------------

    /**
     * SlackOpen's Vanilla speed. On the ground it jumps and strafes to Vanilla Speed, then
     * re-strafes to the speed already carried so a direction change keeps that speed. With
     * Vanilla Only Ground off the custom speed is written in the air as well; with it on the
     * air keeps only the speed it already had. Standing still clears the horizontal motion.
     *
     * <p>Its Jump Fix, on by default, drops vanilla's own jump on the tick the module jumps;
     * skipping the module jump when the key is down gives the same single jump here.</p>
     */
    private void tickVanilla(EntityPlayerSP player) {
        double speed = vanillaSpeedSetting.getValue();

        if (player.onGround && PlayerUtil.isMoving(player)) {
            if (!vanillaJumps()) player.jump();
            PlayerUtil.strafe(player, speed);
        }

        if (PlayerUtil.isMoving(player)) {
            // Its no-arg strafe(): the speed already carried, redirected to the input.
            PlayerUtil.strafe(player, Math.hypot(player.motionX, player.motionZ));
            if (!vanillaGroundSetting.getValue()) {
                PlayerUtil.strafe(player, speed);
            }
        } else {
            // Its resetMotion(false): standing still clears X and Z, and keeps the fall.
            player.motionX = 0.0D;
            player.motionZ = 0.0D;
        }
    }

    // ---- Vulcan: one ground boost, no air strafe --------------------------

    /**
     * A single ground boost with Auto Jump, and nothing in the air. Re-strafing to a decaying
     * speed every airborne tick is what Vulcan's Strafe check and its air-friction prediction
     * look for; here the boost exists only on the ground tick, the tick that carries the jump,
     * and the air phase is vanilla's own motion, so that prediction is not contradicted.
     * Ground strafing is the part Vulcan's buffer does not build on, which is why the speed is
     * spent there.
     */
    private void tickVulcan(EntityPlayerSP player) {
        if (!PlayerUtil.isMoving(player) || player.isSneaking()) return;
        if (!player.onGround) return;

        if (autoJumpSetting.getValue()) player.jump();
        PlayerUtil.strafe(player, 0.28D * speedSetting.getValue());
    }

    // ---- Watchdog: low-hop with the carried air speed ----------------------

    /**
     * The Watchdog mode's low hop. The ground tick jumps and strafes to the configured speed;
     * air tick 1 restores that speed and uses Rise's Low Strafe vertical profile instead of a
     * single fourth-tick cut: +0.057, then -0.1309 and -0.2, then the tick-six glide. This is
     * still the conservative single-jump shape, not a packet bypass.
     */
    private void tickWatchdog(EntityPlayerSP player) {
        if (player.onGround) {
            speedAirTicks = 0;
            if (!PlayerUtil.isMoving(player)) return;
            if (autoJumpSetting.getValue() && !vanillaJumps()) player.jump();
            PlayerUtil.strafe(player, hypixelSpeedSetting.getValue());
            return;
        }

        speedAirTicks++;
        if (hypixelLowHopSetting.getValue()) {
            if (watchdog()) {
                applyWatchdogLowHop(player);
            } else if (speedAirTicks == 4 && player.motionY > 0.0D) {
                // Watchdog YPort keeps its single pre-snap cut; its fifth-tick snap below is
                // the vertical adjustment for that mode.
                player.motionY = Math.max(player.motionY - 0.13D, -0.2D);
            }
        }
        // Rise's NCP Y-port Hop: on the fifth air tick, snap the carried motion to the normal
        // falling value when it is still near it, so the hop ends where the server expects.
        if (watchdogYPort() && speedAirTicks == 5 && !scaffoldActive()
                && Math.abs(player.motionY - WATCHDOG_YPORT_MOTION) < WATCHDOG_YPORT_TOLERANCE) {
            player.motionY = WATCHDOG_YPORT_MOTION;
        }
        if (PlayerUtil.isMoving(player)) {
            double speed = Math.hypot(player.motionX, player.motionZ);
            // Rise's Low Strafe refreshes the hop on its first air tick; without this the
            // mode starts decaying from the post-jump speed immediately.
            if (watchdog() && speedAirTicks == 1) {
                speed = Math.max(speed, hypixelSpeedSetting.getValue());
            }
            PlayerUtil.strafe(player, speed);
        }
    }

    /** Rise's Low Strafe vertical profile: lift, two cuts, then the tick-six glide. */
    private void applyWatchdogLowHop(EntityPlayerSP player) {
        if (speedAirTicks == 1) {
            player.motionY += 0.057D;
        } else if (speedAirTicks == 3) {
            player.motionY -= 0.1309D;
        } else if (speedAirTicks == 4) {
            player.motionY -= 0.2D;
        } else if (speedAirTicks == 6 && player.motionY < 0.0D && !scaffoldActive()) {
            player.motionY += 0.075D;
        }
    }

    // ---- Verus: ground hop, no air acceleration ---------------------------

    /**
     * Verus' hop. The speed is spent on the ground tick and the air keeps only the motion it
     * already carries, so the server sees a normal friction curve instead of a per-tick air
     * speed write. Exact Verus tuning is server-version specific; the two sliders expose the
     * only values this conservative shape needs.
     */
    private void tickVerus(EntityPlayerSP player) {
        if (player.onGround) {
            speedAirTicks = 0;
            if (!PlayerUtil.isMoving(player)) return;
            if (autoJumpSetting.getValue() && !vanillaJumps()) player.jump();
            PlayerUtil.strafe(player, verusSpeedSetting.getValue());
            return;
        }

        speedAirTicks++;
        if (PlayerUtil.isMoving(player)) {
            PlayerUtil.strafe(player, Math.hypot(player.motionX, player.motionZ));
        }
    }

    // ---- Intave-14: vanilla motion with redirect-only strafe -----------------

    /**
     * LiquidBounce's Intave-14 shape. Intave 14 simulates vanilla physics, so writing an
     * absolute ground speed or an abrupt air boost is what its movement check sees as an
     * invalid acceleration. This mode leaves the vanilla sprint-jump in place: it jumps on
     * the ground, redirects the carried motion toward the input on the ground and on air
     * tick 11, and adds only a 0.075% horizontal gain per ascending sprint tick.
     */
    private void tickIntave(EntityPlayerSP player) {
        intaveAirTicks = player.onGround ? 0 : intaveAirTicks + 1;

        boolean sprinting = player.isSprinting();
        if (player.onGround && PlayerUtil.isMoving(player)
                && autoJumpSetting.getValue() && !vanillaJumps()) {
            player.jump();
        }

        // LB applies its strafe while sprinting on the ground or at air tick 11.
        if (intaveStrafeSetting.getValue() && sprinting
                && (player.onGround || intaveAirTicks == 11)) {
            redirectMotion(player, intaveStrengthSetting.getValue());
        }

        // LB's AirBoost: 1 + BOOST_CONSTANT * 0.25 (0.003 * 0.25 = 1.00075) while ascending.
        if (intaveAirBoostSetting.getValue() && sprinting && player.motionY > 0.003D) {
            player.motionX *= 1.00075D;
            player.motionZ *= 1.00075D;
        }
    }

    /**
     * LB's {@code withStrafe(strength)}: blends the horizontal motion toward the input
     * direction and re-applies the magnitude it already carried, so steering never adds speed.
     */
    private static void redirectMotion(EntityPlayerSP player, double strength) {
        double speed = Math.hypot(player.motionX, player.motionZ);
        if (speed < 1.0E-4D) return;

        float yaw = player.rotationYaw;
        if (player.moveForward > 0.0F) {
            if (player.moveStrafing > 0.0F) yaw -= 45.0F;
            else if (player.moveStrafing < 0.0F) yaw += 45.0F;
        } else if (player.moveForward < 0.0F) {
            yaw += 180.0F;
            if (player.moveStrafing > 0.0F) yaw += 45.0F;
            else if (player.moveStrafing < 0.0F) yaw -= 45.0F;
        } else if (player.moveStrafing > 0.0F) {
            yaw -= 90.0F;
        } else if (player.moveStrafing < 0.0F) {
            yaw += 90.0F;
        } else {
            return;
        }

        double radians = Math.toRadians(yaw);
        double desiredX = -Math.sin(radians);
        double desiredZ = Math.cos(radians);

        double currentX = player.motionX / speed;
        double currentZ = player.motionZ / speed;
        double blendedX = currentX + (desiredX - currentX) * strength;
        double blendedZ = currentZ + (desiredZ - currentZ) * strength;
        double length = Math.hypot(blendedX, blendedZ);
        if (length < 1.0E-4D) return;

        player.motionX = blendedX / length * speed;
        player.motionZ = blendedZ / length * speed;
    }

    // ---- 45 Strafe: Augustus's FortyFiveDegreeSpeedMode -------------------

    /**
     * Augustus's 45Degree mode. The server is given the camera's yaw while the player is on
     * the ground, then a yaw 45 degrees to the side of the walk for every airborne tick, and
     * the camera's own yaw again as soon as the player lands. The walk itself is untouched:
     * only the rotation in the movement packet is offset, so the server reads a diagonal
     * under a straight-line walk, which is the allowance the mode spends. It is a silent aim
     * like Aura's, so the view never turns; landing is the snap back.
     */
    private void tick45Strafe(EntityPlayerSP player) {
        if (mc.currentScreen != null) return;
        if (!PlayerUtil.isMoving(player) || player.isSneaking()) return;

        if (player.onGround) {
            if (autoJumpSetting.getValue() && !vanillaJumps()) {
                player.jump();
            }
            return;
        }

        // Its strafe sign: the side key being held, or one fixed side when walking straight.
        int strafe = (mc.gameSettings.keyBindLeft.isKeyDown() ? 1 : 0)
                - (mc.gameSettings.keyBindRight.isKeyDown() ? 1 : 0);
        int sign = strafe != 0 ? strafe : 1;
        SilentLook.request("Speed", CombatArbiter.PRIORITY_MOVEMENT,
                player.rotationYaw - 45.0F * sign, player.rotationPitch);
    }

    // ---- NCP: OpenAdjust's NcpSpeedMode -------------------------------------

    /**
     * One NCP tick, in the order its {@code update} runs it.
     *
     * <p>Its version is called from a post-{@code moveFlying} event, i.e. after vanilla has
     * folded the input into the motion and before the move. Forge 1.8.9 has no such event, so
     * the motion is written here, before the player update, and the input layer below keeps
     * vanilla from adding its own acceleration on top. The result is the same final motion,
     * with one caveat: the direction comes from the held keys rather than from the copy
     * vanilla has just computed.</p>
     */
    private void tickNcp(EntityPlayerSP player) {
        updateNcpState(player);

        boolean inWeb = mc.theWorld != null && mc.theWorld.getBlockState(
                new BlockPos(player.posX, player.posY, player.posZ)).getBlock() == Blocks.web;
        if (inWeb || player.isOnLadder()) {
            // No NCP motion this tick, so do not install the layer that would zero vanilla
            // input either; the player keeps ordinary movement in webs and on ladders.
            resetNcp();
            return;
        }
        installNcpInput();

        if (!ncpMoving()) {
            resetNcp();
            if (player.motionX != 0.0D || player.motionZ != 0.0D) {
                // Keep the old motion over void, but stop at an edge with support ahead.
                boolean overVoid = isOverVoid(player);
                double multiplier = overVoid ? 1.0D : 0.0D;
                if (!overVoid && hasSupportAhead(player)) ncpJumped = true;
                player.motionX *= multiplier;
                player.motionZ *= multiplier;
            }
            return;
        }
        if (waitAfterCorrection(player)) return;
        updateNcpHop(player);
        if (ncpPendingSpeed != null) {
            ncpStrafe(player, ncpPendingSpeed);
            ncpPendingSpeed = null;
        }
        if (ncpJumped) return;
        if (ncpJumpTicks == 11) ncpLowHopPinned = true;
        applyNcpLowHop(player);
    }

    // ---- NCP hClip: Moon Client's kh speed mode ---------------------------

    /**
     * Moon's NCP hClip. On the ground it moves the player 0.4 (0.45 with Speed) forward
     * through the free space, sends the resulting position, jumps, and starts at its
     * ground speed. In the air it keeps the first speed, then loses a 158th of it each tick
     * down to NoCheatPlus's base. It has no auto-jump setting: the ground branch always
     * jumps. Lower Jump Motion and Fast Fall are the two switches Moon shares with NCP.
     */
    private void beginNcpHclip(EntityPlayerSP player) {
        ncpHclipAnchored = false;
        if (player.isDead || player.getHealth() <= 0.0F) {
            uninstallNcpInput();
            return;
        }
        if (!ncpMoving()) {
            ncpHclipMoveSpeed = 0.0D;
            player.motionX = 0.0D;
            player.motionZ = 0.0D;
            uninstallNcpInput();
            return;
        }
        installHclipInput();

        ncpHclipAnchorX = player.posX;
        ncpHclipAnchorY = player.posY;
        ncpHclipAnchorZ = player.posZ;
        ncpHclipStartGround = player.onGround;
        ncpHclipEntryFall = player.fallDistance;
        // Let vanilla run gravity into motionY, but discard its horizontal travel and put the
        // body back at the anchor at END. That is the same place Moon's move event writes.
        player.motionX = 0.0D;
        player.motionZ = 0.0D;
        ncpHclipAnchored = true;
    }

    /**
     * hClip runs at END, after vanilla has applied gravity and before the C03 is built. This
     * lets it write the movement delta directly, like Moon's move event, so ground friction
     * does not eat the configured clip and hop speed.
     */
    @SubscribeEvent
    public void onPlayerTickEnd(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (event.player == null || event.player != mc.thePlayer) return;
        if (!ncpHclipAnchored) return;
        ncpHclipAnchored = false;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null) {
            uninstallNcpInput();
            return;
        }
        if (!isEnabled() || !ncpHclip()) return;

        double vertical = player.motionY;
        player.setPosition(ncpHclipAnchorX, ncpHclipAnchorY, ncpHclipAnchorZ);
        player.fallDistance = ncpHclipEntryFall;
        player.motionX = 0.0D;
        player.motionY = vertical;
        player.motionZ = 0.0D;
        player.onGround = ncpHclipStartGround;
        applyNcpHclip(player, ncpHclipStartGround);
        player.moveEntity(player.motionX, player.motionY, player.motionZ);
    }

    private void applyNcpHclip(EntityPlayerSP player, boolean grounded) {
        boolean speedPotion = player.isPotionActive(Potion.moveSpeed);

        if (grounded) {
            clipNcpHclip(player,
                    speedPotion ? NCP_HCLIP_CLIP_SPEED : NCP_HCLIP_CLIP_NO_SPEED);

            double jump = ncpHclipLowerJumpSetting.getValue() && !jumpKeyDown()
                    ? 0.4D : 0.42D;
            if (player.isPotionActive(Potion.jump)) {
                jump += (player.getActivePotionEffect(Potion.jump).getAmplifier() + 1)
                        * 0.101D;
            }
            player.motionY = jump;

            ncpHclipMoveSpeed = (speedPotion ? 0.4D : 0.3D)
                    * (speedPotion ? 2.08D : 2.14D);
            ncpHclipWasOnGround = true;
        } else {
            if (ncpHclipWasOnGround) {
                ncpHclipMoveSpeed = speedPotion ? 0.55D : 0.4D;
                ncpHclipWasOnGround = false;
            }
            ncpHclipMoveSpeed = Math.max(
                    ncpHclipMoveSpeed - ncpHclipMoveSpeed / NCP_HCLIP_DECAY,
                    ncpHclipBaseSpeed(player));
            if (ncpHclipFastFallSetting.getValue() && !jumpKeyDown()
                    && player.motionY < 0.1D && player.motionY > -0.25D
                    && player.fallDistance < 0.1F) {
                player.motionY -= 0.055D;
            }
        }

        ncpHclipStrafe(player, ncpHclipMoveSpeed);
    }

    /**
     * Moon's p(): move forward only when the target box is free. It sends the position even
     * when the move is blocked, because the packet is outside that helper in Moon's handler.
     */
    private void clipNcpHclip(EntityPlayerSP player, double distance) {
        if (!player.isCollidedHorizontally) {
            double angle = ncpHclipAngle(player);
            double dx = -Math.sin(angle) * distance;
            double dz = Math.cos(angle) * distance;
            AxisAlignedBB target = player.getEntityBoundingBox().offset(dx, 0.0D, dz);
            if (player.worldObj.getCollidingBoundingBoxes(player, target).isEmpty()) {
                player.setPosition(player.posX + dx, player.posY, player.posZ + dz);
            }
        }
        if (mc.getNetHandler() != null) {
            mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C04PacketPlayerPosition(
                    player.posX, player.posY, player.posZ, player.onGround));
        }
    }

    private double ncpHclipBaseSpeed(EntityPlayer player) {
        double base = NCP_BASE_SPEED;
        PotionEffect effect = player.getActivePotionEffect(Potion.moveSpeed);
        if (effect != null) {
            base *= 1.0D + NCP_BASE_POTION_STEP * effect.getAmplifier();
        }
        return base;
    }

    /** Moon's adi.Fd(): the input direction as radians, with the player's view yaw. */
    private float ncpHclipAngle(EntityPlayerSP player) {
        float forward = ncpForward();
        float strafe = ncpStrafeInput();
        float yaw = player.rotationYaw;
        float offset = forward < 0.0F ? -45.0F : forward == 0.0F ? 90.0F : 45.0F;
        if (forward < 0.0F) yaw += 180.0F;
        if (strafe < 0.0F) yaw += offset;
        if (strafe > 0.0F) yaw -= offset;
        return (float) Math.toRadians(yaw);
    }

    private void ncpHclipStrafe(EntityPlayerSP player, double speed) {
        double angle = ncpHclipAngle(player);
        player.motionX = -Math.sin(angle) * speed;
        player.motionZ = Math.cos(angle) * speed;
    }

    private boolean jumpKeyDown() {
        return mc.gameSettings.keyBindJump.isKeyDown();
    }

    /** Its patched EntityPlayer fields, rebuilt from the position delta vanilla already keeps. */
    private void updateNcpState(EntityPlayerSP player) {
        if (player.onGround) {
            ncpOffGroundTicks = 0;
        } else {
            ncpOffGroundTicks++;
        }
        double dx = player.posX - player.prevPosX;
        double dz = player.posZ - player.prevPosZ;
        ncpLastDistance = Math.sqrt(dx * dx + dz * dz);
        ncpSinceCorrection++;
    }

    private boolean waitAfterCorrection(EntityPlayerSP player) {
        if (ncpSinceCorrection >= 4 || player.isCollidedHorizontally) {
            ncpWaitTicks = 0;
            return false;
        }
        if (!player.onGround) return true;
        if (ncpSinceCorrection < 3) return true;
        if (ncpWaitTicks++ < 2) {
            ncpStrafe(player, ncpBaseSpeed(player) / NCP_CORRECTION_DIVISOR);
            return true;
        }
        return false;
    }

    private void updateNcpHop(EntityPlayerSP player) {
        double base = ncpBaseSpeed(player);
        double initial = player.isPotionActive(Potion.moveSpeed)
                ? base * NCP_INITIAL_POTION_FACTOR - NCP_INITIAL_POTION_BACKOFF
                : NCP_INITIAL_SPEED;

        if (ncpOffGroundTicks == 0) {
            if (ncpMoving()) {
                if (!ncpDamaged) {
                    ncpDamaged = true;
                    ncpSpeed = initial;
                }
                ncpJumped = false;
                if (ncpJumpRequested) {
                    player.jump();
                    ncpJumpRequested = false;
                } else if (player.motionY <= 0.0D) {
                    player.jump();
                }
                ncpLowHopPinned = ncpJumped || ncpSinceCorrection < 41;
                ncpSpeed *= NCP_GROUND_BOOST;
                ncpJumpTicks = (int) Math.round(ncpJumpTicksSetting.getValue());
            }
        } else if (ncpOffGroundTicks == 1) {
            double keep = ncpFastSetting.getValue() ? NCP_AIR_KEEP_FAST : NCP_AIR_KEEP;
            ncpSpeed -= keep * (ncpSpeed - base);
            ncpDamaged = false;
        } else {
            // Its hop decays from the distance actually travelled last tick, not from the
            // speed it wrote, which is what keeps the curve inside NCP's envelope.
            ncpSpeed = ncpLastDistance - ncpLastDistance / NCP_FRICTION_DIVISOR;
        }
        ncpSpeed = Math.max(ncpSpeed, base);
        ncpStrafe(player, ncpSpeed);
    }

    private void applyNcpLowHop(EntityPlayerSP player) {
        if (ncpJumpRequested) {
            if (ncpOffGroundTicks >= 7) ncpLowHopPinned = false;
            return;
        }
        if (mc.theWorld != null) {
            BlockPos pos = new BlockPos(player.posX + 0.5D, player.posY + 0.5D, player.posZ + 0.5D);
            Block below = mc.theWorld.getBlockState(pos.down()).getBlock();
            if (mc.theWorld.getBlockState(pos).getBlock() instanceof BlockCarpet
                    && (below instanceof BlockFenceGate || below instanceof BlockFence)) {
                // A carpet over a fence is a full block to NCP, so the hop must not be cut.
                ncpLowHopPinned = true;
                return;
            }
        }
        double previousY = player.motionY;
        adjustNcpJumpMotion(player);
        if (player.motionY >= 0.0D) return;
        // Cutting the hop into a partial block would flag the descent; keep vanilla's motion
        // and pin the rest of the hop instead.
        if (collidesWithPartial(player.getEntityBoundingBox().addCoord(0.0D, player.motionY, 0.0D))) {
            player.motionY = previousY;
            ncpLowHopPinned = true;
        }
    }

    private void adjustNcpJumpMotion(EntityPlayerSP player) {
        if (ncpLowHopPinned) return;
        if (player.isPotionActive(Potion.jump)) {
            int halfLevel = (player.getActivePotionEffect(Potion.jump).getAmplifier() + 1) / 2;
            int tick = ncpOffGroundTicks - halfLevel;
            if (tick == 5) player.motionY -= 0.175D;
            else if (tick == 7 && halfLevel >= 2) player.motionY -= 0.15D;
            return;
        }
        switch (ncpJumpTicks) {
            case 8:
                if (ncpOffGroundTicks == 1) player.motionY += 0.0569D;
                else if (ncpOffGroundTicks == 3) player.motionY -= 0.1309D;
                else if (ncpOffGroundTicks == 4) player.motionY -= 0.2D;
                break;
            case 9:
                if (ncpOffGroundTicks == 5) player.motionY -= 0.175D;
                break;
            case 10:
                if (ncpOffGroundTicks == 5) player.motionY -= 0.075D;
                break;
            default:
                // 11 has no entry: the pin at the top of the tick keeps that hop level.
                break;
        }
    }

    private double ncpBaseSpeed(EntityPlayer player) {
        double base = NCP_BASE_SPEED;
        PotionEffect effect = player.getActivePotionEffect(Potion.moveSpeed);
        if (effect != null) {
            base *= 1.0D + NCP_BASE_POTION_STEP * (effect.getAmplifier() + 1);
        }
        return base;
    }

    /** Its strafe: absolute motion from the held keys, along the rotation NCP will see. */
    private void ncpStrafe(EntityPlayer player, double speed) {
        float forward = ncpForward();
        float strafe = ncpStrafeInput();
        if (forward == 0.0F && strafe == 0.0F) {
            player.motionX = 0.0D;
            player.motionZ = 0.0D;
            return;
        }
        // Its RenderRotationTracker yaw: the rotation the server will receive, so the motion
        // lines up with what NCP compares it to.
        float yaw = SilentLook.isRequested() ? SilentLook.sentAimYaw() : player.rotationYaw;
        if (forward < 0.0F) yaw += 180.0F;
        float offset = forward < 0.0F ? -45.0F : forward > 0.0F ? 45.0F : 90.0F;
        if (strafe > 0.0F) yaw -= offset;
        if (strafe < 0.0F) yaw += offset;
        double radians = Math.toRadians(yaw);
        player.motionX = -Math.sin(radians) * speed;
        player.motionZ = Math.cos(radians) * speed;
    }

    private boolean ncpMoving() {
        return ncpForward() != 0.0F || ncpStrafeInput() != 0.0F;
    }

    private float ncpForward() {
        return (mc.gameSettings.keyBindForward.isKeyDown() ? 1.0F : 0.0F)
                - (mc.gameSettings.keyBindBack.isKeyDown() ? 1.0F : 0.0F);
    }

    private float ncpStrafeInput() {
        return (mc.gameSettings.keyBindLeft.isKeyDown() ? 1.0F : 0.0F)
                - (mc.gameSettings.keyBindRight.isKeyDown() ? 1.0F : 0.0F);
    }

    /** Marks the input as ours for this tick so vanilla adds no movement of its own. */
    private void installNcpInput() {
        MovementInputStack.install("Speed", MovementInputStack.PRIORITY_SPEED, NcpInput::new);
    }

    /** hClip writes its own jump; vanilla must not add a sprint jump on top. */
    private void installHclipInput() {
        MovementInputStack.install("Speed", MovementInputStack.PRIORITY_SPEED, HclipInput::new);
    }

    private void uninstallNcpInput() {
        MovementInputStack.uninstall("Speed");
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        uninstallNcpInput();
        // The zeroed layer left EntityPlayerSP's own fields at zero for this tick. Put the
        // real keys back so modules reading them at the next tick's start see the movement.
        EntityPlayerSP player = mc.thePlayer;
        if (player != null && isEnabled() && (ncp() || ncpHclip())) {
            player.moveForward = ncpForward();
            player.moveStrafing = ncpStrafeInput();
        }
    }

    private static final class NcpInput extends MovementInput {

        private final MovementInput delegate;

        private NcpInput(MovementInput delegate) {
            this.delegate = delegate;
        }

        @Override
        public void updatePlayerMoveState() {
            delegate.updatePlayerMoveState();
            this.moveForward = 0.0F;
            this.moveStrafe = 0.0F;
            this.jump = delegate.jump;
            this.sneak = delegate.sneak;
        }
    }

    private static final class HclipInput extends MovementInput {

        private final MovementInput delegate;

        private HclipInput(MovementInput delegate) {
            this.delegate = delegate;
        }

        @Override
        public void updatePlayerMoveState() {
            delegate.updatePlayerMoveState();
            this.moveForward = 0.0F;
            this.moveStrafe = 0.0F;
            this.jump = false;
            this.sneak = delegate.sneak;
        }
    }

    private boolean hasSupportAhead(EntityPlayer player) {
        if (mc.theWorld == null) return false;
        double distance = Math.max(0.5D, Math.hypot(player.motionX, player.motionZ));
        double radians = Math.atan2(-player.motionX, player.motionZ);
        double x = -Math.sin(radians) * distance + player.posX;
        double z = Math.cos(radians) * distance + player.posZ;
        AxisAlignedBB box = new AxisAlignedBB(x - 0.3D, player.posY - 0.5D, z - 0.3D,
                x + 0.3D, player.posY, z + 0.3D);
        return !mc.theWorld.getCollidingBoundingBoxes(player, box).isEmpty();
    }

    private boolean isOverVoid(EntityPlayer player) {
        if (mc.theWorld == null) return false;
        return mc.theWorld.getCollidingBoundingBoxes(player,
                player.getEntityBoundingBox().offset(0.0D, -4.0D, 0.0D)).isEmpty();
    }

    /** True when the swept box touches a stair, slab, snow layer or carpet. */
    private boolean collidesWithPartial(AxisAlignedBB box) {
        if (mc.theWorld == null) return false;
        BlockPos min = new BlockPos(box.minX, box.minY, box.minZ);
        BlockPos max = new BlockPos(box.maxX, box.maxY, box.maxZ);
        for (BlockPos pos : BlockPos.getAllInBox(min, max)) {
            IBlockState state = mc.theWorld.getBlockState(pos);
            Block block = state.getBlock();
            boolean partial = block instanceof BlockStairs
                    || (block instanceof BlockSlab && !((BlockSlab) block).isDouble())
                    || block == Blocks.snow_layer || block == Blocks.carpet;
            if (partial && block.getCollisionBoundingBox(mc.theWorld, pos, state) != null) {
                return true;
            }
        }
        return false;
    }

    private void resetNcp() {
        ncpDamaged = false;
        ncpSpeed = 0.0D;
        ncpWaitTicks = 0;
        ncpPendingSpeed = null;
    }

    private void resetNcpHclip() {
        ncpHclipWasOnGround = false;
        ncpHclipAnchored = false;
        ncpHclipStartGround = false;
        ncpHclipMoveSpeed = 0.0D;
    }

    /**
     * Its damage boost: a knockback while already airborne is turned into the hop's next
     * speed instead of being applied as velocity. Its 11-tick fall simulation is not ported,
     * so only the conditions it can check up front are used here.
     *
     * <p>This is a PacketBus listener at priority 100, above AntiKnockback's 0, so the
     * boost sees and cancels the server's knockback before AntiKnockback scales it.</p>
     */
    private void onNcpPacket(PacketBus.Event event) {
        if (!isEnabled() || !ncp()) return;
        Packet msg = event.packet();
        int id = ncpPlayerId;
        if (id < 0 && mc.thePlayer != null) {
            id = mc.thePlayer.getEntityId();
            ncpPlayerId = id;
        }
        if (msg instanceof S08PacketPlayerPosLook) {
            ncpSinceCorrection = 0;
        } else if (msg instanceof S12PacketEntityVelocity) {
            S12PacketEntityVelocity packet = (S12PacketEntityVelocity) msg;
            if (ncpDamageBoostSetting.getValue() && id >= 0
                    && packet.getEntityID() == id && mc.thePlayer != null
                    && ncpOffGroundTicks >= 2
                    && mc.thePlayer.fallDistance <= NCP_DAMAGE_FALL_LIMIT
                    && ncpSinceCorrection >= 61 && ncpPendingSpeed == null) {
                ncpPendingSpeed = Math.hypot(packet.getMotionX() / 8000.0D,
                        packet.getMotionZ() / 8000.0D);
                event.replace(new S12PacketEntityVelocity(id, 0, 0, 0));
            }
        }
    }

    @Override
    public String getTag() {
        if (vanilla()) return MODE_VANILLA;
        if (watchdog()) return MODE_WATCHDOG;
        if (watchdogYPort()) return MODE_WATCHDOG_YPORT;
        if (verus()) return MODE_VERUS;
        if (intave()) return MODE_INTAVE;
        if (ncp()) return MODE_NCP;
        if (ncpHclip()) return MODE_NCP_HCLIP;
        if (fortyFiveStrafe()) return MODE_45_STRAFE;
        if (legitHop()) return MODE_LEGIT_HOP;
        if (vulcan()) return MODE_VULCAN;
        double value = speedSetting.getValue();
        return (Math.round(value * 100.0) / 100.0) + "x";
    }

    @Override
    public void onEnable() {
        ncpSinceCorrection = 0;
        speedAirTicks = 0;
        intaveAirTicks = 0;
        resetNcp();
        resetNcpHclip();
    }

    @Override
    public void onDisable() {
        resetNcp();
        resetNcpHclip();
        speedAirTicks = 0;
        intaveAirTicks = 0;
        uninstallNcpInput();
    }

}
