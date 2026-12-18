package com.twocrit.module;

import com.twocrit.command.CommandManager;
import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.MovementInputStack;
import com.twocrit.util.PacketBus;
import com.twocrit.util.MotionArbiter;
import com.twocrit.util.PacketHoldCoordinator;
import com.twocrit.util.TimerArbiter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.network.play.server.S12PacketEntityVelocity;
import net.minecraft.potion.Potion;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MovementInput;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * Creative-style flight without touching the allowFlying capability.
 *
 * <p>Vanilla mode sets isFlying so vanilla uses its flying movement branch: jump ascends,
 * sneak descends, and the fly speed from the player's capabilities drives horizontal
 * movement. Vertical motion is cleared every tick so the player hovers when no key is held.
 * Re-applying it each tick matters because vanilla clears isFlying when a flying player
 * touches the ground.</p>
 *
 * <p>Packet mode never touches the capability. It replaces the tick's movement with its own
 * motion and lets vanilla send that position, so the server sees a normal player moving
 * without gravity. A ground-flagged position packet is mixed in so the server keeps seeing a
 * grounded player instead of a long airborne streak.</p>
 *
 * <p>Rewound is LiquidBounce's FlyRewound port for rewound.cc. A grounded start sends the
 * fall-damage ritual (climb-and-return position packets 0.425 apart) and then, with Wait Until
 * Damage on, keeps the fly off until the server's health update shows the damage landed, so
 * the hit and its knockback happen first. Only then does it stage 0.3 of NoCheatPlus's base
 * speed, a 0.3999 lift at
 * 2.149 times the current speed, and the fly itself at Speed times the base. From there the
 * horizontal speed loses a Decay-th of itself each tick, the vertical motion is cleared, and
 * the player is nudged 1.0E-14 down unless the feet are already within 1.0E-4 of ground. An
 * airborne start skips the ritual and begins at the fly speed. A server set-back resets the
 * speed, inbound entity velocity is cancelled once the fly is moving, and the Timer setting
 * adds LiquidBounce's 1.0766 base rate with a short Boost Timer ramp
 * over Boost Ticks. Horizontal movement is the raw input direction and sneak is suppressed.</p>
 *
 * <p>Vulcan is the current Rise 6.9.95 Vulcan 2 behaviour: outgoing movement packets are held
 * for a rolling 25 seconds, while the local player glides at Rise's slow-fall motion and 0.2
 * strafe. The server therefore keeps seeing the position from before the hold while the client
 * crosses the gap; when each packet's hold expires it is released in order. The hold is a
 * movement desync, not upward flight: jump before enabling it to get airborne.</p>
 *
 * <p>NCP is our NCP flight family: Rise 6.9.95's Old and Latest NCP plus CrossSine's Old NCP 2,
 * ported into a single mode. Old NCP is
 * OldNCPMode: a SurvivalFly glide that clears the vertical motion every tick, nudges the
 * outgoing packet's Y just above the feet, and moves at NoCheatPlus's own allowed horizontal
 * distance. Old NCP 2 is CrossSine's packet burst: 65 pairs of 0.049-step position packets and
 * a final 0.1 raised ground packet, then a 0.0-1.0 downward motion that keeps the current
 * horizontal speed and marks every outgoing movement packet as on ground. Latest NCP is
 * LatestNCPMode with its Normal and Clip submodes. Normal jumps once,
 * then decays a 9.0 start speed by 0.935 each tick with a 0.025 lift; Clip is Rise's
 * under-block clip, which sends the 0.1 descent once and boosts 10.0 then 9.6 on the two
 * ticks after it. Clip drops the game timer to 0.4 for the tick of the clip packet and for
 * each boost, the way Rise writes it once per tick, so the rest of the time runs at normal
 * speed. None of them sets allowFlying; only Old NCP 2 spoofs the ground flag. Every
 * NCP strafe stops at NoCheatPlus's own allowance, because the burst speeds Rise writes into
 * the motion are distances the server refuses and sets the player back for.</p>
 */
public class Flight extends Module implements PacketHoldCoordinator.Holder {

    public static final String MODE_VANILLA = "Vanilla";
    public static final String MODE_PACKET = "Packet";
    public static final String MODE_REWOUND = "Rewound";
    public static final String MODE_VULCAN = "Vulcan";
    public static final String MODE_NCP = "NCP";

    // Every fourth tick carries the grounded flag; every tick would look like a stuck
    // onGround value next to the real movement packet.
    private static final int SPOOF_INTERVAL = 4;
    private static final double START_CLIP = 0.5D;

    // LiquidBounce FlyRewound's staged fly.
    private static final double REWOUND_LIFT = 0.3999D;
    private static final double REWOUND_LIFT_SPEED = 2.149D;
    private static final double REWOUND_DAMAGE_OFFSET = 0.425D;
    private static final double REWOUND_DAMAGE_DEPTH = 3.0D;
    private static final double REWOUND_GROUND_EPSILON = 1.0E-4D;
    private static final double REWOUND_GROUND_NUDGE = 1.0E-14D;
    /** Ticks the ritual gets before the fly stops waiting for the damage and starts anyway. */
    private static final int REWOUND_DAMAGE_TIMEOUT = 40;
    private static final float REWOUND_TIMER_BASE = 1.0766F;
    private static final String REWOUND_INPUT = "Flight.rewound";
    private static final double NCP_BASE_MOVE_SPEED = 0.2873D;

    // Rise 6.9.95 Vulcan2Mode: 25 s packet hold, 0.2 strafe, and this exact fall pattern.
    private static final long VULCAN_HOLD_MILLIS = 25000L;
    private static final double VULCAN_STRAFE_SPEED = 0.2D;
    private static final double VULCAN_SLOW_FALL = -0.09701D;
    private static final double VULCAN_FAST_FALL = -0.15D;
    private static final double VULCAN_DIAGONAL_GROUND = 0.0026000750109401644D;
    private static final double VULCAN_DIAGONAL_AIR = 5.199896488849598E-4D;

    // LiquidBounce's Fly caps its stride force at 0.1 of the horizontal movement speed.
    private static final float STRIDE_FORCE_CAP = 0.1F;

    // Settings dropdowns: each mode's rows are folded into a few named categories so the
    // module opens as a short list instead of a page of sliders.
    private static final String REWOUND_GROUP = "Rewound";


    // The NCP submodes, all behind the single NCP entry: Rise 6.9.95's Old and Latest NCP,
    // plus CrossSine's Old NCP 2. Old NCP is OldNCPMode's glide and NCP's horizontal allowance.
    private static final String NCP_LATEST = "Latest NCP";
    private static final String NCP_OLD = "Old NCP";
    private static final String NCP_OLD_2 = "Old NCP 2";
    private static final String NCP_LATEST_NORMAL = "Normal";
    private static final String NCP_LATEST_CLIP = "Clip";
    private static final double NCP_ALLOWED_WEB = 0.105D;
    private static final double NCP_ALLOWED_LIQUID = 0.11500000208616258D;
    private static final double NCP_ALLOWED_SNEAK = 0.13D;
    private static final double NCP_ALLOWED_BLOCKING = 0.16D;
    private static final double NCP_ALLOWED_WALK = 0.221D;
    private static final double NCP_ALLOWED_SLOWNESS = 0.29D;
    private static final double NCP_ICE_MULTIPLIER = 2.5D;
    private static final int NCP_TELEPORT_TIMEOUT_TICKS = 40;
    private static final float NCP_SPRINT_MOD = 1.3F;
    private static final double NCP_OLD_Y_STEP = 1.0E-5D;
    private static final double NCP_OLD_Y_JITTER_MIN = 1.0E-10D;
    private static final double NCP_OLD_Y_JITTER_MAX = 1.0E-5D;
    // Old NCP 2: the enable burst and the sneak override.
    private static final int NCP_OLD_2_BURST_PAIRS = 65;
    private static final double NCP_OLD_2_BURST_STEP = 0.049D;
    private static final double NCP_OLD_2_BURST_LIFT = 0.1D;
    private static final double NCP_OLD_2_SNEAK_FALL = -0.5D;
    // Latest NCP: LatestNCPMode's Normal and Clip constants. They are ceilings only: NCP's
    // allowance caps the strafe before any of them can reach the server.
    private static final double NCP_LATEST_START_SPEED = 9.0D;
    private static final double NCP_LATEST_SPEED_DECAY = 0.935D;
    private static final double NCP_LATEST_LIFT = 0.025D;
    private static final double NCP_LATEST_FALL_LIMIT = -0.5D;
    private static final double NCP_CLIP_FIRST_SPEED = 10.0D;
    private static final double NCP_CLIP_SECOND_SPEED = 9.6D;
    private static final double NCP_CLIP_DESCENT = 0.1D;
    private static final double NCP_CLIP_JUMP = 0.42D;
    private static final float NCP_CLIP_TIMER = 0.4F;
    private static final double NCP_BLOCK_UNDER_DEPTH = 10.0D;
    // NCP/Rise's Depth Strider multipliers, applied to the liquid allowance: the 0.1645,
    // 0.1995 and 0.221 swim speeds are 0.115 * these factors. Dividing by the walk speed
    // again (as an earlier port did) allowed 0.744-1.0 per tick in water.
    private static final double[] NCP_DEPTH_STRIDER = {
            1.0D,
            1.4304347400741908D,
            1.7347825295420372D,
            1.9217390955733897D
    };

