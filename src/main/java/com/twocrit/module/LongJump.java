package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.MotionArbiter;
import com.twocrit.util.MovementInputStack;
import com.twocrit.util.PacketBus;
import com.twocrit.util.PacketHoldCoordinator;
import com.twocrit.util.TimerArbiter;
import net.minecraft.block.Block;
import net.minecraft.block.BlockSlab;
import net.minecraft.block.BlockSnow;
import net.minecraft.block.BlockStairs;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
import net.minecraft.network.play.client.C09PacketHeldItemChange;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.network.play.server.S12PacketEntityVelocity;
import net.minecraft.network.play.server.S32PacketConfirmTransaction;
import net.minecraft.potion.Potion;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.MovementInput;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Rise's LongJump.
 *
 * <p>Rise builds LongJump as a container of per-anticheat submodes, each with its own settings;
 * this port keeps that shape behind one Mode dropdown. Vanilla jumps to Height and strafes at
 * Speed every tick. NCP reproduces Rise's bunny hop: a 0.4 ground speed, 1.4 on the first air
 * tick, then a divide-by-bunny-friction decay, floored at NoCheatPlus's own horizontal
 * allowance, with an optional glide and timer. Matrix 2 jumps and adds Rise's 0.00348 lift,
 * then snaps to 0.42 and 1.97 once the fall passes a tenth of a block; a position correction is
 * consumed, jumped from and turned off, which is the part that keeps Matrix from rubberbanding.
 * Vulcan is Rise's tick script (jump, two speed multipliers, a 2.0 relaunch and a repeat of it
 * on the way down at -1.53). Vulcan 2 is the 9.9-block position pop with the alternating
 * -0.098/-0.155 descent. Watchdog Glide is the Hypixel glide: a jump from the NCP allowance,
 * fixed 0.33/0.4/0.48 strafes on the first air tick, a 0.0284 lift while descending and two
 * 0.0904 lifts at ticks 11 and 12.</p>
 *
 * <p>Watchdog is Rise's WatchdogLongJump: a projectile in the hotbar is switched to and used
 * while the mode waits, the player cannot move until the server has hit them, the knockback
 * packet (and the transaction confirms around it) is held instead of applied, and it is replayed
 * fifteen air ticks later as the second boost, with a jump from the NCP allowance plus the glide
 * in between. Watchdog 2 is Rise's Watchdog2LongJump: a charged launch. It counts ground ticks
 * while the outgoing position is nudged 0.0625 (0.145 on stairs, slabs and snow) above the feet
 * and flagged airborne, holds the movement packets for the same 500 ms blink, then jumps at tick
 * 66 (34 on a half block), sends one grounded packet, and runs Rise's per-air-tick motion script
 * (the 2.1 boost, the small lifts and the 1.04/1.12 multipliers).</p>
 *
 * <p>1.8.9 has no StrafeEvent, so the modes that write a speed replace the tick instead. At the
 * player tick's start the frozen motion is carried by this module: air drag, then the mode's
 * strafe, then gravity, exactly the order vanilla's moveEntityWithHeading uses with the input
 * taken out. The tick's position is then rewritten from where the player started, which is what
 * Flight's packet modes do, and the server receives that position in the same movement packet.
 * The body's own motion is zeroed for the tick, so the input cannot add speed on top of the
 * mode's. Vulcan, Vulcan 2 and the two Watchdog modes only touch the body's motion and let
 * vanilla move the player; the Watchdog modes also zero the movement input so vanilla cannot
 * add its own acceleration to a speed they just set.</p>
 *
 * <p>Rise's Watchdog 2 overlay (its bloom boxes), progress bar, notifications, smooth camera and
 * silent rotation lock are not reproduced, nor is the item-damage component's downward aim; the
 * movement, packet hold and hotbar behaviour are. Rise's Watchdog Water 1.18+, Fire Ball, the
 * two Watchdog Fire Balls, Bloxd and Grim are still not included: they drive Rise-only
 * components (packetless damage, the item-damage projectile launch and ViaVersion protocol
 * writes) that this client does not have.</p>
 */
public class LongJump extends Module implements PacketHoldCoordinator.Holder {

    public static final String MODE_VANILLA = "Vanilla";
    public static final String MODE_MATRIX2 = "Matrix 2";
    public static final String MODE_NCP = "NCP";
    public static final String MODE_VULCAN = "Vulcan";
    public static final String MODE_WATCHDOG_GLIDE = "Watchdog Glide";
    public static final String MODE_VULCAN2 = "Vulcan 2";
    public static final String MODE_WATCHDOG = "Watchdog";
    public static final String MODE_WATCHDOG2 = "Watchdog 2";

    /** Vanilla's gravity and horizontal drag, applied by hand because the tick is replaced. */
    private static final double GRAVITY = 0.08D;
    private static final double AIR_DRAG = 0.91D;

    // NCP: Rise's NCPMode constants, plus NoCheatPlus's horizontal allowances.
    private static final double NCP_JUMP_LIFT = 0.017D;
    private static final double NCP_GLIDE_SCALE = 100.0D;
    private static final double NCP_ALLOWED_WEB = 0.105D;
    private static final double NCP_ALLOWED_LIQUID = 0.11500000208616258D;
    private static final double NCP_ALLOWED_SNEAK = 0.0663000026345253D;
    private static final double NCP_ALLOWED_WALK = 0.221D;
    private static final double NCP_ALLOWED_SLOWNESS = 0.29D;
    private static final float NCP_SPRINT_MOD = 1.3F;
    private static final double[] NCP_DEPTH_STRIDER = {
            1.0D,
            0.1645D / NCP_ALLOWED_LIQUID / NCP_ALLOWED_WALK,
            0.1995D / NCP_ALLOWED_LIQUID / NCP_ALLOWED_WALK,
            1.0D / NCP_ALLOWED_LIQUID
    };