    // ModeSetting stores the option's name, so the order only matters to configs old enough
    // to hold an index.
    private final ModeSetting modeSetting = new ModeSetting("Mode",
            new String[]{MODE_VANILLA, MODE_PACKET, MODE_REWOUND, MODE_VULCAN,
                    MODE_NCP}, 0);
    private final SliderSetting horizontalSpeedSetting = new SliderSetting("Horizontal Speed",
            0.24, 0.05, 1.0, 0.01);
    private final SliderSetting verticalSpeedSetting = new SliderSetting("Vertical Speed",
            0.062, 0.01, 0.5, 0.001);
    private final SliderSetting rewoundSpeedSetting = new SliderSetting("Speed",
            4.2D, 2.5D, 4.5D, 0.1D);
    private final SliderSetting rewoundDecaySetting = new SliderSetting("Decay",
            159.0D, 159.0D, 600.0D, 1.0D);
    private final SliderSetting rewoundBoostTimerSetting = new SliderSetting("Boost Timer",
            2.0D, 1.0D, 3.5D, 0.05D);
    private final SliderSetting rewoundBoostTicksSetting = new SliderSetting("Boost Ticks",
            15.0D, 1.0D, 40.0D, 1.0D);
    private final BooleanSetting rewoundTimerSetting =
            new BooleanSetting("Timer", false);
    /** Keeps the fly off until the ritual's fall damage lands. Off runs the old start order. */
    private final BooleanSetting rewoundWaitDamageSetting =
            new BooleanSetting("Wait Until Damage", true);
    private final BooleanSetting startClipSetting = new BooleanSetting("Start Clip", true);
    private final BooleanSetting spoofGroundSetting = new BooleanSetting("Spoof Ground", true);
    private final SliderSetting vulcanHoldSetting = new SliderSetting("Hold (ms)",
            "Hold (ms)", VULCAN_HOLD_MILLIS, 0.0D, 30000.0D, 500.0D);
    private final ModeSetting ncpModeSetting = new ModeSetting("NCP Mode",
            new String[]{NCP_LATEST, NCP_OLD, NCP_OLD_2}, 0);
    private final ModeSetting ncpLatestModeSetting = new ModeSetting("Latest NCP Mode",
            new String[]{NCP_LATEST_NORMAL, NCP_LATEST_CLIP}, 0);
    private final SliderSetting ncpOld2MotionSetting = new SliderSetting("Motion",
            "Old NCP 2 Motion", 0.0D, 0.0D, 1.0D, 0.01D);

    // Flight's Visuals dropdown: LiquidBounce's small stride force while the module holds the
    // player in the air.
    private final BooleanSetting strideSetting =
            new BooleanSetting("Stride", "Visuals.Stride", false);

    private float strideSavedCameraYaw;
    private float strideSavedPrevCameraYaw;
    private boolean strideOverridden;
    private final Minecraft mc = Minecraft.getMinecraft();
    private String activeMode;
    private boolean wasFlying;

    // Packet and Rewound modes share the same anchored movement: remember where vanilla
    // started the tick and replace its movement with our own motion.
    private boolean packetFlying;
    private double anchorX;
    private double anchorY;
    private double anchorZ;
    private int spoofTicks;



    // LiquidBounce's Rewound Fly state: the start stage, the speed it carries, and the
    // per-tick motion quirks. Stage 0 is the grounded ritual, 1 is the 0.3-base wait, 2 is
    // the lift, 3 arms the fly, and 4 is the decaying fly.
    private double rewoundMoveSpeed;
    private double rewoundMotionY;
    private boolean rewoundMotionSet;
    private int rewoundBoostTick = Integer.MAX_VALUE;
    private int rewoundStage;
    private double rewoundAnchorX;
    private double rewoundAnchorY;
    private double rewoundAnchorZ;
    private boolean rewoundFlying;
    /** The ritual is out and the fly waits for the health drop it causes. */
    private volatile boolean rewoundWaitingDamage;
    private double rewoundHealthBefore;
    private int rewoundWaitTicks;
    private volatile boolean rewoundArmed;
    private volatile boolean rewoundSetbackPending;
    private volatile int rewoundEntityId = -1;
    private boolean rewoundInput;

    // Vulcan holds every outgoing C03 through the coordinator. The queue is touched by the
    // client thread for expiry and by the Netty event loop for capture/release.
    private final Object vulcanLock = new Object();
    private final Deque<HeldVulcanPacket> vulcanQueue = new ArrayDeque<>();
    private volatile boolean vulcanHolding;
    private boolean vulcanFlying;
    private boolean vulcanOnGround;
    private volatile boolean ncpArmed;
    private volatile double ncpPacketOffset;
    private volatile boolean ncpTeleport;
    private volatile boolean ncpGroundSpoof;
    private int ncpTeleportTicks;
    private String activeNcpMode;
    private double ncpMoveSpeed;
    private int ncpOffGroundTicks;
    private boolean ncpStarted;
    private boolean ncpNotUnder;
    private boolean ncpClipped;