    // Watchdog Glide and Watchdog share Rise's fixed strafes and lift.
    private static final double GLIDE_LIFT = 0.0284D;
    private static final double GLIDE_STEP_LIFT = 0.0904D;
    private static final double GLIDE_STRAFE_DEFAULT = 0.33D;
    private static final double GLIDE_STRAFE_ONE = 0.4D;
    private static final double GLIDE_STRAFE_TWO = 0.48D;
    // EntityUtils.useDiagonalSpeed: the correction a single held direction gets.
    private static final double DIAGONAL_GROUND = 0.0026000750109401644D;
    private static final double DIAGONAL_AIR = 5.199896488849598E-4D;

    // Matrix 2.
    private static final double MATRIX_LIFT = 0.00348D;
    private static final double MATRIX_RELAUNCH = 0.42D;
    private static final double MATRIX_STRAFE = 1.97D;
    private static final float MATRIX_FALL_TRIGGER = 0.1F;

    // Vulcan: the tick script's values.
    private static final float VULCAN_FIRST_BOOST = 1.3F;
    private static final float VULCAN_SECOND_BOOST = 1.05F;
    private static final double VULCAN_RELAUNCH = 2.0D;
    private static final double VULCAN_RELAUNCH_STEP = 0.04D;
    private static final double VULCAN_GLIDE = -0.09800000190735147D;
    private static final double VULCAN_REPEAT_MIN = -1.54D;
    private static final double VULCAN_REPEAT_MAX = -1.53D;
    private static final double VULCAN_LOW_MIN = -0.52D;
    private static final double VULCAN_LOW_MAX = -0.51D;

    // Vulcan 2: the position pop and its alternating descent.
    private static final double VULCAN2_POP = 9.9D;
    private static final double VULCAN2_SLOW_FALL = -0.098D;
    private static final double VULCAN2_FAST_FALL = -0.155D;

    // Watchdog: Rise's WatchdogLongJump constants.
    private static final int WATCHDOG_HURT_STAGE = 999;
    private static final int WATCHDOG_RELEASE_TICK = 15;
    private static final double WATCHDOG_STRAFE_TWO = 0.475D;
    private static final double WATCHDOG_STRAFE_ONE = 0.395D;
    private static final int[] WATCHDOG_USE_TICKS = {3, 4, 5, 6};

    // Watchdog 2: Rise's Watchdog2LongJump constants.
    private static final int WD2_GROUND_JUMP_TICK = 66;
    private static final int WD2_GROUND_BOOST_TICK = 67;
    private static final int WD2_HALF_JUMP_TICK = 34;
    private static final int WD2_HALF_BOOST_TICK = 35;
    private static final double WD2_STEP = 0.0625D;
    private static final double WD2_HALF_STEP = 0.145D;
    private static final float WD2_TIMER = 0.5F;
    private static final long WD2_BLINK_MILLIS = 500L;
    private static final double WD2_LIFT = 0.0283D;

    private final ModeSetting modeSetting = new ModeSetting("Mode", new String[]{
            MODE_VANILLA, MODE_MATRIX2, MODE_NCP, MODE_VULCAN, MODE_WATCHDOG_GLIDE,
            MODE_VULCAN2, MODE_WATCHDOG, MODE_WATCHDOG2}, 0);
    private final BooleanSetting autoDisableSetting = new BooleanSetting("Auto Disable", true);
    private final SliderSetting heightSetting = new SliderSetting("Height", 0.5D, 0.1D, 1.0D, 0.01D);
    private final SliderSetting speedSetting = new SliderSetting("Speed", 1.0D, 0.1D, 9.5D, 0.1D);
    private final SliderSetting bunnyFrictionSetting =
            new SliderSetting("Bunny Friction", 159.9D, 59.0D, 259.0D, 0.1D);
    private final SliderSetting groundSpeedSetting =
            new SliderSetting("Ground Speed", 0.4D, 0.1D, 3.0D, 0.1D);
    private final SliderSetting jumpSpeedSetting =
            new SliderSetting("Jump Speed", 1.4D, 0.0D, 3.0D, 0.1D);
    private final SliderSetting glideSetting = new SliderSetting("Glide", 0.0D, 0.0D, 3.0D, 0.5D);
    private final SliderSetting timerNcpSetting =
            new SliderSetting("Timer Speed", "Timer", 1.0D, 0.1D, 10.0D, 0.1D);
    private final BooleanSetting wd2TimerSetting = new BooleanSetting("Timer", false);
    private final SliderSetting wd2DelayBoostSetting =
            new SliderSetting("Delay Boost", 2, 0, 8, 1);
    private final BooleanSetting wd2MoveSetting = new BooleanSetting("Allow Damage Move", false);

    private final Minecraft mc = Minecraft.getMinecraft();

    private String activeMode;
    /** Rise's NCP decay state, kept across ticks. */
    private double ncpSpeed;
    private boolean ncpReset;
    /** The motion this module carries while it owns the tick. */
    private double motionX;
    private double motionY;
    private double motionZ;
    private boolean anchored;
    private double anchorX;
    private double anchorY;
    private double anchorZ;
    private float entryFall;
    private int offGroundTicks;
    private boolean wasAirborne;
    /** Vulcan and Vulcan 2 count from the tick the module was switched on. */
    private int modeTicks;

    // Watchdog: the wait, the held knockback and the second boost.
    private int wdTicks;
    private int wdStage;
    private volatile boolean wdActive;
    private volatile boolean wdLaunched;
    private int wdPreviousSlot = -1;
    private final Object wdLock = new Object();
    private final List<Packet> wdHeld = new ArrayList<>();

    // Watchdog 2: the charge, its packet nudge and the 500 ms blink.
    private int wd2Ticks;
    private int wd2JumpTick = WD2_GROUND_JUMP_TICK;
    private int wd2BoostTick = WD2_GROUND_BOOST_TICK;
    private boolean wd2HalfBlock;
    private volatile boolean wd2Launched;
    private volatile boolean wd2Holding;
    private volatile double wd2NudgeY;
    private final Object wd2Lock = new Object();
    private final Deque<HeldMovement> wd2Queue = new ArrayDeque<>();

    private boolean inputInstalled;

    public LongJump() {
        super("LongJump", Category.MOVEMENT);
        settings.add(modeSetting);
        settings.add(autoDisableSetting);
        settings.add(heightSetting);
        settings.add(speedSetting);
        settings.add(bunnyFrictionSetting);
        settings.add(groundSpeedSetting);
        settings.add(jumpSpeedSetting);
        settings.add(glideSetting);
        settings.add(timerNcpSetting);
        settings.add(wd2TimerSetting);
        settings.add(wd2DelayBoostSetting);
        settings.add(wd2MoveSetting);
        PacketBus.subscribe("LongJump.matrix", PacketBus.Direction.INBOUND, 55,
                this::onMatrixInbound);
        PacketBus.subscribe("LongJump.watchdog", PacketBus.Direction.INBOUND, 56,
                this::onWatchdogInbound);
        PacketHoldCoordinator.register("LongJump.watchdog2",
                PacketHoldCoordinator.Direction.OUTBOUND, 105, this);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == heightSetting || setting == speedSetting) return vanilla();
        if (setting == bunnyFrictionSetting || setting == groundSpeedSetting
                || setting == jumpSpeedSetting || setting == glideSetting
                || setting == timerNcpSetting) {
            return ncp();
        }
        if (setting == wd2TimerSetting || setting == wd2DelayBoostSetting
                || setting == wd2MoveSetting) {
            return watchdog2();
        }
        return super.isSettingVisible(setting);
    }

    private boolean vanilla() {
        return MODE_VANILLA.equals(modeSetting.getValue());
    }

    private boolean ncp() {
        return MODE_NCP.equals(modeSetting.getValue());
    }

    private boolean watchdog() {
        return MODE_WATCHDOG.equals(modeSetting.getValue());
    }

    private boolean watchdog2() {
        return MODE_WATCHDOG2.equals(modeSetting.getValue());
    }

    /**
     * Declares LongJump's claim on the tick before any movement module writes. Flight outranks
     * it; Speed yields to it, because this module replaces the whole tick rather than tuning the
     * walk.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onDeclareMotion(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        if (event.player == null || event.player != mc.thePlayer) return;
        if (!isEnabled()) return;
        MotionArbiter.request("LongJump", MotionArbiter.PRIORITY_LONG_JUMP);
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        if (event.player == null || event.player != mc.thePlayer) return;

        EntityPlayerSP player = mc.thePlayer;
        if (!isEnabled() || player == null || mc.theWorld == null
                || mc.playerController == null) {
            anchored = false;
            uninstallInput();
            return;
        }
        if (player.isDead || player.getHealth() <= 0.0F) {
            anchored = false;
            return;
        }

        String mode = modeSetting.getValue();
        if (mode == null) mode = MODE_VANILLA;
        if (!mode.equals(activeMode)) switchMode(mode, player);
        // Rise's Vulcan only starts from the ground, and switches itself back off otherwise.
        if (!isEnabled()) return;

        if (!MotionArbiter.owns("LongJump")) {
            uninstallInput();
            return;
        }

        // Rise excludes the two Watchdog modes from the generic landing disable; they decide
        // for themselves when the jump is over.
        boolean watchdogMode = MODE_WATCHDOG.equals(mode) || MODE_WATCHDOG2.equals(mode);
        if (!watchdogMode && autoDisableSetting.getValue() && wasAirborne && player.onGround) {
            setEnabled(false);
            return;
        }
        wasAirborne = !player.onGround;
        offGroundTicks = player.onGround ? 0 : offGroundTicks + 1;

        if (watchdogMode) {
            installInput();
        } else {
            uninstallInput();
        }

        if (MODE_WATCHDOG.equals(mode)) {
            tickWatchdog(player);
            return;
        }
        if (MODE_WATCHDOG2.equals(mode)) {
            tickWatchdog2(player);
            return;
        }
        if (MODE_VULCAN.equals(mode)) {
            tickVulcan(player);
            return;
        }
        if (MODE_VULCAN2.equals(mode)) {
            tickVulcan2(player);
            return;
        }

        beginReplacedTick(player);
        if (MODE_VANILLA.equals(mode)) {
            tickVanilla(player);
        } else if (MODE_NCP.equals(mode)) {
            tickNcp(player);
        } else if (MODE_WATCHDOG_GLIDE.equals(mode)) {
            tickWatchdogGlide(player);
        } else if (MODE_MATRIX2.equals(mode)) {
            tickMatrix2(player);
        }
        // Vanilla's moveEntityWithHeading applies gravity after the strafe event.
        motionY -= GRAVITY;
    }

    /** Restores the real keys once the tick that zeroed the input is over. */
    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        uninstallInput();
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || !isEnabled()) return;
        if (!watchdog() && !watchdog2()) return;
        player.moveForward = keyForward();
        player.moveStrafing = keyStrafe();
    }

    /**
     * Takes the tick over: remembers where the body started so PlayerTickEvent's end can put it
     * back, and drops the motion and fall distance the game's own movement would contribute.
     * The carried motion is dragged here, which is where vanilla applies friction: after the
     * previous tick's move.
     */
    private void beginReplacedTick(EntityPlayerSP player) {
        motionX *= AIR_DRAG;
        motionZ *= AIR_DRAG;

        anchorX = player.posX;
        anchorY = player.posY;
        anchorZ = player.posZ;
        entryFall = player.fallDistance;
        player.motionX = 0.0D;
        player.motionY = 0.0D;
        player.motionZ = 0.0D;
        player.fallDistance = 0.0F;
        anchored = true;
    }

    /**
     * Applies the mode's motion to the real position, from the tick's anchor, before vanilla
     * builds the outgoing movement packet. Whatever vanilla moved during the tick is discarded,
     * so the packet carries the mode's jump and nothing else.
     */
    @SubscribeEvent
    public void onPlayerTickEnd(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (event.player == null || event.player != mc.thePlayer) return;
        if (!anchored) return;
        anchored = false;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return;

        player.setPosition(anchorX, anchorY, anchorZ);
        player.fallDistance = entryFall;
        player.motionX = motionX;
        player.motionY = motionY;
        player.motionZ = motionZ;
        player.moveEntity(motionX, motionY, motionZ);
        motionX = player.motionX;
        motionY = player.motionY;
        motionZ = player.motionZ;
    }

    /** Rise's VanillaLongJump: hold Height while grounded, then move at Speed every tick. */
    private void tickVanilla(EntityPlayerSP player) {
        if (player.onGround) motionY = heightSetting.getValue();
        strafe(player, speedSetting.getValue());
    }

    /**
     * Rise's NCPLongJump. The ground tick writes its own jump motion and the configured ground
     * speed; the first air tick switches to the jump speed; every later tick decays by the
     * bunny friction. The strafe is never below NoCheatPlus's allowance for the player's state,
     * a glide lifts a real fall, and touching a wall resets the speed to that allowance.
     */
    private void tickNcp(EntityPlayerSP player) {
        double allowed = ncpAllowedHorizontalDistance(player);

        if (moving()) {
            switch (offGroundTicks) {
                case 0:
                    motionY = jumpMotion(player) + NCP_JUMP_LIFT;
                    ncpSpeed = groundSpeedSetting.getValue();
                    break;
                case 1:
                    ncpSpeed = jumpSpeedSetting.getValue();
                    break;
                default:
                    ncpSpeed -= ncpSpeed / bunnyFrictionSetting.getValue();
                    break;
            }
            TimerArbiter.request("LongJump", TimerArbiter.PRIORITY_LONG_JUMP,
                    (float) timerNcpSetting.getValue());
            ncpReset = false;
        } else if (!ncpReset) {
            ncpSpeed = allowed;
            TimerArbiter.release("LongJump");
            ncpReset = true;
        }

        if (player.fallDistance > 0.0F) {
            motionY += glideSetting.getValue() / NCP_GLIDE_SCALE;
        }
        if (player.isCollidedHorizontally) ncpSpeed = allowed;

        strafe(player, Math.max(ncpSpeed, allowed) + Math.random() / 2000.0D);
    }

    /**
     * Rise's WatchdogGlideLongJump. A jump off the NCP allowance on the ground, the fixed
     * strafe on the first air tick, a diagonal correction, and the small lift that keeps the
     * glide under Watchdog's fall check.
     */
    private void tickWatchdogGlide(EntityPlayerSP player) {
        if (player.onGround) {
            strafe(player, ncpAllowedHorizontalDistance(player) - 0.001D);
            jump(player);
        }

        if (offGroundTicks == 1) {
            strafe(player, glideStrafe(player));
            jump(player);
        }

        diagonalCorrection(player);
        if (motionY <= 0.0D) motionY += GLIDE_LIFT;
        if (offGroundTicks == 11 || offGroundTicks == 12) motionY += GLIDE_STEP_LIFT;
    }

    /** The first air tick's strafe, chosen by the Speed potion's level. */
    private static double glideStrafe(EntityPlayerSP player) {
        if (!player.isPotionActive(Potion.moveSpeed)) return GLIDE_STRAFE_DEFAULT;
        int level = player.getActivePotionEffect(Potion.moveSpeed).getAmplifier() + 1;
        if (level >= 2) return GLIDE_STRAFE_TWO;
        if (level == 1) return GLIDE_STRAFE_ONE;
        return GLIDE_STRAFE_DEFAULT;
    }

    /**
     * Rise's Matrix2LongJump. Every ground tick jumps; once a block of air is behind the jump
     * the arc gets a small lift, and a fall past a tenth of a block is caught with a fresh
     * 0.42 relaunch at 1.97. A server correction is taken over instead of applied, jumped from,
     * and the module switches itself off, which is how the mode keeps Matrix from pulling the
     * player back.
     */
    private void tickMatrix2(EntityPlayerSP player) {
        if (player.onGround) jump(player);
        if (offGroundTicks > 1) motionY += MATRIX_LIFT;
        if (player.fallDistance > MATRIX_FALL_TRIGGER) {
            motionY = MATRIX_RELAUNCH;
            strafe(player, MATRIX_STRAFE);
        }
    }

    /** Rise's VulcanLongJump: a fixed tick script that relaunches itself on the way down. */
    private void tickVulcan(EntityPlayerSP player) {
        modeTicks++;
        if (modeTicks == 1) {
            player.jump();
        } else if (modeTicks == 4) {
            player.motionX *= VULCAN_FIRST_BOOST;
            player.motionZ *= VULCAN_FIRST_BOOST;
        } else if (modeTicks == 5) {
            player.motionX *= VULCAN_SECOND_BOOST;
            player.motionZ *= VULCAN_SECOND_BOOST;
        } else if (modeTicks == 10) {
            player.motionY = VULCAN_RELAUNCH;
        } else if (modeTicks == 11) {
            player.motionY += VULCAN_RELAUNCH_STEP;
        } else if (modeTicks == 40) {
            player.motionY = VULCAN_GLIDE;
        } else if (modeTicks == 62) {
            player.onGround = true;
            player.jump();
        }

        if (player.motionY < VULCAN_REPEAT_MAX && player.motionY > VULCAN_REPEAT_MIN) {
            player.onGround = true;
            player.jump();
        }
        if (player.motionY < VULCAN_LOW_MAX && player.motionY > VULCAN_LOW_MIN) {
            player.motionY = VULCAN_RELAUNCH;
        }
    }

    /** Rise's Vulcan2LongJump: the position pop, three flat ticks, then the descent. */
    private void tickVulcan2(EntityPlayerSP player) {
        modeTicks++;
        if (modeTicks == 1) {
            player.motionY = 0.0D;
            player.onGround = true;
            player.setPosition(player.posX, player.posY + VULCAN2_POP, player.posZ);
        }

        if (modeTicks > 0 && modeTicks <= 3) {
            player.motionY = 0.0D;
            player.onGround = true;
        }

        if (modeTicks > 3 && modeTicks % 2 == 0 && !player.onGround) {
            player.motionY = VULCAN2_FAST_FALL;
        } else if (modeTicks % 2 != 0 || player.onGround) {
            player.motionY = VULCAN2_SLOW_FALL;
        }
    }

    /**
     * Rise's WatchdogLongJump. The mode idles on the ground, using the projectile it selected,
     * until the server hits the player; then it hops off NoCheatPlus's allowance and keeps the
     * glide alive. The knockback that produced the hit is held instead of applied and replayed
     * on the fifteenth air tick, which is the second boost the mode exists for.
     */
    private void tickWatchdog(EntityPlayerSP player) {
        wdTicks++;
        if (player.hurtTime > 0) wdStage = WATCHDOG_HURT_STAGE;

        // Rise's ItemDamageComponent, reduced to the use packets it sends while waiting.
        if (wdStage < WATCHDOG_HURT_STAGE && usesProjectileThisTick()) useHeldItem(player);

        if (wdActive && offGroundTicks == WATCHDOG_RELEASE_TICK) {
            wdActive = false;
            wdLaunched = true;
            releaseWatchdogPackets();
        }

        if (player.onGround && wdStage >= WATCHDOG_HURT_STAGE && wdActive) {
            strafeDirect(player, ncpAllowedHorizontalDistance(player) - 0.01D);
            player.jump();
        }
        if (player.onGround) {
            strafeDirect(player, ncpAllowedHorizontalDistance(player) - 0.001D);
            player.jump();
        }
        if (offGroundTicks == 1) {
            strafeDirect(player, watchdogStrafe(player));
            player.jump();
        }
        diagonalCorrectionDirect(player);
        if (player.motionY <= 0.0D) player.motionY += GLIDE_LIFT;
        if (offGroundTicks == 11 || offGroundTicks == 12) player.motionY += GLIDE_STEP_LIFT;

        // PostStrafe: nothing moves horizontally until the server has hit the player.
        if (wdStage < WATCHDOG_HURT_STAGE) {
            player.motionX = 0.0D;
            player.motionZ = 0.0D;
        }

        if (autoDisableSetting.getValue() && player.onGround
                && wdStage >= WATCHDOG_HURT_STAGE && !wdActive) {
            setEnabled(false);
        }
    }

    private boolean usesProjectileThisTick() {
        for (int tick : WATCHDOG_USE_TICKS) {
            if (wdTicks == tick) return true;
        }
        return false;
    }

    /** Rise's strafe on the first air tick: fixed by potion level, else the carried speed. */
    private static double watchdogStrafe(EntityPlayerSP player) {
        if (player.isPotionActive(Potion.moveSpeed)) {
            int level = player.getActivePotionEffect(Potion.moveSpeed).getAmplifier() + 1;
            if (level >= 2) return WATCHDOG_STRAFE_TWO;
            if (level == 1) return WATCHDOG_STRAFE_ONE;
        }
        return Math.hypot(player.motionX, player.motionZ);
    }

    /**
     * Rise's Watchdog2LongJump. The charge nudges the outgoing position 0.0625 (0.145 on a half
     * block) above the feet, alternates a tiny random offset, flags the packet airborne and
     * holds the movement in Rise's 500 ms blink. It jumps on the last charge tick off the NCP
     * allowance, sends one grounded packet at the boost tick and then follows Rise's per-air-tick
     * motion script.
     */
    private void tickWatchdog2(EntityPlayerSP player) {
        wd2Ticks++;
        wd2NudgeY = 0.0D;

        if (isOnHalfBlock(player)) {
            wd2HalfBlock = true;
            wd2BoostTick = WD2_HALF_BOOST_TICK;
            wd2JumpTick = WD2_HALF_JUMP_TICK;
        } else if (player.onGround) {
            wd2BoostTick = WD2_GROUND_BOOST_TICK;
            wd2JumpTick = WD2_GROUND_JUMP_TICK;
        }

        if (wd2Ticks < wd2BoostTick) {
            if (player.onGround && (wd2Ticks > 7 || !wd2MoveSetting.getValue())) {
                player.motionX = 0.0D;
                player.motionZ = 0.0D;
            }
            if (player.onGround && wd2Ticks > 3) {
                wd2NudgeY = wd2Ticks % 2 != 0
                        ? (wd2HalfBlock ? WD2_HALF_STEP : WD2_STEP)
                        : Math.random() / 5000.0D;
            }
            if (wd2Ticks == wd2JumpTick) {
                strafeDirect(player, watchdog2Strafe(player));
                player.jump();
            }
        } else if (wd2Ticks == wd2BoostTick) {
            if (mc.getNetHandler() != null) {
                mc.getNetHandler().addToSendQueue(new C03PacketPlayer(true));
            }
            wd2Launched = true;
        }

        int blinkUntil = wd2BoostTick + (int) wd2DelayBoostSetting.getValue();
        if (wd2Ticks < blinkUntil) {
            wd2Holding = true;
        } else if (wd2Holding) {
            wd2Holding = false;
            releaseWatchdog2Packets(true);
        } else {
            releaseWatchdog2Packets(false);
        }

        // Rise's Timer option halves the tick rate once the boost has fired.
        if (wd2Launched && wd2TimerSetting.getValue()) {
            TimerArbiter.request("LongJump.watchdog2", TimerArbiter.PRIORITY_LONG_JUMP,
                    WD2_TIMER);
        }

        int air = offGroundTicks;
        if (air > 10 && player.motionY <= 0.0D && !moving()) {
            player.motionX = 0.0D;
            player.motionZ = 0.0D;
        }
        if (((air > 3 && air < 38) || (air > 37 && player.motionY <= 0.0D))
                && wd2Ticks > 40) {
            player.motionY += WD2_LIFT;
        }

        switch (air) {
            case 1:
                player.motionX *= 2.1D;
                player.motionZ *= 2.1D;
                // Rise's case 1 has no break and falls into the case 6 motion.
            case 6:
                player.motionY = 0.031D;
                break;
            case 7:
                player.motionX *= 1.02D;
                player.motionZ *= 1.02D;
                player.motionY = 0.01D;
                break;
            case 8:
                player.motionX *= 1.01D;
                player.motionZ *= 1.01D;
                player.motionY = 0.0D;
                break;
            case 9:
                player.motionY += 0.015D;
                break;
            case 10:
                player.motionX *= 1.12D;
                player.motionZ *= 1.12D;
                player.motionY += 0.015D;
                break;
            case 11:
            case 12:
                player.motionY = 0.0D;
                player.motionX *= 1.04D;
                player.motionZ *= 1.04D;
                break;
            case 13:
            case 15:
                player.motionY += 0.01D;
                break;
            case 14:
                player.motionY += 0.015D;
                break;
            case 18:
                player.motionY += 0.032D;
                break;
            default:
                break;
        }

        if (autoDisableSetting.getValue() && player.onGround
                && ((wd2Ticks > WD2_GROUND_BOOST_TICK && !wd2HalfBlock)
                || (wd2Ticks > 40 && wd2HalfBlock))) {
            setEnabled(false);
        }
    }

    /** Rise's jump-time strafe: the NCP allowance, a little tighter on Speed I. */
    private static double watchdog2Strafe(EntityPlayerSP player) {
        if (player.isPotionActive(Potion.moveSpeed)) {
            int level = player.getActivePotionEffect(Potion.moveSpeed).getAmplifier() + 1;
            if (level == 1) return ncpAllowedHorizontalDistance(player) - 0.045D;
        }
        return ncpAllowedHorizontalDistance(player) - 0.01D;
    }

    /** Rise's half-block launch check: stairs, snow, or a slab the player is standing on top of. */
    private static boolean isOnHalfBlock(EntityPlayerSP player) {
        AxisAlignedBB box = player.getEntityBoundingBox();
        for (double x = box.minX; x < box.maxX; x += 0.3D) {
            for (double z = box.minZ; z < box.maxZ; z += 0.3D) {
                Block block = player.worldObj.getBlockState(
                        new BlockPos(x, box.minY - 0.05D, z)).getBlock();
                if (block instanceof BlockStairs || block instanceof BlockSnow) return true;
                if (block instanceof BlockSlab
                        && Math.abs(player.posY - Math.round(player.posY)) <= 0.03D) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Sends the use packet Rise's item-damage component sends with the held projectile. */
    private void useHeldItem(EntityPlayerSP player) {
        if (mc.getNetHandler() == null) return;
        ItemStack held = player.getHeldItem();
        if (held == null) return;
        mc.getNetHandler().addToSendQueue(new C08PacketPlayerBlockPlacement(held));
    }

    /**
     * Rise's PlayerUtil.fakeDamage is not part of this port, and Matrix 2's correction cancel
     * is the only correction hook. The correction would have moved the player; taking it over
     * keeps that move, but the jump and the switch-off only happen while Matrix 2 is selected.
     */
    private void onMatrixInbound(PacketBus.Event event) {
        if (!(event.packet() instanceof S08PacketPlayerPosLook)) return;
        if (!isEnabled() || !MODE_MATRIX2.equals(modeSetting.getValue())) return;

        final S08PacketPlayerPosLook packet = (S08PacketPlayerPosLook) event.packet();
        event.cancel();
        final EntityPlayerSP player = mc.thePlayer;
        final float yaw = player == null ? 0.0F : player.rotationYaw;
        final float pitch = player == null ? 0.0F : player.rotationPitch;

        // The bus runs on the connection's event loop, so the client state waits for the game.
        mc.addScheduledTask(() -> {
            EntityPlayerSP local = mc.thePlayer;
            if (local == null) return;
            if (mc.getNetHandler() != null) {
                mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C06PacketPlayerPosLook(
                        packet.getX(), packet.getY(), packet.getZ(), yaw, pitch, false));
            }
            local.setPosition(packet.getX(), packet.getY(), packet.getZ());
            if (!isEnabled() || !MODE_MATRIX2.equals(modeSetting.getValue())) return;
            local.jump();
            setEnabled(false);
        });
    }

    /**
     * Watchdog's packet hold: the player's knockback is taken off the wire, and the transaction
     * confirms that would otherwise let the server drop it are held with it. Nothing is replayed
     * until the fifteenth air tick.
     */
    private void onWatchdogInbound(PacketBus.Event event) {
        if (!isEnabled() || !MODE_WATCHDOG.equals(modeSetting.getValue())) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return;

        Packet packet = event.packet();
        if (packet instanceof S12PacketEntityVelocity) {
            S12PacketEntityVelocity velocity = (S12PacketEntityVelocity) packet;
            if (velocity.getEntityID() != player.getEntityId()) return;
            event.cancel();
            if (wdLaunched) return;
            wdActive = true;
            holdWatchdogPacket(packet);
        } else if (packet instanceof S32PacketConfirmTransaction) {
            if (!wdActive) return;
            event.cancel();
            holdWatchdogPacket(packet);
        }
    }

    private void holdWatchdogPacket(Packet packet) {
        synchronized (wdLock) {
            wdHeld.add(packet);
        }
    }

    private void releaseWatchdogPackets() {
        List<Packet> packets;
        synchronized (wdLock) {
            if (wdHeld.isEmpty()) return;
            packets = new ArrayList<>(wdHeld);
            wdHeld.clear();
        }
        for (Packet packet : packets) {
            PacketBus.deliver(packet);
        }
    }

    @Override
    public boolean holds(PacketHoldCoordinator.Direction direction) {
        return direction == PacketHoldCoordinator.Direction.OUTBOUND && wd2Holding;
    }

    @Override
    public boolean hold(PacketHoldCoordinator.Direction direction, Packet packet) {
        if (direction != PacketHoldCoordinator.Direction.OUTBOUND || !wd2Holding) return false;
        if (!(packet instanceof C03PacketPlayer)) return false;

        Packet queued = packet;
        double nudge = wd2NudgeY;
        if (nudge != 0.0D) queued = nudged((C03PacketPlayer) packet, nudge);
        synchronized (wd2Lock) {
            wd2Queue.addLast(new HeldMovement(queued, System.currentTimeMillis()));
        }
        return true;
    }

    /** Rewrites a position packet at a raised Y, keeping its rotation and clearing its ground flag. */
    private static Packet nudged(C03PacketPlayer packet, double nudge) {
        if (packet instanceof C03PacketPlayer.C06PacketPlayerPosLook) {
            return new C03PacketPlayer.C06PacketPlayerPosLook(packet.getPositionX(),
                    packet.getPositionY() + nudge, packet.getPositionZ(), packet.getYaw(),
                    packet.getPitch(), false);
        }
        if (packet instanceof C03PacketPlayer.C04PacketPlayerPosition) {
            return new C03PacketPlayer.C04PacketPlayerPosition(packet.getPositionX(),
                    packet.getPositionY() + nudge, packet.getPositionZ(), false);
        }
        return packet;
    }

    /** Releases the blink queue, oldest first; {@code all} ignores the 500 ms window. */
    private void releaseWatchdog2Packets(boolean all) {
        long now = System.currentTimeMillis();
        List<Packet> release = null;
        synchronized (wd2Lock) {
            while (!wd2Queue.isEmpty()) {
                HeldMovement head = wd2Queue.peekFirst();
                if (!all && now - head.queuedAt < WD2_BLINK_MILLIS) break;
                wd2Queue.removeFirst();
                if (release == null) release = new ArrayList<>();
                release.add(head.packet);
            }
        }
        if (release == null) return;
        for (Packet packet : release) {
            PacketHoldCoordinator.release(PacketHoldCoordinator.Direction.OUTBOUND, packet);
        }
    }

    @Override
    public void flush() {
        releaseWatchdog2Packets(true);
        wd2Holding = false;
    }

    @Override
    public void discard() {
        synchronized (wd2Lock) {
            wd2Queue.clear();
        }
        wd2Holding = false;
    }

    @Override
    public void reset() {
        discard();
    }

    /** Vanilla's jump written into the module's motion, including the sprint push. */
    private void jump(EntityPlayerSP player) {
        player.motionX = motionX;
        player.motionZ = motionZ;
        player.jump();
        motionX = player.motionX;
        motionZ = player.motionZ;
        motionY = player.motionY;
    }

    /**
     * Sets the horizontal motion to a speed along the held keys. With no key held the current
     * heading is kept, and a player with no horizontal motion at all is sent along their yaw,
     * which is what Rise's strafe does when a mode calls it without input.
     */
    private void strafe(EntityPlayerSP player, double speed) {
        double[] direction = strafeDirection(player, motionX, motionZ);
        motionX = direction[0] * speed;
        motionZ = direction[1] * speed;
    }

    /** The same strafe for the modes that let vanilla move the body. */
    private void strafeDirect(EntityPlayerSP player, double speed) {
        double[] direction = strafeDirection(player, player.motionX, player.motionZ);
        player.motionX = direction[0] * speed;
        player.motionZ = direction[1] * speed;
    }

    /** Unit direction for a strafe, from the keys or from the motion it is replacing. */
    private double[] strafeDirection(EntityPlayerSP player, double currentX, double currentZ) {
        float forward = keyForward();
        float strafe = keyStrafe();
        double radians;

        if (forward == 0.0F && strafe == 0.0F) {
            double length = Math.hypot(currentX, currentZ);
            radians = length < 1.0E-4D ? Math.toRadians(player.rotationYaw)
                    : Math.atan2(-currentX, currentZ);
        } else {
            float yaw = player.rotationYaw;
            if (forward < 0.0F) yaw += 180.0F;
            float offset = forward < 0.0F ? -45.0F : forward > 0.0F ? 45.0F : 90.0F;
            if (strafe > 0.0F) yaw -= offset;
            if (strafe < 0.0F) yaw += offset;
            radians = Math.toRadians(yaw);
        }
        return new double[]{-Math.sin(radians), Math.cos(radians)};
    }

    /** Rise's useDiagonalSpeed: one held direction gets a nudge onto the diagonal vector. */
    private void diagonalCorrection(EntityPlayerSP player) {
        if (!exactlyOneDirectionKey()) return;
        double length = Math.hypot(motionX, motionZ);
        if (length < 1.0E-4D) return;

        double boost = player.onGround ? DIAGONAL_GROUND : DIAGONAL_AIR;
        motionX += motionX / length * boost;
        motionZ += motionZ / length * boost;
    }

    private void diagonalCorrectionDirect(EntityPlayerSP player) {
        if (!exactlyOneDirectionKey()) return;
        double length = Math.hypot(player.motionX, player.motionZ);
        if (length < 1.0E-4D) return;

        double boost = player.onGround ? DIAGONAL_GROUND : DIAGONAL_AIR;
        player.motionX += player.motionX / length * boost;
        player.motionZ += player.motionZ / length * boost;
    }

    private boolean moving() {
        return keyForward() != 0.0F || keyStrafe() != 0.0F;
    }

    private boolean exactlyOneDirectionKey() {
        int count = 0;
        if (key(mc.gameSettings.keyBindForward)) count++;
        if (key(mc.gameSettings.keyBindBack)) count++;
        if (key(mc.gameSettings.keyBindLeft)) count++;
        if (key(mc.gameSettings.keyBindRight)) count++;
        return count == 1;
    }

    private float keyForward() {
        return (key(mc.gameSettings.keyBindForward) ? 1.0F : 0.0F)
                - (key(mc.gameSettings.keyBindBack) ? 1.0F : 0.0F);
    }

    /** Positive is left, which is how vanilla's moveStrafing is signed. */
    private float keyStrafe() {
        return (key(mc.gameSettings.keyBindLeft) ? 1.0F : 0.0F)
                - (key(mc.gameSettings.keyBindRight) ? 1.0F : 0.0F);
    }

    private static boolean key(net.minecraft.client.settings.KeyBinding binding) {
        return binding != null && binding.isKeyDown();
    }

    /** Vanilla's jump impulse, including a jump boost potion. */
    private static double jumpMotion(EntityPlayerSP player) {
        double motion = 0.42D;
        if (player.isPotionActive(Potion.jump)) {
            motion += (player.getActivePotionEffect(Potion.jump).getAmplifier() + 1) * 0.1D;
        }
        return motion;
    }

    /**
     * Rise's MoveUtil.getAllowedHorizontalDistance: NoCheatPlus's own speed allowance for the
     * block, liquid, sneak and potion state the player is in. The same allowance Flight's NCP
     * modes use.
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
        } else if (player.isSneaking()) {
            distance = NCP_ALLOWED_SNEAK;
        } else {
            distance = NCP_ALLOWED_WALK;
            baseModifiers = true;
        }

        if (baseModifiers) {
            if (Math.abs(player.movementInput.moveForward) >= 0.8F
                    || Math.abs(player.movementInput.moveStrafe) >= 0.8F) {
                distance *= NCP_SPRINT_MOD;
            }
            if (player.isPotionActive(Potion.moveSpeed)
                    && player.getActivePotionEffect(Potion.moveSpeed).getDuration() > 0) {
                distance *= 1.0D + 0.2D
                        * (player.getActivePotionEffect(Potion.moveSpeed).getAmplifier() + 1);
            }
            if (player.isPotionActive(Potion.moveSlowdown)) {
                distance = NCP_ALLOWED_SLOWNESS;
            }
        }
        return distance;
    }

    /** The part of Entity.isInWeb the allowance needs, without the protected field. */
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

    /** Clears everything a mode carries, and takes the motion from the body it inherits. */
    private void switchMode(String mode, EntityPlayerSP player) {
        endWatchdog(player);
        activeMode = mode;
        ncpSpeed = 0.0D;
        ncpReset = false;
        modeTicks = 0;
        offGroundTicks = player.onGround ? 0 : 1;
        motionX = player.motionX;
        motionY = player.motionY;
        motionZ = player.motionZ;
        anchored = false;
        TimerArbiter.release("LongJump");
        TimerArbiter.release("LongJump.watchdog2");

        if (MODE_WATCHDOG.equals(mode)) {
            beginWatchdog(player);
        } else if (MODE_WATCHDOG2.equals(mode)) {
            beginWatchdog2(player);
        } else if (MODE_VULCAN.equals(mode) && !player.onGround) {
            // Rise's Vulcan only starts from the ground, and switches itself back off otherwise.
            setEnabled(false);
        }
    }

    /** Picks the projectile Rise's mode needs and switches the hotbar onto it. */
    private void beginWatchdog(EntityPlayerSP player) {
        wdTicks = 0;
        wdStage = 0;
        wdActive = false;
        wdLaunched = false;
        wdPreviousSlot = player.inventory.currentItem;

        int slot = findProjectileSlot(player);
        if (slot < 0) {
            message("You need a projectile in your hotbar for this.");
            setEnabled(false);
            return;
        }
        selectSlot(player, slot);
        player.motionX = 0.0D;
        player.motionY = 0.0D;
        player.motionZ = 0.0D;
    }

    /** Rise's Watchdog 2 needs a grounded start; it jumps on the same tick it is enabled. */
    private void beginWatchdog2(EntityPlayerSP player) {
        wd2Ticks = 0;
        wd2HalfBlock = false;
        wd2Launched = false;
        wd2NudgeY = 0.0D;
        wd2JumpTick = WD2_GROUND_JUMP_TICK;
        wd2BoostTick = WD2_GROUND_BOOST_TICK;
        if (!player.onGround) {
            message("Start on the ground.");
            setEnabled(false);
            return;
        }
        player.jump();
    }

    /** Releases anything a Watchdog mode was holding and puts the hotbar back. */
    private void endWatchdog(EntityPlayerSP player) {
        releaseWatchdogPackets();
        wdActive = false;
        wdLaunched = false;
        wdStage = 0;
        wdTicks = 0;
        if (wdPreviousSlot >= 0 && player != null) selectSlot(player, wdPreviousSlot);
        wdPreviousSlot = -1;
        releaseWatchdog2Packets(true);
        wd2Holding = false;
        wd2Launched = false;
        wd2Ticks = 0;
    }

    /** Switches the hotbar slot and tells the server, which vanilla will not do on its own. */
    private void selectSlot(EntityPlayerSP player, int slot) {
        player.inventory.currentItem = slot;
        if (mc.getNetHandler() != null) {
            mc.getNetHandler().addToSendQueue(new C09PacketHeldItemChange(slot));
        }
    }

    /** Bow, fishing rod, egg or snowball, then clay: the order Rise's mode looks for them in. */
    private static int findProjectileSlot(EntityPlayerSP player) {
        for (int pass = 0; pass < 4; pass++) {
            for (int slot = 0; slot < 9; slot++) {
                ItemStack stack = player.inventory.getStackInSlot(slot);
                if (stack == null) continue;
                if (matchesProjectile(stack.getItem(), pass)) return slot;
            }
        }
        return -1;
    }

    private static boolean matchesProjectile(Item item, int pass) {
        switch (pass) {
            case 0:
                return item == Items.bow;
            case 1:
                return item == Items.fishing_rod;
            case 2:
                return item == Items.egg || item == Items.snowball;
            default:
                return item == Items.clay_ball;
        }
    }

    private void installInput() {
        if (inputInstalled) return;
        MovementInputStack.install("LongJump", MovementInputStack.PRIORITY_LONG_JUMP,
                LongJumpInput::new);
        inputInstalled = true;
    }

    private void uninstallInput() {
        if (!inputInstalled) return;
        inputInstalled = false;
        MovementInputStack.uninstall("LongJump");
    }

    private static void message(String text) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.ingameGUI == null) return;
        mc.ingameGUI.getChatGUI().printChatMessage(new ChatComponentText(text));
    }

    @Override
    public String getTag() {
        return modeSetting.getValue();
    }

    @Override
    public void onEnable() {
        EntityPlayerSP player = mc.thePlayer;
        activeMode = null;
        ncpSpeed = 0.0D;
        ncpReset = false;
        modeTicks = 0;
        offGroundTicks = 0;
        wasAirborne = false;
        anchored = false;
        motionX = player == null ? 0.0D : player.motionX;
        motionY = player == null ? 0.0D : player.motionY;
        motionZ = player == null ? 0.0D : player.motionZ;
    }

    @Override
    public void onDisable() {
        anchored = false;
        activeMode = null;
        modeTicks = 0;
        endWatchdog(mc.thePlayer);
        uninstallInput();
        TimerArbiter.release("LongJump");
        TimerArbiter.release("LongJump.watchdog2");
        MotionArbiter.release("LongJump");
    }

    /** Zeroes vanilla's input for the modes that write their own speed. */
    private static final class LongJumpInput extends MovementInput {

        private final MovementInput delegate;

        private LongJumpInput(MovementInput delegate) {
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

    private static final class HeldMovement {

        private final Packet packet;
        private final long queuedAt;

        private HeldMovement(Packet packet, long queuedAt) {
            this.packet = packet;
            this.queuedAt = queuedAt;
        }
    }
}