    public Flight() {
        super("Flight", Category.MOVEMENT);
        settings.add(modeSetting);
        settings.add(horizontalSpeedSetting);
        settings.add(verticalSpeedSetting);
        settings.add(rewoundSpeedSetting);
        settings.add(rewoundDecaySetting);
        settings.add(rewoundBoostTimerSetting);
        settings.add(rewoundBoostTicksSetting);
        settings.add(rewoundTimerSetting);
        settings.add(rewoundWaitDamageSetting);
        settings.add(startClipSetting);
        settings.add(spoofGroundSetting);
        settings.add(vulcanHoldSetting);
        settings.add(ncpModeSetting);
        settings.add(ncpLatestModeSetting);
        settings.add(ncpOld2MotionSetting);
        settings.add(strideSetting);

        // Rewound: what the fly moves at and how its short timer boost ramps.
        rewoundSpeedSetting.setGroup(REWOUND_GROUP);
        rewoundDecaySetting.setGroup(REWOUND_GROUP);
        rewoundBoostTimerSetting.setGroup(REWOUND_GROUP);
        rewoundBoostTicksSetting.setGroup(REWOUND_GROUP);
        rewoundTimerSetting.setGroup(REWOUND_GROUP);
        rewoundWaitDamageSetting.setGroup(REWOUND_GROUP);

        strideSetting.setGroup("Visuals");
        PacketHoldCoordinator.register("Flight.vulcan",
                PacketHoldCoordinator.Direction.OUTBOUND, 110, this);
        PacketBus.subscribe("FlightOut", PacketBus.Direction.OUTBOUND, 60, this::onOutbound);
        PacketBus.subscribe("FlightIn", PacketBus.Direction.INBOUND, 60, this::onInbound);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == horizontalSpeedSetting || setting == verticalSpeedSetting
                || setting == startClipSetting || setting == spoofGroundSetting) {
            return packet();
        }
        if (setting == rewoundSpeedSetting || setting == rewoundDecaySetting
                || setting == rewoundBoostTimerSetting || setting == rewoundBoostTicksSetting
                || setting == rewoundTimerSetting || setting == rewoundWaitDamageSetting) {
            return rewound();
        }
        if (setting == vulcanHoldSetting) return vulcan();
        if (setting == ncpModeSetting) return ncp();
        if (setting == ncpLatestModeSetting) {
            return ncp() && NCP_LATEST.equals(ncpModeSetting.getValue());
        }
        if (setting == ncpOld2MotionSetting) {
            return ncp() && NCP_OLD_2.equals(ncpModeSetting.getValue());
        }
        return super.isSettingVisible(setting);
    }

    private boolean packet() {
        return MODE_PACKET.equals(modeSetting.getValue());
    }

    private boolean rewound() {
        return MODE_REWOUND.equals(modeSetting.getValue());
    }

    private boolean vulcan() {
        return MODE_VULCAN.equals(modeSetting.getValue());
    }

    private boolean ncp() {
        return MODE_NCP.equals(modeSetting.getValue());
    }

    /** The NCP submode identity, so a change resets that submode's state. */
    private String ncpSelection() {
        return ncpModeSetting.getValue() + ":" + ncpLatestModeSetting.getValue();
    }

    /**
     * Declares Flight's claim on the tick before any movement module writes. Flight outranks
     * Speed and LongJump because switching it on is an explicit request to fly.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onDeclareMotion(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        if (event.player == null || event.player != mc.thePlayer) return;
        if (!isEnabled()) return;
        MotionArbiter.request("Flight", MotionArbiter.PRIORITY_FLIGHT);
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.player == null || event.player != mc.thePlayer) return;
        if (!isEnabled()) return;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return;

        String mode = modeSetting.getValue();
        if (mode == null) mode = MODE_VANILLA;
        boolean custom = !MODE_VANILLA.equals(mode);

        // Hand the flight state over when the mode changes mid-air. Vanilla mode leaves
        // isFlying on, and the custom modes bail out while it is set, so without this the
        // switch would keep creative flight running and the new mode would never move.
        if (!mode.equals(activeMode)) {
            // Anything the old mode was holding must go out before the new mode takes over.
            flushVulcan();
            vulcanHolding = false;
            vulcanFlying = false;
            activeMode = mode;
            packetFlying = false;
            spoofTicks = 0;
            resetRewound();
            resetNcp();
            player.motionX = 0.0D;
            player.motionY = 0.0D;
            player.motionZ = 0.0D;
            player.capabilities.isFlying = !custom;
            if (custom && packet() && startClipSetting.getValue() && player.onGround) {
                player.setPosition(player.posX, player.posY + START_CLIP, player.posZ);
            }
            if (rewound()) {
                player.capabilities.isFlying = false;
                startRewound(player);
            }
            if (vulcan()) {
                vulcanHolding = true;
                player.capabilities.isFlying = false;
            }
            if (ncp()) {
                player.capabilities.isFlying = false;
                resetNcp();
                armNcpChannel();
                activeNcpMode = ncpSelection();
                if (NCP_OLD_2.equals(ncpModeSetting.getValue())) beginNcpOld2(player);
            }
        }

        // Another movement module outranks Flight this tick and owns the motion.
        if (!MotionArbiter.owns("Flight")) return;

        if (!custom) {
            if (event.phase != TickEvent.Phase.START) return;
            player.capabilities.isFlying = true;
            player.motionY = 0.0D;
            return;
        }

        if (packet()) {
            if (event.phase == TickEvent.Phase.START) {
                packetStart(player);
            } else {
                packetEnd(player);
            }
        } else if (rewound()) {
            if (event.phase == TickEvent.Phase.START) {
                rewoundStart(player);
            } else {
                rewoundEnd(player);
            }
        } else if (vulcan()) {
            if (event.phase == TickEvent.Phase.START) {
                vulcanStart(player);
            } else {
                vulcanEnd(player);
            }
        } else if (ncp() && event.phase == TickEvent.Phase.START) {
            ncpTick(player);
        }
    }

    /** Clears every piece of NCP state so a mode or submode change cannot carry it over. */
    private void resetNcp() {
        activeNcpMode = null;
        ncpArmed = false;
        ncpGroundSpoof = false;
        ncpPacketOffset = 0.0D;
        ncpTeleport = false;
        ncpTeleportTicks = 0;
        ncpMoveSpeed = 0.0D;
        ncpOffGroundTicks = 0;
        ncpStarted = false;
        ncpNotUnder = false;
        ncpClipped = false;
        // Like Rise's Flight.onDisable: never let a clip tick's 0.4 pulse outlive the mode.
        releaseTimer();
    }

    /**
     * One tick of the selected Rise NCP mode. Rise runs both implementations from PreMotion,
     * before the game moves the player, so the motion written here is what vanilla then sends.
     */
    private void ncpTick(EntityPlayerSP player) {
        String selected = ncpSelection();
        if (!selected.equals(activeNcpMode)) {
            resetNcp();
            activeNcpMode = selected;
            armNcpChannel();
            if (NCP_OLD_2.equals(ncpModeSetting.getValue())) beginNcpOld2(player);
        } else {
            armNcpChannel();
        }
        if (ncpTeleport && ++ncpTeleportTicks > NCP_TELEPORT_TIMEOUT_TICKS) {
            // The clip's set-back never arrived; do not swallow a later, unrelated one.
            ncpTeleport = false;
            ncpTeleportTicks = 0;
        }
        if (player.isDead || player.getHealth() <= 0.0F) return;
        if (player.capabilities.isFlying || player.isRiding()) return;

        ncpOffGroundTicks = player.onGround ? 0 : ncpOffGroundTicks + 1;
        if (NCP_OLD_2.equals(ncpModeSetting.getValue())) {
            ncpOld2Tick(player);
        } else if (NCP_OLD.equals(ncpModeSetting.getValue())) {
            ncpOldTick(player);
        } else if (NCP_LATEST_CLIP.equals(ncpLatestModeSetting.getValue())) {
            ncpClipTick(player);
        } else {
            ncpNormalTick(player);
        }
    }

    /**
     * Rise's OldNCPMode. The vertical motion is cleared every tick, the horizontal motion is
     * rebuilt at NoCheatPlus's own allowed distance, and the outgoing position packet is
     * raised by 1.0E-5 plus a jitter so the server never sees an exactly flat Y.
     */
    private void ncpOldTick(EntityPlayerSP player) {
        double jitter = NCP_OLD_Y_JITTER_MIN
                + Math.random() * (NCP_OLD_Y_JITTER_MAX - NCP_OLD_Y_JITTER_MIN);
        ncpPacketOffset = NCP_OLD_Y_STEP + (player.ticksExisted % 2 == 0 ? jitter : -jitter);

        player.motionY = 0.0D;
        ncpStrafe(player, ncpAllowedHorizontalDistance(player));
    }

    /**
     * CrossSine's OldNCP2Flight.onEnable: only a grounded enable sends the 65 up/down pairs
     * and the final raised ground packet, then drops the current horizontal speed to a tenth
     * and swings the arm.
     */
    private void beginNcpOld2(EntityPlayerSP player) {
        if (player == null || !player.onGround || mc.getNetHandler() == null) return;
        double x = player.posX;
        double y = player.posY;
        double z = player.posZ;
        for (int i = 0; i < NCP_OLD_2_BURST_PAIRS; i++) {
            mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C04PacketPlayerPosition(
                    x, y + NCP_OLD_2_BURST_STEP, z, false));
            mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C04PacketPlayerPosition(
                    x, y, z, false));
        }
        mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C04PacketPlayerPosition(
                x, y + NCP_OLD_2_BURST_LIFT, z, true));
        player.motionX *= 0.1D;
        player.motionZ *= 0.1D;
        player.swingItem();
    }

    /** CrossSine's OldNCP2Flight.onUpdate: hover or sink, sneak to -0.5, keep the speed. */
    private void ncpOld2Tick(EntityPlayerSP player) {
        player.motionY = -ncpOld2MotionSetting.getValue();
        if (mc.gameSettings.keyBindSneak.isKeyDown()) {
            player.motionY = NCP_OLD_2_SNEAK_FALL;
        }
        ncpStrafe(player, Math.hypot(player.motionX, player.motionZ));
    }

    /**
     * Rise's LatestNCPMode Normal. One jump starts it; each tick adds 0.025 to the vertical
     * motion and decays the horizontal speed by 0.935. It switches itself off once the fall
     * passes -0.5 with no block ten blocks below.
     */
    private void ncpNormalTick(EntityPlayerSP player) {
        if (ncpStarted) {
            player.motionY += NCP_LATEST_LIFT;
            ncpMoveSpeed *= NCP_LATEST_SPEED_DECAY;
            ncpStrafe(player, ncpMoveSpeed);
            if (player.motionY < NCP_LATEST_FALL_LIMIT && !isBlockUnder(player)) {
                setEnabled(false);
                return;
            }
        }
        if (!ncpStarted && ncpAbove(player).isEmpty()) {
            ncpStarted = true;
            ncpJump(player);
            ncpMoveSpeed = NCP_LATEST_START_SPEED;
            ncpStrafe(player, NCP_LATEST_START_SPEED);
        }
    }

    /**
     * Rise's LatestNCPMode Clip. With a block overhead the mode sends one 0.1 descent and
     * sets the cancel flag for the next teleport; once the player is clear it boosts 10.0 on
     * the first airborne tick and 9.6 on the second.
     *
     * <p>Rise writes its 0.4 timer in the strafe handler, so it lands on the clip packet tick
     * and on the two boost ticks, and Minecraft resets the timer to 1.0 at the start of every
     * game tick. The timer is requested in the same three places here. A request every tick
     * would leave the whole game at 40% speed for as long as Clip stayed selected.</p>
     */
    private void ncpClipTick(EntityPlayerSP player) {
        if (ncpAbove(player).isEmpty() || ncpStarted) {
            if (ncpOffGroundTicks == 0) {
                if (ncpNotUnder && ncpClipped) {
                    ncpStarted = true;
                    ncpStrafe(player, NCP_CLIP_FIRST_SPEED);
                    player.motionY = NCP_CLIP_JUMP;
                    ncpNotUnder = false;
                    ncpClipTimer();
                }
            } else if (ncpOffGroundTicks == 1 && ncpStarted) {
                ncpStrafe(player, NCP_CLIP_SECOND_SPEED);
                ncpClipTimer();
            }
        } else {
            ncpNotUnder = true;
            if (!ncpClipped && mc.getNetHandler() != null) {
                ncpClipped = true;
                double x = player.posX;
                double y = player.posY;
                double z = player.posZ;
                mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C06PacketPlayerPosLook(
                        x, y, z, player.rotationYaw, player.rotationPitch, false));
                mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C06PacketPlayerPosLook(
                        x, y - NCP_CLIP_DESCENT, z, player.rotationYaw, player.rotationPitch,
                        false));
                mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C06PacketPlayerPosLook(
                        x, y, z, player.rotationYaw, player.rotationPitch, false));
                ncpTeleport = true;
                ncpTeleportTicks = 0;
                ncpClipTimer();
            }
        }

        ncpStrafe(player, Math.hypot(player.motionX, player.motionZ));
    }

    /** Rise's one-tick 0.4 timer, placed only on the clip and boost ticks it writes it on. */
    private static void ncpClipTimer() {
        TimerArbiter.request("Flight", TimerArbiter.PRIORITY_FLIGHT, NCP_CLIP_TIMER);
    }

    /**
     * Rise's strafe(speed): align the horizontal motion to the input direction, never above
     * NoCheatPlus's own allowance.
     *
     * <p>Rise writes its burst speeds straight into the motion: 9.0 for Latest NCP Normal,
     * 10.0 and 9.6 for Clip, and whatever the player carried into Old NCP 2. The server reads
     * the distance those produce a tick later and sets the player back, which is the rubberband
     * the mode had. The allowance is what it already accepts for the block, liquid, sneak,
     * potion and sprint state the player is in, so capping here keeps every submode inside the
     * movement NCP permits while leaving the submodes' own ceilings in place.</p>
     */
    private static void ncpStrafe(EntityPlayerSP player, double speed) {
        if (player.movementInput.moveForward == 0.0F
                && player.movementInput.moveStrafe == 0.0F) {
            return;
        }
        double yaw = ncpDirection(player);
        double legal = Math.min(speed, ncpAllowedHorizontalDistance(player));
        player.motionX = -Math.sin(yaw) * legal;
        player.motionZ = Math.cos(yaw) * legal;
    }

    /** Rise's MoveUtil.direction(), which reads the input rather than the pressed keys. */
    private static double ncpDirection(EntityPlayerSP player) {
        float yaw = player.rotationYaw;
        float forward = player.movementInput.moveForward;
        float strafe = player.movementInput.moveStrafe;
        if (forward < 0.0F) yaw += 180.0F;

        float offset = 1.0F;
        if (forward < 0.0F) {
            offset = -0.5F;
        } else if (forward > 0.0F) {
            offset = 0.5F;
        }
        if (strafe > 0.0F) {
            yaw -= 90.0F * offset;
        } else if (strafe < 0.0F) {
            yaw += 90.0F * offset;
        }
        return Math.toRadians(yaw);
    }

    /**
     * Rise's MoveUtil.getAllowedHorizontalDistance: NoCheatPlus's own speed allowance for
     * the block, liquid, sneak and potion state the player is in.
     */
    private static double ncpAllowedHorizontalDistance(EntityPlayerSP player) {
        double distance;
        boolean baseModifiers = false;
        if (isInWeb(player)) {
            distance = NCP_ALLOWED_WEB;
        } else if (player.isInWater() || player.isInLava()) {
            distance = NCP_ALLOWED_LIQUID;
            int depthStrider = EnchantmentHelper.getDepthStriderModifier(player);
            if (depthStrider > 0) {
                distance *= NCP_DEPTH_STRIDER[Math.min(depthStrider,
                        NCP_DEPTH_STRIDER.length - 1)];
                baseModifiers = true;
            }
        } else if (player.isSneaking() && player.onGround) {
            // NCP only grants the sneak allowance while the player stands on ground.
            distance = NCP_ALLOWED_SNEAK;
        } else if (player.isBlocking()) {
            distance = NCP_ALLOWED_BLOCKING;
        } else {
            distance = NCP_ALLOWED_WALK;
            baseModifiers = true;
        }

        if (baseModifiers) {
            // The server applies sprint speed only while it sees the sprint flag; holding a
            // direction key without sprinting must not earn the 1.3 multiplier.
            if (player.isSprinting()) {
                distance *= NCP_SPRINT_MOD;
            }
            if (player.isPotionActive(Potion.moveSpeed)
                    && player.getActivePotionEffect(Potion.moveSpeed).getDuration() > 0) {
                distance *= 1.0D + 0.2D
                        * (player.getActivePotionEffect(Potion.moveSpeed).getAmplifier() + 1);
            }
            if (player.isPotionActive(Potion.moveSlowdown)) {
                if (player.isSprinting()) {
                    // NCP's slowness sprint hack: sprinting cancels the attribute penalty.
                    distance = NCP_ALLOWED_SLOWNESS;
                } else {
                    distance *= 1.0D - 0.15D
                            * (player.getActivePotionEffect(Potion.moveSlowdown).getAmplifier()
                                    + 1);
                }
            }
            if (ncpOnIce(player)) {
                distance *= NCP_ICE_MULTIPLIER;
            }
        }
        return distance;
    }

    /** NCP's ice allowance: the block the player stands on (or in) is ice. */
    private static boolean ncpOnIce(EntityPlayerSP player) {
        Block block = player.worldObj.getBlockState(
                new BlockPos(player.posX, player.posY - 1.0D, player.posZ)).getBlock();
        return block == Blocks.ice || block == Blocks.packed_ice;
    }

    /** Rise's PlayerUtil.isBlockUnder: a collision box ten blocks below the feet. */
    private static boolean isBlockUnder(EntityPlayerSP player) {
        return !player.worldObj.getCollidingBoundingBoxes(player,
                player.getEntityBoundingBox().offset(0.0D, -NCP_BLOCK_UNDER_DEPTH, 0.0D))
                .isEmpty();
    }

    /** Rise's entityBoundingBox offset(0, 1, 0) collision test. */
    private static List<AxisAlignedBB> ncpAbove(EntityPlayerSP player) {
        return player.worldObj.getCollidingBoundingBoxes(player,
                player.getEntityBoundingBox().offset(0.0D, 1.0D, 0.0D));
    }

    /** Vanilla's jump impulse, which is what Rise's player.jump() applies. */
    private static void ncpJump(EntityPlayerSP player) {
        player.motionY = 0.42D;
        if (player.isPotionActive(Potion.jump)) {
            player.motionY += (player.getActivePotionEffect(Potion.jump).getAmplifier() + 1)
                    * 0.1D;
        }
    }

    /** Remembers where vanilla started this tick and cancels its motion. */
    private void packetStart(EntityPlayerSP player) {
        packetFlying = false;
        if (player.isDead || player.getHealth() <= 0.0F) return;
        if (player.capabilities.isFlying) return;
        if (player.isInWater() || player.isInLava() || player.isRiding() || player.isOnLadder()) return;
        if (player.onGround) return;

        anchor(player);
        packetFlying = true;
    }

    /**
     * Discards whatever vanilla moved the player, applies the packet motion instead, and
     * leaves the resulting position for vanilla's outgoing movement packet.
     */
    private void packetEnd(EntityPlayerSP player) {
        if (!packetFlying) return;

        double[] horizontal = inputMotion(player, horizontalSpeedSetting.getValue());
        double vertical = 0.0D;
        if (player.movementInput.jump) {
            vertical = verticalSpeedSetting.getValue();
        } else if (player.movementInput.sneak) {
            vertical = -verticalSpeedSetting.getValue();
        }

        player.setPosition(anchorX, anchorY, anchorZ);
        player.motionX = 0.0D;
        player.motionY = 0.0D;
        player.motionZ = 0.0D;
        player.moveEntity(horizontal[0], vertical, horizontal[1]);
        player.motionX = 0.0D;
        player.motionY = 0.0D;
        player.motionZ = 0.0D;
        player.fallDistance = 0.0F;

        if (spoofGroundSetting.getValue() && ++spoofTicks % SPOOF_INTERVAL == 0
                && mc.getNetHandler() != null) {
            mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C04PacketPlayerPosition(
                    player.posX, player.posY, player.posZ, true));
        }
    }

    /**
     * Rise's Vulcan2Mode PreMotion: the packet hold, a 0.2 strafe floor, and the slow-fall
     * pattern. Applying it before vanilla's travel also leaves a normal jump intact: the jump
     * replaces motionY for that tick, then the glide resumes. Like Rise, the mode itself never
     * adds upward motion.
     */
    private void vulcanStart(EntityPlayerSP player) {
        vulcanFlying = false;
        releaseExpiredVulcanPackets();
        if (player.isDead || player.getHealth() <= 0.0F) return;
        if (player.capabilities.isFlying) return;
        if (player.isInWater() || player.isInLava() || player.isRiding() || player.isOnLadder()) return;

        vulcanOnGround = player.onGround;
        if (player.movementInput != null) player.movementInput.sneak = false;
        MovementInputStack.forceSneak(false);
        player.setSneaking(false);

        double[] horizontal = rewoundStrafe(player, VULCAN_STRAFE_SPEED);
        if (exactlyOneDirectionKey() && (horizontal[0] != 0.0D || horizontal[1] != 0.0D)) {
            // EntityUtils.useDiagonalSpeed: a single held direction gets the small correction.
            double boost = vulcanOnGround ? VULCAN_DIAGONAL_GROUND : VULCAN_DIAGONAL_AIR;
            double length = Math.hypot(horizontal[0], horizontal[1]);
            horizontal[0] += horizontal[0] / length * boost;
            horizontal[1] += horizontal[1] / length * boost;
        }
        if (horizontal[0] != 0.0D || horizontal[1] != 0.0D) {
            player.motionX = horizontal[0];
            player.motionZ = horizontal[1];
        }
        player.motionY = player.ticksExisted % 3 == 0 ? VULCAN_FAST_FALL : VULCAN_SLOW_FALL;
        player.fallDistance = 0.0F;
        vulcanFlying = true;
    }

    private void vulcanEnd(EntityPlayerSP player) {
        if (vulcanFlying) player.fallDistance = 0.0F;
        releaseExpiredVulcanPackets();
    }

    /** Only a flag now: PacketBus carries Old NCP's packet Y nudge and the clip flag. */
    private void armNcpChannel() {
        ncpArmed = isEnabled() && ncp() && mc.getNetHandler() != null;
        ncpGroundSpoof = ncpArmed && NCP_OLD_2.equals(ncpModeSetting.getValue());
    }

    /** Rebuilds a movement packet with onGround set, keeping its position and rotation. */
    private static C03PacketPlayer grounded(C03PacketPlayer packet) {
        if (packet.isOnGround()) return packet;
        if (packet instanceof C03PacketPlayer.C06PacketPlayerPosLook) {
            return new C03PacketPlayer.C06PacketPlayerPosLook(packet.getPositionX(),
                    packet.getPositionY(), packet.getPositionZ(), packet.getYaw(),
                    packet.getPitch(), true);
        }
        if (packet instanceof C03PacketPlayer.C05PacketPlayerLook) {
            return new C03PacketPlayer.C05PacketPlayerLook(packet.getYaw(),
                    packet.getPitch(), true);
        }
        if (packet instanceof C03PacketPlayer.C04PacketPlayerPosition) {
            return new C03PacketPlayer.C04PacketPlayerPosition(packet.getPositionX(),
                    packet.getPositionY(), packet.getPositionZ(), true);
        }
        return new C03PacketPlayer(true);
    }

    /** Rebuilds a movement packet at a raised Y, keeping the packet's own ground flag. */
    private static C03PacketPlayer raised(C03PacketPlayer packet, double y) {
        if (packet instanceof C03PacketPlayer.C06PacketPlayerPosLook) {
            return new C03PacketPlayer.C06PacketPlayerPosLook(packet.getPositionX(), y,
                    packet.getPositionZ(), packet.getYaw(), packet.getPitch(),
                    packet.isOnGround());
        }
        if (packet instanceof C03PacketPlayer.C04PacketPlayerPosition) {
            return new C03PacketPlayer.C04PacketPlayerPosition(packet.getPositionX(), y,
                    packet.getPositionZ(), packet.isOnGround());
        }
        return packet;
    }

    /** The part of Entity.isInWeb the gate needs, without the protected field. */
    private static boolean isInWeb(EntityPlayerSP player) {
        AxisAlignedBB box = player.getEntityBoundingBox();
        int minX = (int) Math.floor(box.minX);
        int minY = (int) Math.floor(box.minY);
        int minZ = (int) Math.floor(box.minZ);
        int maxX = (int) Math.floor(box.maxX);
        int maxY = (int) Math.floor(box.maxY);
        int maxZ = (int) Math.floor(box.maxZ);
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    if (player.worldObj.getBlockState(new BlockPos(x, y, z)).getBlock()
                            == Blocks.web) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** True when exactly one of WASD is held, which is what Rise's diagonal helpers test. */
    private boolean exactlyOneDirectionKey() {
        int count = 0;
        if (forwards()) count++;
        if (backwards()) count++;
        if (left()) count++;
        if (right()) count++;
        return count == 1;
    }

    /** Releases packets whose rolling hold has elapsed, oldest first. */
    private void releaseExpiredVulcanPackets() {
        long hold = Math.max(0L, Math.round(vulcanHoldSetting.getValue()));
        long now = System.currentTimeMillis();
        List<Packet> expired = null;

        synchronized (vulcanLock) {
            while (!vulcanQueue.isEmpty()) {
                HeldVulcanPacket head = vulcanQueue.peekFirst();
                if (now - head.queuedAt < hold) break;
                vulcanQueue.removeFirst();
                if (expired == null) expired = new ArrayList<>();
                expired.add(head.packet);
            }
        }

        if (expired != null) {
            for (Packet packet : expired) {
                PacketHoldCoordinator.release(PacketHoldCoordinator.Direction.OUTBOUND, packet);
            }
        }
    }

    @Override
    public boolean holds(PacketHoldCoordinator.Direction direction) {
        return direction == PacketHoldCoordinator.Direction.OUTBOUND && vulcanHolding;
    }

    @Override
    public boolean hold(PacketHoldCoordinator.Direction direction, Packet packet) {
        if (direction != PacketHoldCoordinator.Direction.OUTBOUND || !vulcanHolding) return false;
        if (!(packet instanceof C03PacketPlayer)) return false;
        synchronized (vulcanLock) {
            vulcanQueue.addLast(new HeldVulcanPacket(packet, System.currentTimeMillis()));
        }
        return true;
    }

    @Override
    public void flush() {
        List<Packet> packets;
        synchronized (vulcanLock) {
            if (vulcanQueue.isEmpty()) return;
            packets = new ArrayList<>(vulcanQueue.size());
            while (!vulcanQueue.isEmpty()) packets.add(vulcanQueue.removeFirst().packet);
        }
        for (Packet packet : packets) {
            PacketHoldCoordinator.release(PacketHoldCoordinator.Direction.OUTBOUND, packet);
        }
    }

    @Override
    public void discard() {
        synchronized (vulcanLock) {
            vulcanQueue.clear();
        }
    }

    @Override
    public void reset() {
        vulcanFlying = false;
        discard();
    }

    /**
     * Captures the position the tick started from and advances LiquidBounce's start sequence.
     * A grounded start sends the damage ritual and, with Wait Until Damage on, then leaves the
     * tick alone until the health update shows the fall damage landed. The hit and its
     * knockback therefore resolve before the fly owns the motion; only after that does the
     * staged start run (0.3 of the base speed, the 0.3999 lift, then Speed). With the toggle
     * off the ritual tick goes straight to stage 1, the old order. A ritual the server ignores
     * gives up after
     * {@link #REWOUND_DAMAGE_TIMEOUT} ticks. An airborne start goes straight to the fly.
     * rewoundEnd applies whatever stage this leaves behind.
     */
    private void rewoundStart(EntityPlayerSP player) {
        rewoundFlying = false;
        if (!rewoundArmed) {
            uninstallRewoundInput();
            return;
        }
        if (player.isDead || player.getHealth() <= 0.0F
                || player.capabilities.isFlying || player.isRiding()) {
            uninstallRewoundInput();
            return;
        }
        installRewoundInput();

        rewoundAnchorX = player.posX;
        rewoundAnchorY = player.posY;
        rewoundAnchorZ = player.posZ;
        boolean grounded = player.onGround;
        if (rewoundSetbackPending) {
            rewoundSetbackPending = false;
            rewoundMoveSpeed = ncpBaseMoveSpeed();
            rewoundBoostTick = Integer.MAX_VALUE;
        }

        // The ritual only counts once the server actually hurts the player. Until then the
        // fly leaves the movement alone, so the damage and its knockback land first.
        if (rewoundWaitingDamage) {
            double current = player.getHealth() + player.getAbsorptionAmount();
            rewoundWaitTicks++;
            if (current >= rewoundHealthBefore - 1.0E-4D
                    && rewoundWaitTicks < REWOUND_DAMAGE_TIMEOUT) {
                uninstallRewoundInput();
                return;
            }
            // Damage landed, or the server ignored the ritual: start the staged fly now.
            rewoundWaitingDamage = false;
            rewoundStage = 1;
        }

        switch (rewoundStage) {
            case 0:
                if (grounded) {
                    sendSelfDamage(player);
                    if (!rewoundWaitDamageSetting.getValue()) {
                        // Old start order: the ritual goes out and the staged fly begins
                        // on the next tick.
                        rewoundStage = 1;
                        return;
                    }
                    rewoundHealthBefore = player.getHealth() + player.getAbsorptionAmount();
                    rewoundWaitTicks = 0;
                    rewoundWaitingDamage = true;
                    uninstallRewoundInput();
                    return;
                }
                rewoundStage = 4;
                break;
            case 1:
                rewoundMoveSpeed = ncpBaseMoveSpeed(0.3D);
                rewoundMotionY = 0.0D;
                rewoundMotionSet = true;
                rewoundStage = 2;
                break;
            case 2:
                rewoundMoveSpeed = rewoundCurrentSpeed(player) * REWOUND_LIFT_SPEED;
                rewoundMotionY = REWOUND_LIFT;
                rewoundMotionSet = true;
                rewoundStage = 3;
                break;
            case 3:
                rewoundMoveSpeed = ncpBaseMoveSpeed() * rewoundSpeedSetting.getValue();
                rewoundBoostTick = 0;
                rewoundMotionY = 0.0D;
                rewoundMotionSet = true;
                rewoundStage = 4;
                break;
            default:
                double current = rewoundCurrentSpeed(player);
                rewoundMoveSpeed = current - current / rewoundDecaySetting.getValue();
                rewoundMotionY = 0.0D;
                rewoundMotionSet = true;
                break;
        }
        rewoundFlying = true;
    }

    /** Applies this tick's motion from the anchor and requests the short timer boost. */
    private void rewoundEnd(EntityPlayerSP player) {
        if (!rewoundFlying) {
            uninstallRewoundInput();
            return;
        }

        double speed = Math.max(rewoundMoveSpeed, ncpBaseMoveSpeed());
        double[] horizontal = rewoundStrafe(player, speed);
        double length = Math.hypot(horizontal[0], horizontal[1]);
        if (length > 0.0D) {
            // withStrafe() normalizes the diagonal to one speed, not speed per axis.
            double scale = speed / length;
            horizontal[0] *= scale;
            horizontal[1] *= scale;
        }
        double dy = rewoundMotionSet ? rewoundMotionY : player.motionY;
        rewriteMovement(player, rewoundAnchorX, rewoundAnchorY, rewoundAnchorZ,
                horizontal[0], dy, horizontal[1], dy);
        rewoundMotionSet = false;

        if (!rewoundIsGroundWithin(player, REWOUND_GROUND_EPSILON)) {
            player.setPosition(player.posX, player.posY - REWOUND_GROUND_NUDGE, player.posZ);
        }

        if (rewoundStage >= 3) {
            TimerArbiter.request("Flight", TimerArbiter.PRIORITY_FLIGHT, rewoundTimerSpeed());
        } else {
            TimerArbiter.release("Flight");
        }
        uninstallRewoundInput();
    }

    /** LiquidBounce's currentSpeed: a wall or no input falls back to NCP's base speed. */
    private double rewoundCurrentSpeed(EntityPlayerSP player) {
        if (player.isCollidedHorizontally || !isMoving(player)) return ncpBaseMoveSpeed();
        return rewoundMoveSpeed;
    }

    /** LiquidBounce's isGroundWithin(1e-4), using the same collision query as NCP. */
    private static boolean rewoundIsGroundWithin(EntityPlayerSP player, double distance) {
        return !player.worldObj.getCollidingBoundingBoxes(player,
                player.getEntityBoundingBox().offset(0.0D, -distance, 0.0D)).isEmpty();
    }

    /**
     * Replays the tick from its anchor with the mode's delta, which is what a movement event
     * does to the movement handed to moveEntity. motionY is the value the mode left in the
     * player's motion, so a collision can still clear it the way vanilla would.
     */
    private void rewriteMovement(EntityPlayerSP player, double anchorX, double anchorY,
            double anchorZ, double dx, double dy, double dz, double motionY) {
        player.setPosition(anchorX, anchorY, anchorZ);
        player.motionX = 0.0D;
        player.motionY = motionY;
        player.motionZ = 0.0D;
        player.moveEntity(dx, dy, dz);
        player.motionX = 0.0D;
        player.motionZ = 0.0D;
    }

    private static boolean isMoving(EntityPlayerSP player) {
        return player.movementInput.moveForward != 0.0F
                || player.movementInput.moveStrafe != 0.0F;
    }

    /**
     * LiquidBounce's requestTimer: Timer adds a 1.0766 base rate, and Boost Timer ramps down
     * to that base over Boost Ticks. A set-back parks boostTick at MAX_VALUE, which skips the
     * ramp until the fly restarts.
     */
    private float rewoundTimerSpeed() {
        float normal = rewoundTimerSetting.getValue() ? REWOUND_TIMER_BASE : 1.0F;
        float boostTimer = (float) rewoundBoostTimerSetting.getValue();
        float boostTicks = (float) rewoundBoostTicksSetting.getValue();
        float speed = normal;
        if (rewoundBoostTick < boostTicks && boostTimer > normal) {
            speed = boostTimer - (boostTimer - normal) * rewoundBoostTick / boostTicks;
        }
        if (rewoundBoostTick < Integer.MAX_VALUE) rewoundBoostTick++;
        return speed;
    }

    /** Rise's NCP base speed: 0.2873 scaled by Speed and Slowness. */
    private double ncpBaseMoveSpeed() {
        return ncpBaseMoveSpeed(NCP_BASE_MOVE_SPEED);
    }

    private double ncpBaseMoveSpeed(double base) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return base;

        int speed = player.isPotionActive(Potion.moveSpeed)
                ? player.getActivePotionEffect(Potion.moveSpeed).getAmplifier() + 1 : 0;
        int slowness = player.isPotionActive(Potion.moveSlowdown)
                ? player.getActivePotionEffect(Potion.moveSlowdown).getAmplifier() + 1 : 0;
        return base * (1.0D + 0.2D * speed) / (1.0D + 0.2D * slowness);
    }

    /**
     * LiquidBounce's straight movement. The input flags are the raw key presses, so opposing
     * keys cancel exactly like the untransformed input.
     */
    private double[] rewoundStrafe(EntityPlayerSP player, double speed) {
        boolean forwards = forwards();
        boolean backwards = backwards();
        boolean left = left();
        boolean right = right();
        if (forwards == backwards && left == right) return new double[]{0.0D, 0.0D};

        float yaw = player.rotationYaw;
        if (backwards && !forwards) yaw += 180.0F;
        float offset = backwards && !forwards ? -0.5F : forwards && !backwards ? 0.5F : 1.0F;
        if (left && !right) yaw -= 90.0F * offset;
        if (right && !left) yaw += 90.0F * offset;

        double radians = Math.toRadians(yaw);
        return new double[]{-Math.sin(radians) * speed, Math.cos(radians) * speed};
    }

    private boolean forwards() {
        return mc.gameSettings.keyBindForward.isKeyDown();
    }

    private boolean backwards() {
        return mc.gameSettings.keyBindBack.isKeyDown();
    }

    private boolean left() {
        return mc.gameSettings.keyBindLeft.isKeyDown();
    }

    private boolean right() {
        return mc.gameSettings.keyBindRight.isKeyDown();
    }

    /**
     * LiquidBounce's selfDamage(): pairs of position-only packets 0.425 apart, with the last
     * return packet carrying the ground flag. It uses the same 3.0-block fall distance.
     */
    private void sendSelfDamage(EntityPlayerSP player) {
        if (mc.getNetHandler() == null) return;
        int iterations = (int) Math.ceil(REWOUND_DAMAGE_DEPTH / REWOUND_DAMAGE_OFFSET);
        double x = player.posX;
        double y = player.posY;
        double z = player.posZ;
        for (int i = 0; i <= iterations; i++) {
            mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C04PacketPlayerPosition(
                    x, y + REWOUND_DAMAGE_OFFSET, z, false));
            mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C04PacketPlayerPosition(
                    x, y, z, i == iterations));
        }
    }

    /** Drops this module's timer claim; the next ClientTick END applies whatever remains. */
    private void releaseTimer() {
        TimerArbiter.release("Flight");
    }

    /** Arms the fly. The first grounded tick sends the ritual from rewoundStart. */
    private void startRewound(EntityPlayerSP player) {
        resetRewound();
        if (player == null || player.isDead || player.getHealth() <= 0.0F) return;
        rewoundEntityId = player.getEntityId();
        rewoundArmed = true;
        installRewoundInput();
    }

    private void resetRewound() {
        rewoundArmed = false;
        rewoundFlying = false;
        rewoundStage = 0;
        rewoundMoveSpeed = 0.0D;
        rewoundMotionY = 0.0D;
        rewoundMotionSet = false;
        rewoundBoostTick = Integer.MAX_VALUE;
        rewoundSetbackPending = false;
        rewoundWaitingDamage = false;
        rewoundHealthBefore = 0.0D;
        rewoundWaitTicks = 0;
        rewoundEntityId = -1;
        uninstallRewoundInput();
        releaseTimer();
    }

    /** Rise's MoveInputEvent setSneak(false): no sneak may slow or lower the fly. */
    private void installRewoundInput() {
        if (rewoundInput) return;
        MovementInputStack.install(REWOUND_INPUT, MovementInputStack.PRIORITY_FLIGHT,
                RewoundInput::new);
        rewoundInput = true;
    }

    private void uninstallRewoundInput() {
        if (!rewoundInput) return;
        rewoundInput = false;
        MovementInputStack.uninstall(REWOUND_INPUT);
    }

    /**
     * Samples the direction keys directly and clears sneak, which is what the Rewound input
     * layer leaves behind: full-speed input even while the sneak key is held.
     */
    private static final class RewoundInput extends MovementInput {

        private final MovementInput delegate;

        private RewoundInput(MovementInput delegate) {
            this.delegate = delegate;
        }

        @Override
        public void updatePlayerMoveState() {
            delegate.updatePlayerMoveState();
            Minecraft client = Minecraft.getMinecraft();
            this.moveForward = 0.0F;
            if (client.gameSettings.keyBindForward.isKeyDown()) this.moveForward += 1.0F;
            if (client.gameSettings.keyBindBack.isKeyDown()) this.moveForward -= 1.0F;
            this.moveStrafe = 0.0F;
            if (client.gameSettings.keyBindLeft.isKeyDown()) this.moveStrafe += 1.0F;
            if (client.gameSettings.keyBindRight.isKeyDown()) this.moveStrafe -= 1.0F;
            this.jump = delegate.jump;
            this.sneak = false;
        }
    }

    /** Remembers the position this tick started from and stops vanilla's motion moving it. */
    private void captureAnchor(EntityPlayerSP player) {
        anchorX = player.posX;
        anchorY = player.posY;
        anchorZ = player.posZ;
        player.motionX = 0.0D;
        player.motionY = 0.0D;
        player.motionZ = 0.0D;
    }

    /** Packet mode also clears the fall distance it carried into the tick. */
    private void anchor(EntityPlayerSP player) {
        captureAnchor(player);
        player.fallDistance = 0.0F;
    }

    /** Horizontal motion for Packet mode, the same way vanilla turns input into motion. */
    private static double[] inputMotion(EntityPlayerSP player, double speed) {
        float forward = player.movementInput.moveForward;
        float strafe = player.movementInput.moveStrafe;
        float yaw = player.rotationYaw;

        if (forward != 0.0F) {
            if (strafe > 0.0F) {
                yaw += forward > 0.0F ? -45.0F : 45.0F;
            } else if (strafe < 0.0F) {
                yaw += forward > 0.0F ? 45.0F : -45.0F;
            }
            strafe = 0.0F;
            forward = forward > 0.0F ? 1.0F : -1.0F;
        }

        double rad = Math.toRadians(yaw);
        double x = forward * speed * -Math.sin(rad) + strafe * speed * Math.cos(rad);
        double z = forward * speed * Math.cos(rad) - strafe * speed * -Math.sin(rad);
        return new double[]{x, z};
    }

    @Override
    public String getTag() {
        return modeSetting.getDisplayValue();
    }

    /**
     * Flight only starts from the ground. Turning it on in the air leaves it off and says why
     * in chat, so no mode has to cope with an airborne start.
     */
    @Override
    public void setEnabled(boolean enabled) {
        if (enabled && !isEnabled()) {
            EntityPlayerSP player = mc.thePlayer;
            if (player != null && !player.onGround) {
                CommandManager.sendMessage(
                        "\u00a7c[Flight] You must be on the ground to fly.");
                return;
            }
        }
        super.setEnabled(enabled);
    }

    @Override
    public void onEnable() {
        wasFlying = mc.thePlayer != null && mc.thePlayer.capabilities.isFlying;
        packetFlying = false;
        spoofTicks = 0;
        vulcanFlying = false;
        resetRewound();
        resetNcp();

        activeMode = modeSetting.getValue();
        if (activeMode == null) activeMode = MODE_VANILLA;
        vulcanHolding = MODE_VULCAN.equals(activeMode);
        if (mc.thePlayer == null) return;

        if (MODE_VANILLA.equals(activeMode)) {
            mc.thePlayer.capabilities.isFlying = true;
            return;
        }

        if (rewound()) {
            // Rewound creates its own damage on activation, so creative flight must not
            // short-circuit the launch.
            mc.thePlayer.capabilities.isFlying = false;
            startRewound(mc.thePlayer);
        }

        if (vulcan()) {
            // Creative flight would make vulcanStart bail out on every tick.
            mc.thePlayer.capabilities.isFlying = false;
        }

        if (ncp()) {
            // NCP moves the client itself; creative flight would make it bail out.
            mc.thePlayer.capabilities.isFlying = false;
            resetNcp();
            armNcpChannel();
            activeNcpMode = ncpSelection();
            if (NCP_OLD_2.equals(ncpModeSetting.getValue())) beginNcpOld2(mc.thePlayer);
        }

        if (packet() && startClipSetting.getValue() && mc.thePlayer.onGround) {
            // Packet mode needs air under the player; lift off the ground instead of
            // waiting for a jump the server may reject as flying.
            mc.thePlayer.setPosition(mc.thePlayer.posX, mc.thePlayer.posY + START_CLIP,
                    mc.thePlayer.posZ);
            mc.thePlayer.motionY = 0.0D;
        }
    }

    @Override
    public void onDisable() {
        packetFlying = false;
        vulcanFlying = false;
        vulcanHolding = false;
        flushVulcan();
        resetRewound();
        resetNcp();
        if (mc.thePlayer == null) return;
        // Rise's Damage fly stops horizontal velocity on disable; vertical velocity is left
        // to vanilla.
        mc.thePlayer.motionX = 0.0D;
        mc.thePlayer.motionZ = 0.0D;
        mc.thePlayer.capabilities.isFlying = mc.thePlayer.capabilities.allowFlying && wasFlying;
    }

    private void flushVulcan() {
        flush();
    }

    private static final class HeldVulcanPacket {

        private final Packet packet;
        private final long queuedAt;

        private HeldVulcanPacket(Packet packet, long queuedAt) {
            this.packet = packet;
            this.queuedAt = queuedAt;
        }
    }

    /**
     * Outbound: Old NCP's Y nudge (Rise's PreMotion raises the outgoing Y by 1.0E-5 plus a
     * small jitter) and Old NCP 2's ground flag. The client position is untouched, so the
     * change exists only in what the server reads.
     */
    private void onOutbound(PacketBus.Event event) {
        Packet packet = event.packet();
        if (!ncpArmed || !(packet instanceof C03PacketPlayer)) return;
        C03PacketPlayer movement = (C03PacketPlayer) packet;
        if (ncpGroundSpoof) movement = grounded(movement);
        double offset = ncpPacketOffset;
        if (offset != 0.0D && movement.isMoving()) {
            movement = raised(movement, movement.getPositionY() + offset);
        }
        if (movement != packet) event.replace(movement);
    }

    /** Inbound: Rewound's velocity cancel and set-back reset, plus NCP clip's teleport cancel. */
    private void onInbound(PacketBus.Event event) {
        Packet packet = event.packet();
        // During the ritual wait the knockback belongs to the damage, not to the fly, so it
        // is delivered instead of cancelled.
        if (rewoundArmed && !rewoundWaitingDamage && rewoundEntityId != -1
                && packet instanceof S12PacketEntityVelocity
                && ((S12PacketEntityVelocity) packet).getEntityID() == rewoundEntityId) {
            // LiquidBounce cancels the server's knockback while the fly owns the motion.
            event.cancel();
        }
        if (rewoundArmed && packet instanceof S08PacketPlayerPosLook) {
            // This runs on Netty's event loop. Hand the reset to the client tick instead of
            // writing the fly's fields from here.
            rewoundSetbackPending = true;
        }
        if (ncpArmed && ncpTeleport && packet instanceof S08PacketPlayerPosLook) {
            // Rise's TeleportEvent cancel in Latest NCP Clip.
            ncpTeleport = false;
            event.cancel();
        }
    }

    // ------------------------------------------------------------------
    // Stride (Visuals)
    // ------------------------------------------------------------------

    /**
     * Stride: LiquidBounce's Fly visual does not drive the limb swing. It caps the player's
     * stride force at 0.1 of the horizontal movement distance, which in 1.8.9 is cameraYaw:
     * the first-person view bob and the local cape's walking sway. Only the frame being
     * rendered is changed, and the fields are put back once the world has been drawn.
     */
    @SubscribeEvent
    public void onStrideRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            if (!isEnabled() || !strideSetting.getValue()) return;
            EntityPlayerSP player = mc.thePlayer;
            if (player == null) return;

            strideSavedCameraYaw = player.cameraYaw;
            strideSavedPrevCameraYaw = player.prevCameraYaw;
            strideOverridden = true;

            float force = strideForce(player);
            player.prevCameraYaw = force;
            player.cameraYaw = force;
        } else if (strideOverridden) {
            strideOverridden = false;
            EntityPlayerSP player = mc.thePlayer;
            if (player == null) return;
            player.cameraYaw = strideSavedCameraYaw;
            player.prevCameraYaw = strideSavedPrevCameraYaw;
        }
    }

    /** LiquidBounce's stride force: the horizontal distance moved this tick, capped at 0.1. */
    private static float strideForce(EntityPlayerSP player) {
        double dx = player.posX - player.prevPosX;
        double dz = player.posZ - player.prevPosZ;
        return Math.min(STRIDE_FORCE_CAP, (float) Math.sqrt(dx * dx + dz * dz));
    }
}
