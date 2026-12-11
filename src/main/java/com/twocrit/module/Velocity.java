package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.RangeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.ClickState;
import com.twocrit.util.MovementInputStack;
import com.twocrit.util.PacketBus;
import com.twocrit.util.PlayerUtil;
import net.minecraft.block.BlockAir;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C02PacketUseEntity;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.server.S07PacketRespawn;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.network.play.server.S12PacketEntityVelocity;
import net.minecraft.network.play.server.S27PacketExplosion;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovementInput;
import net.minecraft.util.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

public class Velocity extends Module {

    public static final String MODE_STANDARD = "Standard";
    public static final String MODE_JUMP_RESET = "Jump Reset";
    // FDPClient calls this Watchdog bypass "Hypixel" in its Velocity module.
    public static final String MODE_WATCHDOG = "Watchdog";
    public static final String MODE_DELAY = "Delay";
    public static final String MODE_DYNAMIC = "Dynamic";
    public static final String MODE_GROUND = "Ground";
    public static final String MODE_TICK = "Tick";
    public static final String MODE_BOUNCE = "Bounce";
    public static final String MODE_AAC = "AAC";
    public static final String MODE_KARHU = "Karhu";

    /** A hit below this upward speed is a rod pull or a nudge, not a jump-reset hit. */
    private static final double MIN_JUMP_KNOCKBACK = 0.1D;
    /** Above Speed and LongJump, so Ground's one-tick jump cancel is the last write. */
    private static final int GROUND_INPUT_PRIORITY = 350;

    private final ModeSetting modeSetting = new ModeSetting("Mode",
            new String[]{MODE_STANDARD, MODE_JUMP_RESET, MODE_WATCHDOG, MODE_DELAY, MODE_DYNAMIC,
                    MODE_GROUND, MODE_TICK, MODE_BOUNCE, MODE_AAC, MODE_KARHU}, 0);
    private final SliderSetting horizontalSetting = new SliderSetting("Horizontal", 0, -1.0, 1.0, 0.1);
    private final SliderSetting verticalSetting = new SliderSetting("Vertical", 0, 0.0, 1.0, 0.1);
    private final SliderSetting chanceSetting = new SliderSetting("Chance", 100, 0, 100, 1);
    // In Jump Reset, Chance is whether an attempt is made at all; in Standard it is whether a
    // hit is scaled. Accuracy is how well a jump attempt is timed: each attempt draws from
    // this range, and a miss is replayed a tick late.
    private final RangeSetting accuracySetting = new RangeSetting("Accuracy", 100, 100, 0, 100, 1);
    // Delay holds for a random length in this range; Dynamic uses the high end as the longest
    // an airborne hit can be held before it is released on landing or at the limit.
    private final RangeSetting delayTicksSetting =
            new RangeSetting("Delay (ticks)", 3, 5, 1, 20, 1);
    // Leaves the hit alone while the player gives no movement input, so a standing player keeps
    // vanilla knockback instead of every hit looking damped.
    private final BooleanSetting onlyWhileMovingSetting =
            new BooleanSetting("Only while Moving", "Only While Moving", false);

    // Watchdog settings, named after FDPClient's Velocity options.
    private final BooleanSetting watchdogJumpResetSetting = new BooleanSetting("Jump Reset", true);
    private final RangeSetting watchdogTimingSetting =
            new RangeSetting("Timing (ms)", 0, 0, 0, 1000, 10);
    private final SliderSetting watchdogJumpChanceSetting =
            new SliderSetting("Jump Chance", 100, 0, 100, 1);
    private final BooleanSetting watchdogAutoAttackSetting =
            new BooleanSetting("Auto Attack", true);
    private final SliderSetting watchdogAttackRangeSetting =
            new SliderSetting("Attack Range", 3.0, 1.0, 6.0, 0.1);
    private final BooleanSetting watchdogDelaySetting = new BooleanSetting("Delay", true);
    private final ModeSetting watchdogDelayModeSetting = new ModeSetting("Delay Mode",
            new String[]{"DelayMin-max", "DelayTillGround"}, 0);
    private final SliderSetting watchdogDelayMinSetting =
            new SliderSetting("Delay Min", 2, 1, 20, 1);
    private final SliderSetting watchdogDelayMaxSetting =
            new SliderSetting("Delay Max", 4, 1, 20, 1);
    private final SliderSetting watchdogDelayChanceSetting =
            new SliderSetting("Delay Chance", 100, 0, 100, 1);
    private final SliderSetting watchdogMaxAirDelaySetting =
            new SliderSetting("Max Air Delay", 13, 1, 40, 1);
    private final BooleanSetting watchdogAttackReduceSetting =
            new BooleanSetting("Attack Reduce", false);
    private final SliderSetting watchdogAttackMinSetting =
            new SliderSetting("Attack Min", 1, 1, 10, 1);
    private final SliderSetting watchdogAttackMaxSetting =
            new SliderSetting("Attack Max", 2, 1, 10, 1);
    private final SliderSetting watchdogHurtTimeMinSetting =
            new SliderSetting("Hurt Time Min", 7, 0, 10, 1);
    private final SliderSetting watchdogHurtTimeMaxSetting =
            new SliderSetting("Hurt Time Max", 10, 0, 10, 1);
    private final SliderSetting watchdogReduceRangeSetting =
            new SliderSetting("Attack Reduce Range", 3.0, 1.0, 6.0, 0.1);
    private final BooleanSetting watchdogIgnoreBlockSetting =
            new BooleanSetting("Ignore Block", false);

    // Ground, Tick, Bounce and Karhu use a short timer that starts on the player's own S12.
    private final SliderSetting groundDelaySetting =
            new SliderSetting("Ground Delay", "Ground.Delay", 1, 0, 20, 1);
    private final SliderSetting tickVelocitySetting =
            new SliderSetting("Tick Velocity", "Tick.Velocity", 1, 1, 6, 1);
    private final SliderSetting bounceTickSetting =
            new SliderSetting("Bounce Tick", "Bounce.Tick", 0, 0, 6, 1);
    private final BooleanSetting bounceVerticalSetting =
            new BooleanSetting("Bounce Vertical", "Bounce.Vertical", false);
    private final BooleanSetting bounceHorizontalSetting =
            new BooleanSetting("Bounce Horizontal", "Bounce.Horizontal", false);

    private final Minecraft mc = Minecraft.getMinecraft();
    private volatile int playerId = -1;
    private volatile boolean active;

    // Snapshot settings for the Netty thread; Minecraft settings are not thread-safe.
    private volatile boolean jumpResetMode;
    private volatile double horizontal;
    private volatile double vertical;
    private volatile double chance;
    private volatile boolean jumpResetPending;
    private volatile boolean jumpResetLate;
    // Netty-thread snapshot: the settings and the player's input are only read on the client thread.
    private volatile boolean onlyWhileMoving;
    private volatile boolean moving;
    // The player's own motion at the end of the last client tick. Vanilla 1.8.9 applies an S12
    // from the scheduled-task queue before the next tick starts, so a snapshot taken at tick
    // start would already contain the knockback this module is replacing.
    private volatile double momentumX;
    private volatile double momentumY;
    private volatile double momentumZ;
    // The last reduction this module wrote into a packet, with the raw server values it came
    // from, so the client tick can re-assert it when the replaced packet was not applied.
    private volatile double clampRawX;
    private volatile double clampRawY;
    private volatile double clampRawZ;
    private volatile double clampNewX;
    private volatile double clampNewY;
    private volatile double clampNewZ;
    private volatile boolean clampPending;

    // Watchdog (FDP's Hypixel velocity): the first airborne hit is consumed, later hits keep
    // their vertical part and carry the client's own horizontal motion instead. The flags are
    // written on the channel thread and reset on the client thread once the player lands.
    private volatile boolean watchdogMode;
    private volatile boolean watchdogAbsorbed;
    private volatile boolean watchdogHasVelocity;
    private volatile boolean onGround;

    // Watchdog delay: packets withheld until the configured window expires, guarded because the
    // receive path runs on the channel thread while the tick handler reads the queue.
    private final ArrayDeque<Packet> watchdogHeld = new ArrayDeque<Packet>();
    private volatile boolean watchdogHolding;
    private volatile boolean watchdogAbort;
    private volatile int watchdogHoldTicks;
    private volatile int watchdogHoldLimit = 2;
    private volatile boolean watchdogHoldTillGround;

    // Watchdog jump reset and attack reaction, requested from the channel thread.
    private volatile boolean watchdogJumpPending;
    private volatile long watchdogJumpDeadline;
    private volatile boolean watchdogAttackRequested;

    // Client-thread snapshots used by the channel thread.
    private volatile boolean watchdogDelay;
    private volatile double watchdogDelayChance;
    private volatile int watchdogDelayMin;
    private volatile int watchdogDelayMax;
    private volatile int watchdogMaxAirDelay;
    private volatile boolean watchdogTillGround;
    private volatile boolean watchdogJumpReset;
    private volatile double watchdogJumpChance;
    private volatile double watchdogTimingMin;
    private volatile double watchdogTimingMax;
    private volatile boolean watchdogAutoAttack;
    private volatile double watchdogAttackRange;
    private volatile boolean watchdogAttackReduce;
    private volatile int watchdogAttackMin;
    private volatile int watchdogAttackMax;
    private volatile int watchdogHurtTimeMin;
    private volatile int watchdogHurtTimeMax;
    private volatile double watchdogReduceRange;
    private volatile boolean watchdogIgnoreBlock;
    private volatile int hurtTime;
    private volatile boolean blocking;
    private volatile boolean inRangeOfTarget;

    // Delay and Dynamic hold the inbound velocity packet itself. The watchdog queue stores a
    // reduced replacement, so these modes keep their own queue and replay the original hit.
    private final ArrayDeque<Packet> velocityHeld = new ArrayDeque<Packet>();
    private volatile boolean delayMode;
    private volatile boolean dynamicMode;
    private volatile boolean velocityHolding;
    private volatile boolean velocityHoldAbort;
    private volatile int velocityHoldTicks;
    private volatile int velocityHoldLimit = 3;
    private volatile boolean velocityHoldJumpWorthy;
    private volatile int velocityDelayLow = 3;
    private volatile int velocityDelayHigh = 5;

    // New modes run on the client thread; only the packet reset is shared with Netty.
    private boolean groundMode;
    private boolean tickMode;
    private boolean bounceMode;
    private boolean aacMode;
    private boolean karhuMode;
    private double groundDelay = 1.0D;
    private int tickVelocity = 1;
    private int bounceTick;
    private boolean bounceVertical;
    private boolean bounceHorizontal;
    private volatile boolean velocityActive;
    private volatile int velocityTicks;
    private volatile boolean attackedSinceMovement;
    private String lastMode;

    public Velocity() {
        super("Velocity", Category.COMBAT);
        settings.add(modeSetting);
        settings.add(horizontalSetting);
        settings.add(verticalSetting);
        settings.add(chanceSetting);
        settings.add(accuracySetting);
        settings.add(delayTicksSetting);
        settings.add(onlyWhileMovingSetting);
        settings.add(watchdogJumpResetSetting);
        settings.add(watchdogTimingSetting);
        settings.add(watchdogJumpChanceSetting);
        settings.add(watchdogAutoAttackSetting);
        settings.add(watchdogAttackRangeSetting);
        settings.add(watchdogDelaySetting);
        settings.add(watchdogDelayModeSetting);
        settings.add(watchdogDelayMinSetting);
        settings.add(watchdogDelayMaxSetting);
        settings.add(watchdogDelayChanceSetting);
        settings.add(watchdogMaxAirDelaySetting);
        settings.add(watchdogAttackReduceSetting);
        settings.add(watchdogAttackMinSetting);
        settings.add(watchdogAttackMaxSetting);
        settings.add(watchdogHurtTimeMinSetting);
        settings.add(watchdogHurtTimeMaxSetting);
        settings.add(watchdogReduceRangeSetting);
        settings.add(watchdogIgnoreBlockSetting);
        settings.add(groundDelaySetting);
        settings.add(tickVelocitySetting);
        settings.add(bounceTickSetting);
        settings.add(bounceVerticalSetting);
        settings.add(bounceHorizontalSetting);
        MinecraftForge.EVENT_BUS.register(this);
        PacketBus.subscribe("Velocity", PacketBus.Direction.INBOUND, 0, this::onPacket);
        // AAC only scales while no attack packet has left since the last movement packet.
        PacketBus.subscribe("Velocity.Attack", PacketBus.Direction.OUTBOUND, 0, this::onOutbound);
    }

    @Override
    public String getTag() {
        if (MODE_JUMP_RESET.equals(mode())) return MODE_JUMP_RESET;
        if (MODE_WATCHDOG.equals(mode())) return MODE_WATCHDOG;
        if (MODE_DELAY.equals(mode())) return MODE_DELAY;
        if (MODE_DYNAMIC.equals(mode())) return MODE_DYNAMIC;
        if (MODE_GROUND.equals(mode())) return MODE_GROUND;
        if (MODE_TICK.equals(mode())) return MODE_TICK;
        if (MODE_BOUNCE.equals(mode())) return MODE_BOUNCE;
        if (MODE_AAC.equals(mode())) return MODE_AAC;
        if (MODE_KARHU.equals(mode())) return MODE_KARHU;
        return multiplier(horizontalSetting.getValue()) + "h "
                + multiplier(verticalValue()) + "v";
    }

    /** The multiplier the slider shows, without trailing noise from the stored double. */
    private static String multiplier(double value) {
        return Double.toString(Math.round(value * 100.0D) / 100.0D);
    }

    /** Vertical never goes negative: a negative multiplier would turn a downward push upward. */
    private double verticalValue() {
        return Math.max(0.0D, verticalSetting.getValue());
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        // The mode picker has to stay visible in every mode; the Watchdog branch below hides
        // every setting it does not recognise, which used to include the picker itself and
        // trapped the module in Watchdog.
        if (setting == modeSetting) return true;
        if (MODE_GROUND.equals(mode())) return setting == groundDelaySetting;
        if (MODE_TICK.equals(mode())) return setting == tickVelocitySetting;
        if (MODE_BOUNCE.equals(mode())) {
            return setting == bounceTickSetting || setting == bounceVerticalSetting
                    || setting == bounceHorizontalSetting;
        }
        if (MODE_AAC.equals(mode()) || MODE_KARHU.equals(mode())) return false;
        if (MODE_DELAY.equals(mode())) {
            // Delay only needs its hold length; the hit is always replayed, with no jump.
            return setting == delayTicksSetting;
        }
        if (MODE_DYNAMIC.equals(mode())) {
            // Chance and Accuracy gate the jump that follows the delayed hit, not the hold.
            return setting == delayTicksSetting || setting == chanceSetting
                    || setting == accuracySetting;
        }
        if (MODE_WATCHDOG.equals(mode())) {
            if (setting == horizontalSetting || setting == verticalSetting
                    || setting == onlyWhileMovingSetting || setting == accuracySetting
                    || setting == chanceSetting) {
                return false;
            }
            if (setting == watchdogJumpResetSetting) return true;
            if (setting == watchdogTimingSetting || setting == watchdogJumpChanceSetting) {
                return watchdogJumpResetSetting.getValue();
            }
            // Auto Attack reacts to a hit on its own; it does not depend on Jump Reset.
            if (setting == watchdogAutoAttackSetting || setting == watchdogAttackRangeSetting) {
                return true;
            }
            if (setting == watchdogDelaySetting) return true;
            if (setting == watchdogDelayModeSetting || setting == watchdogDelayChanceSetting) {
                return watchdogDelaySetting.getValue();
            }
            if (setting == watchdogDelayMinSetting || setting == watchdogDelayMaxSetting) {
                return watchdogDelaySetting.getValue()
                        && !"DelayTillGround".equals(watchdogDelayModeSetting.getValue());
            }
            if (setting == watchdogMaxAirDelaySetting) {
                return watchdogDelaySetting.getValue()
                        && "DelayTillGround".equals(watchdogDelayModeSetting.getValue());
            }
            if (setting == watchdogAttackReduceSetting) return true;
            // Ignore Block applies to every incoming hit, not only while Attack Reduce is on.
            if (setting == watchdogIgnoreBlockSetting) return true;
            if (setting == watchdogAttackMinSetting || setting == watchdogAttackMaxSetting
                    || setting == watchdogHurtTimeMinSetting || setting == watchdogHurtTimeMaxSetting
                    || setting == watchdogReduceRangeSetting) {
                return watchdogAttackReduceSetting.getValue();
            }
            return false;
        }
        if (setting == horizontalSetting || setting == verticalSetting
                || setting == onlyWhileMovingSetting) {
            return MODE_STANDARD.equals(mode());
        }
        if (setting == accuracySetting) return MODE_JUMP_RESET.equals(mode());
        if (setting == delayTicksSetting) return false;
        if (setting == chanceSetting) return true;
        if (setting == watchdogJumpResetSetting || setting == watchdogTimingSetting
                || setting == watchdogJumpChanceSetting || setting == watchdogAutoAttackSetting
                || setting == watchdogAttackRangeSetting || setting == watchdogDelaySetting
                || setting == watchdogDelayModeSetting || setting == watchdogDelayMinSetting
                || setting == watchdogDelayMaxSetting || setting == watchdogDelayChanceSetting
                || setting == watchdogMaxAirDelaySetting || setting == watchdogAttackReduceSetting
                || setting == watchdogAttackMinSetting || setting == watchdogAttackMaxSetting
                || setting == watchdogHurtTimeMinSetting || setting == watchdogHurtTimeMaxSetting
                || setting == watchdogReduceRangeSetting || setting == watchdogIgnoreBlockSetting
                || setting == groundDelaySetting || setting == tickVelocitySetting
                || setting == bounceTickSetting || setting == bounceVerticalSetting
                || setting == bounceHorizontalSetting) {
            return false;
        }
        return super.isSettingVisible(setting);
    }

    private String mode() {
        return modeSetting.getValue();
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;

        syncSettings();
        if (!isEnabled()) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player != null) {
            if (playerId != player.getEntityId()) {
                playerId = player.getEntityId();
                resetModeState();
            }
            if (velocityActive && velocityTicks < 100) velocityTicks++;
        }
        applyClamp(player);

        // Watchdog re-arms the airborne absorb once the player is back on the ground.
        if (watchdogMode && player != null && player.onGround && watchdogHasVelocity) {
            watchdogAbsorbed = false;
            watchdogHasVelocity = false;
        }
        tickWatchdog(player);
        tickVelocityHold(player);

        // Ground cancels the jump on the tick after its ground spoof. The wrapper is dropped
        // by MovementInputStack at the start of the next client tick.
        if (groundMode && player != null
                && velocityTicks == (int) Math.round(groundDelay) + 1) {
            MovementInputStack.install("Velocity.Ground", GROUND_INPUT_PRIORITY, GroundInput::new);
        }

        // Rise's jump reset (and Dynamic's post-delay jump): jump on the tick after a hit that
        // carried upward knockback, so the
        // jump's own motion answers the knockback. The packet itself goes through untouched.
        // Chance decides whether an attempt is made; Accuracy decides whether that attempt is
        // timed onto the hit tick. A mistimed attempt is replayed one tick late, where the
        // player tick rejects it once the knockback has already lifted the player off the floor.
        boolean jumped = false;
        if (jumpResetLate) {
            jumpResetLate = false;
            if ((jumpResetMode || dynamicMode) && player != null) jumped = jump(player);
        }
        if (!jumped && jumpResetPending) {
            jumpResetPending = false;
            if ((jumpResetMode || dynamicMode) && player != null
                    && Math.random() * 100.0D < chance) {
                if (Math.random() * 100.0D < accuracySetting.random()) {
                    jump(player);
                } else {
                    jumpResetLate = true;
                }
            }
        }

    }

    /**
     * Runs after the player's own update and before the client builds its movement packet.
     * Ground and Karhu write the packet's ground flag here. Tick, Bounce and AAC shape the
     * motion that the next movement packet will carry.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onPlayerTickEnd(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.player == null
                || event.player != mc.thePlayer || !isEnabled()) {
            return;
        }
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null) return;

        if (groundMode && velocityTicks == (int) Math.round(groundDelay)) {
            player.onGround = true;
        }

        if (tickMode && player.hurtTime == 10 - tickVelocity) {
            player.motionX = 0.0D;
            player.motionZ = 0.0D;
        }

        if (bounceMode && player.hurtTime == 9 - bounceTick) {
            if (bounceHorizontal) {
                if (PlayerUtil.isMoving(player)) {
                    double speed = Math.hypot(player.motionX, player.motionZ);
                    if (speed > 1.0E-4D) PlayerUtil.strafe(player, speed);
                } else {
                    player.motionX *= -1.0D;
                    player.motionZ *= -1.0D;
                }
            }
            if (bounceVertical) player.motionY *= -1.0D;
        }

        // Rise's AAC checks that no attack packet has left since the last movement packet.
        if (aacMode && player.onGround && player.hurtTime > 0 && !attackedSinceMovement) {
            player.motionX *= 0.6D;
            player.motionZ *= 0.6D;
        }

        // Rise replaces the collision box of the air block above the feet. TwoCrit has no
        // block-collision event, so Karhu uses the packet-level ground flag at the same window.
        if (karhuMode && velocityActive && player.hurtTime > 0 && velocityTicks <= 9
                && airBlockAboveFeet(player)) {
            player.onGround = true;
        }
    }

    private boolean airBlockAboveFeet(EntityPlayerSP player) {
        BlockPos pos = new BlockPos(player.posX,
                MathHelper.floor_double(player.posY) + 1.0D, player.posZ);
        return mc.theWorld.getBlockState(pos).getBlock() instanceof BlockAir;
    }

    /**
     * The player's own motion, taken at the end of the tick. An inbound S12 is applied from the
     * scheduled-task queue before the next tick starts, so this is the last snapshot that still
     * holds the motion from before a hit.
     */
    @SubscribeEvent
    public void onTickEnd(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return;
        momentumX = player.motionX;
        momentumY = player.motionY;
        momentumZ = player.motionZ;
    }

    /**
     * Re-asserts the knockback a mode already wrote into the replaced packet. The client applies
     * an S12 straight to the player's motion on the scheduled-task queue, so if another module
     * replaced or dropped our packet the reduction never reached the player. The motion still
     * equals the server's raw hit exactly in that case, so this only ever overwrites a hit that
     * arrived unmodified.
     */
    private void applyClamp(EntityPlayerSP player) {
        if (!clampPending || player == null) return;
        clampPending = false;
        if (!sameMotion(player.motionX, clampRawX)
                || !sameMotion(player.motionY, clampRawY)
                || !sameMotion(player.motionZ, clampRawZ)) {
            return;
        }
        player.motionX = clampNewX;
        player.motionY = clampNewY;
        player.motionZ = clampNewZ;
    }

    private static boolean sameMotion(double a, double b) {
        return Math.abs(a - b) < 1.0E-6D;
    }

    /** Remembers a reduction so the client tick can apply it if the packet rewrite was lost. */
    private void rememberClamp(double rawX, double rawY, double rawZ,
                               double newX, double newY, double newZ) {
        clampRawX = rawX;
        clampRawY = rawY;
        clampRawZ = rawZ;
        clampNewX = newX;
        clampNewY = newY;
        clampNewZ = newZ;
        clampPending = true;
    }

    /**
     * Uses the player's own jump, so the sprint boost, Jump Boost potion and the Forge jump
     * hook all behave exactly as they do for a real jump.
     *
     * @return false when the player cannot jump on this tick, so a late attempt can never
     * stack a second jump on an attempt that already landed.
     */
    private boolean jump(EntityPlayerSP player) {
        if (!player.onGround || player.isInWater() || player.isInLava()
                || player.isOnLadder() || player.isRiding()) {
            return false;
        }
        player.jump();
        return true;
    }

    private void syncSettings() {
        jumpResetMode = MODE_JUMP_RESET.equals(mode());
        delayMode = MODE_DELAY.equals(mode());
        dynamicMode = MODE_DYNAMIC.equals(mode());
        groundMode = MODE_GROUND.equals(mode());
        tickMode = MODE_TICK.equals(mode());
        bounceMode = MODE_BOUNCE.equals(mode());
        aacMode = MODE_AAC.equals(mode());
        karhuMode = MODE_KARHU.equals(mode());
        String currentMode = mode();
        if (lastMode != null && !lastMode.equals(currentMode)) resetModeState();
        lastMode = currentMode;
        // The first timer tick is 1, so 0 behaves as the first tick instead of never firing.
        groundDelay = Math.max(1.0D, groundDelaySetting.getValue());
        tickVelocity = (int) Math.round(tickVelocitySetting.getValue());
        bounceTick = (int) Math.round(bounceTickSetting.getValue());
        bounceVertical = bounceVerticalSetting.getValue();
        bounceHorizontal = bounceHorizontalSetting.getValue();
        int delayLow = (int) Math.round(delayTicksSetting.getLow());
        int delayHigh = (int) Math.round(delayTicksSetting.getHigh());
        velocityDelayLow = Math.max(1, Math.min(delayLow, delayHigh));
        velocityDelayHigh = Math.max(velocityDelayLow, Math.max(delayLow, delayHigh));
        horizontal = horizontalSetting.getValue();
        vertical = verticalValue();
        chance = chanceSetting.getValue();
        onlyWhileMoving = onlyWhileMovingSetting.getValue();
        moving = mc.thePlayer != null && PlayerUtil.isMoving(mc.thePlayer);
        EntityPlayerSP snapshot = mc.thePlayer;
        watchdogMode = MODE_WATCHDOG.equals(mode());
        onGround = snapshot != null && snapshot.onGround;
        active = isEnabled();

        watchdogDelay = watchdogDelaySetting.getValue();
        watchdogDelayChance = watchdogDelayChanceSetting.getValue();
        watchdogDelayMin = (int) Math.round(watchdogDelayMinSetting.getValue());
        watchdogDelayMax = (int) Math.round(watchdogDelayMaxSetting.getValue());
        watchdogMaxAirDelay = (int) Math.round(watchdogMaxAirDelaySetting.getValue());
        watchdogTillGround = "DelayTillGround".equals(watchdogDelayModeSetting.getValue());
        watchdogJumpReset = watchdogJumpResetSetting.getValue();
        watchdogJumpChance = watchdogJumpChanceSetting.getValue();
        watchdogTimingMin = watchdogTimingSetting.getLow();
        watchdogTimingMax = watchdogTimingSetting.getHigh();
        watchdogAutoAttack = watchdogAutoAttackSetting.getValue();
        watchdogAttackRange = watchdogAttackRangeSetting.getValue();
        watchdogAttackReduce = watchdogAttackReduceSetting.getValue();
        watchdogAttackMin = (int) Math.round(watchdogAttackMinSetting.getValue());
        watchdogAttackMax = (int) Math.round(watchdogAttackMaxSetting.getValue());
        watchdogHurtTimeMin = (int) Math.round(watchdogHurtTimeMinSetting.getValue());
        watchdogHurtTimeMax = (int) Math.round(watchdogHurtTimeMaxSetting.getValue());
        watchdogReduceRange = watchdogReduceRangeSetting.getValue();
        watchdogIgnoreBlock = watchdogIgnoreBlockSetting.getValue();
        if (snapshot != null) {
            hurtTime = snapshot.hurtTime;
            blocking = snapshot.isBlocking();
            inRangeOfTarget = nearestTarget(snapshot, watchdogReduceRange) != null;
        }
    }

    /**
     * Rewrites the player's own knockback before the client applies it.
     *
     * <p>The bus calls this on the channel's event loop with the module's settings snapshotted,
     * so nothing here reads a config value that could change mid-packet.</p>
     */
    private void onPacket(PacketBus.Event event) {
        if (!active || event.direction() != PacketBus.Direction.INBOUND) return;
        Packet packet = event.packet();

        // This runs on the channel thread; only the id cached on the client thread
        // is safe to read here.
        int id = playerId;
        if (id < 0) return;
        if (packet instanceof S12PacketEntityVelocity
                && ((S12PacketEntityVelocity) packet).getEntityID() == id) {
            velocityActive = true;
            velocityTicks = 0;
        }
        if ((delayMode || dynamicMode || velocityHolding)
                && (packet instanceof S08PacketPlayerPosLook
                || packet instanceof S07PacketRespawn)) {
            // A correction makes a held hit stale; drop it instead of replaying old knockback.
            velocityHoldAbort = true;
        }
        if (watchdogMode) {
            if (packet instanceof S08PacketPlayerPosLook || packet instanceof S07PacketRespawn) {
                watchdogAbort = true;
            }
            handleWatchdog(event, packet, id);
            return;
        }
        if (delayMode || dynamicMode) {
            handleVelocityHold(event, packet, id);
            return;
        }
        boolean allowed = !onlyWhileMoving || moving;

        if (packet instanceof S12PacketEntityVelocity) {
            S12PacketEntityVelocity p = (S12PacketEntityVelocity) packet;
            if (allowed && id >= 0 && p.getEntityID() == id) {
                if (jumpResetMode) {
                    // Only a hit with upward knockback is worth jumping against.
                    if (p.getMotionY() / 8000.0D > MIN_JUMP_KNOCKBACK) {
                        jumpResetPending = true;
                    }
                } else if (Math.random() * 100.0D < chance) {
                    // Chance also applies here: a static 0 KB on every hit is more
                    // obvious than an occasional one.
                    double motionX = p.getMotionX() / 8000.0 * horizontal;
                    double motionY = p.getMotionY() / 8000.0 * vertical;
                    double motionZ = p.getMotionZ() / 8000.0 * horizontal;
                    rememberClamp(p.getMotionX() / 8000.0D, p.getMotionY() / 8000.0D,
                            p.getMotionZ() / 8000.0D, motionX, motionY, motionZ);
                    event.replace(new S12PacketEntityVelocity(id, motionX, motionY, motionZ));
                }
            }
        } else if (packet instanceof S27PacketExplosion && !jumpResetMode
                && !dynamicMode && !delayMode && allowed
                && Math.random() * 100.0D < chance) {
            S27PacketExplosion p = (S27PacketExplosion) packet;
            rememberClamp(p.func_149149_c(), p.func_149144_d(), p.func_149147_e(),
                    p.func_149149_c() * horizontal, p.func_149144_d() * vertical,
                    p.func_149147_e() * horizontal);
            event.replace(new S27PacketExplosion(p.getX(), p.getY(), p.getZ(), p.getStrength(),
                    p.getAffectedBlockPositions(),
                    new Vec3(p.func_149149_c() * horizontal,
                            p.func_149144_d() * vertical,
                            p.func_149147_e() * horizontal)));
        }
    }

    /**
     * FDPClient's Hypixel velocity (Watchdog). Only an upward knockback opens the cycle: in the
     * air the first one is consumed whole, and every later hit keeps its vertical part but is
     * rewritten to the horizontal motion the client already had. On the ground nothing is
     * consumed, so the hit lands with its vertical part and no added horizontal push, and the
     * next landing re-arms the absorb.
     */
    private void handleWatchdog(PacketBus.Event event, Packet packet, int id) {
        if (watchdogIgnoreBlock && blocking) return;
        if (packet instanceof S12PacketEntityVelocity) {
            S12PacketEntityVelocity p = (S12PacketEntityVelocity) packet;
            if (p.getEntityID() != id) return;
            if (p.getMotionY() <= 0 || (p.getMotionX() == 0 && p.getMotionZ() == 0)) return;

            watchdogHasVelocity = true;
            watchdogOnHit(p);
            // Attack Reduce: while our own hit lands inside the configured hurt-time window, the
            // incoming push is halved instead of being absorbed whole.
            if (watchdogAttackReduce && hurtTime >= watchdogHurtTimeMin
                    && hurtTime <= watchdogHurtTimeMax && inRangeOfTarget) {
                double rawY = p.getMotionY() / 8000.0D;
                rememberClamp(p.getMotionX() / 8000.0D, rawY, p.getMotionZ() / 8000.0D,
                        p.getMotionX() / 8000.0D * 0.5D, rawY,
                        p.getMotionZ() / 8000.0D * 0.5D);
                event.replace(new S12PacketEntityVelocity(id,
                        p.getMotionX() / 8000.0D * 0.5D, rawY,
                        p.getMotionZ() / 8000.0D * 0.5D));
                return;
            }
            // The first airborne hit is consumed whole. Cancel it before the delay path:
            // there is no packet left to release, and holding the original would apply the
            // full knockback later.
            if (!onGround && !watchdogAbsorbed) {
                watchdogAbsorbed = true;
                event.cancel();
                return;
            }
            // A later or grounded hit keeps its vertical part but drops the server's
            // horizontal push. Build the replacement before delaying it, so releasing the
            // queue applies the reduced velocity rather than the original one.
            //
            // The constructor takes blocks and stores them as 1/8000 units itself; passing the
            // packet's raw units here would multiply the knockback by 8000 a second time.
            double rawY = p.getMotionY() / 8000.0D;
            rememberClamp(p.getMotionX() / 8000.0D, rawY, p.getMotionZ() / 8000.0D,
                    momentumX, rawY, momentumZ);
            Packet replacement = new S12PacketEntityVelocity(id, momentumX, rawY, momentumZ);
            if (watchdogDelay && !watchdogHolding && watchdogRollDelay()) {
                holdWatchdog(event, replacement);
                return;
            }
            event.replace(replacement);
            return;
        }

        if (packet instanceof S27PacketExplosion) {
            S27PacketExplosion p = (S27PacketExplosion) packet;
            if (p.func_149144_d() <= 0.0D
                    || (p.func_149149_c() == 0.0D && p.func_149147_e() == 0.0D)) {
                return;
            }
            watchdogHasVelocity = true;
            if (!onGround && !watchdogAbsorbed) {
                watchdogAbsorbed = true;
                event.cancel();
            }
        }
    }

    /** FDPClient's jump reset and reaction swing, requested when a hit actually lands. */
    private void watchdogOnHit(S12PacketEntityVelocity p) {
        if (watchdogJumpReset && p.getMotionY() / 8000.0D > MIN_JUMP_KNOCKBACK
                && Math.random() * 100.0D < watchdogJumpChance) {
            watchdogJumpPending = true;
            double delay = watchdogTimingMin;
            if (watchdogTimingMax > watchdogTimingMin) {
                delay += Math.random() * (watchdogTimingMax - watchdogTimingMin);
            }
            watchdogJumpDeadline = System.nanoTime() + (long) (delay * 1000000.0D);
        }
        if (watchdogAutoAttack) watchdogAttackRequested = true;
    }

    private boolean watchdogRollDelay() {
        if (watchdogDelayChance <= 0.0D) return false;
        return watchdogDelayChance >= 100.0D || Math.random() * 100.0D < watchdogDelayChance;
    }

    /** Withholds the hit until the configured window expires; the tick handler replays it. */
    private void holdWatchdog(PacketBus.Event event, Packet packet) {
        synchronized (watchdogHeld) {
            watchdogHeld.add(packet);
        }
        watchdogHolding = true;
        watchdogHoldTicks = 0;
        watchdogHoldTillGround = watchdogTillGround;
        if (watchdogHoldTillGround) {
            watchdogHoldLimit = Math.max(1, watchdogMaxAirDelay);
        } else {
            int min = Math.min(watchdogDelayMin, watchdogDelayMax);
            int max = Math.max(watchdogDelayMin, watchdogDelayMax);
            watchdogHoldLimit = max > min ? min + (int) (Math.random() * (max - min + 1)) : min;
        }
        event.cancel();
    }

    /** Releases the backlog, runs the delayed jump and reaction swing, and aborts on a setback. */
    private void tickWatchdog(EntityPlayerSP player) {
        if (!watchdogMode) {
            if (watchdogHolding) releaseWatchdog();
            return;
        }
        if (watchdogAbort) {
            watchdogAbort = false;
            clearWatchdog();
        }
        if (watchdogHolding && player != null) {
            watchdogHoldTicks++;
            boolean expired = watchdogHoldTillGround
                    ? (player.onGround && watchdogHoldTicks > 0)
                    || watchdogHoldTicks >= watchdogHoldLimit
                    : watchdogHoldTicks >= watchdogHoldLimit;
            if (expired || !isEnabled()) releaseWatchdog();
        }
        if (watchdogJumpPending && System.nanoTime() >= watchdogJumpDeadline) {
            watchdogJumpPending = false;
            if (player != null) jump(player);
        }
        if (watchdogAttackRequested) {
            watchdogAttackRequested = false;
            if (player != null) {
                EntityLivingBase target = nearestTarget(player, watchdogAttackRange);
                int tick = player.ticksExisted;
                if (target != null && mc.playerController != null
                        && ClickState.canAttack(tick)) {
                    // Swing before the attack, as a real click does, and share the one-attack
                    // per-tick budget so KillAura or a clicker cannot add a second C02.
                    ClickState.markAttack(tick);
                    player.swingItem();
                    mc.playerController.attackEntity(player, target);
                }
            }
        }
    }

    private void releaseWatchdog() {
        List<Packet> packets;
        synchronized (watchdogHeld) {
            if (watchdogHeld.isEmpty()) {
                watchdogHolding = false;
                return;
            }
            packets = new ArrayList<Packet>(watchdogHeld);
            watchdogHeld.clear();
        }
        watchdogHolding = false;
        for (Packet packet : packets) {
            PacketBus.deliver(packet);
        }
    }

    private void clearWatchdog() {
        synchronized (watchdogHeld) {
            watchdogHeld.clear();
        }
        watchdogHolding = false;
    }

    private EntityLivingBase nearestTarget(EntityPlayerSP player, double range) {
        if (mc.theWorld == null) return null;
        EntityLivingBase best = null;
        double bestDistance = range * range;
        List<?> entities = mc.theWorld.getEntitiesWithinAABB(EntityLivingBase.class,
                player.getEntityBoundingBox().expand(range, range, range));
        for (Object object : entities) {
            EntityLivingBase entity = (EntityLivingBase) object;
            if (entity == player || !entity.isEntityAlive()) continue;
            double distance = player.getDistanceSqToEntity(entity);
            if (distance <= bestDistance) {
                bestDistance = distance;
                best = entity;
            }
        }
        return best;
    }

    /**
     * Delay and Dynamic: withhold the knockback instead of rewriting it. Delay replays it after
     * a random number of ticks; Dynamic only holds an airborne hit and replays it on landing (or
     * at the range's high end), then queues the jump that answers it. A grounded Dynamic hit is
     * left alone and only schedules the jump, matching a jump reset. Both the velocity packet
     * and the player's explosion motion are held.
     */
    private void handleVelocityHold(PacketBus.Event event, Packet packet, int id) {
        boolean jumpWorthy;
        if (packet instanceof S12PacketEntityVelocity) {
            S12PacketEntityVelocity p = (S12PacketEntityVelocity) packet;
            if (p.getEntityID() != id) return;
            jumpWorthy = p.getMotionY() / 8000.0D > MIN_JUMP_KNOCKBACK;
        } else if (packet instanceof S27PacketExplosion) {
            // S27 carries the local player's explosion motion; a packet without motion only
            // destroys blocks and is left to arrive on time.
            S27PacketExplosion p = (S27PacketExplosion) packet;
            if (p.func_149144_d() <= 0.0D
                    && p.func_149149_c() == 0.0D && p.func_149147_e() == 0.0D) {
                return;
            }
            jumpWorthy = p.func_149144_d() > MIN_JUMP_KNOCKBACK;
        } else {
            return;
        }

        if (dynamicMode && onGround) {
            if (jumpWorthy) jumpResetPending = true;
            return;
        }

        synchronized (velocityHeld) {
            boolean first = !velocityHolding;
            velocityHeld.add(packet);
            velocityHolding = true;
            if (first) {
                velocityHoldTicks = 0;
                velocityHoldJumpWorthy = jumpWorthy;
                // Dynamic's hold is bounded by the high end; Delay randomises inside the range.
                velocityHoldLimit = dynamicMode ? velocityDelayHigh : randomVelocityDelay();
            } else if (jumpWorthy) {
                velocityHoldJumpWorthy = true;
            }
        }
        event.cancel();
    }

    private int randomVelocityDelay() {
        int low = velocityDelayLow;
        int high = velocityDelayHigh;
        return high > low ? low + (int) (Math.random() * (high - low + 1)) : low;
    }

    /** Releases the held hit on time or landing; the tick handler owns all timing. */
    private void tickVelocityHold(EntityPlayerSP player) {
        if (!delayMode && !dynamicMode) {
            if (velocityHolding) releaseVelocityHold(false);
            return;
        }
        if (velocityHoldAbort) {
            velocityHoldAbort = false;
            clearVelocityHold();
        }
        if (!velocityHolding || player == null) return;

        velocityHoldTicks++;
        boolean expired = dynamicMode
                ? (player.onGround && velocityHoldTicks > 0)
                || velocityHoldTicks >= velocityHoldLimit
                : velocityHoldTicks >= velocityHoldLimit;
        if (expired || !isEnabled()) {
            releaseVelocityHold(dynamicMode && player.onGround);
        }
    }

    private void releaseVelocityHold(boolean scheduleJump) {
        List<Packet> packets;
        synchronized (velocityHeld) {
            if (velocityHeld.isEmpty()) {
                velocityHolding = false;
                return;
            }
            packets = new ArrayList<Packet>(velocityHeld);
            velocityHeld.clear();
        }
        boolean jumpWorthy = velocityHoldJumpWorthy;
        velocityHolding = false;
        velocityHoldJumpWorthy = false;
        for (Packet packet : packets) {
            PacketBus.deliver(packet);
        }
        if (scheduleJump && jumpWorthy) jumpResetPending = true;
    }

    private void clearVelocityHold() {
        synchronized (velocityHeld) {
            velocityHeld.clear();
        }
        velocityHolding = false;
        velocityHoldJumpWorthy = false;
    }

    /**
     * AAC needs the same "attack since the last movement packet" flag Rise reads from its
     * packet helper. The flag is written on the channel thread and read on the client thread.
     */
    private void onOutbound(PacketBus.Event event) {
        if (!active) return;
        Packet packet = event.packet();
        if (packet instanceof C02PacketUseEntity
                && ((C02PacketUseEntity) packet).getAction()
                == C02PacketUseEntity.Action.ATTACK) {
            attackedSinceMovement = true;
        } else if (packet instanceof C03PacketPlayer) {
            attackedSinceMovement = false;
        }
    }

    private void resetModeState() {
        velocityActive = false;
        velocityTicks = 0;
        attackedSinceMovement = false;
        MovementInputStack.uninstall("Velocity.Ground");
    }

    @Override
    public void onEnable() {
        syncSettings();
        resetModeState();
        lastMode = mode();
        watchdogAbsorbed = false;
        watchdogHasVelocity = false;
        watchdogJumpPending = false;
        watchdogAttackRequested = false;
        watchdogAbort = false;
        watchdogHolding = false;
        clearWatchdog();
        velocityHolding = false;
        velocityHoldAbort = false;
        velocityHoldTicks = 0;
        velocityHoldJumpWorthy = false;
        clearVelocityHold();
        clampPending = false;
        active = true;
        if (mc.thePlayer != null) {
            playerId = mc.thePlayer.getEntityId();
            momentumX = mc.thePlayer.motionX;
            momentumY = mc.thePlayer.motionY;
            momentumZ = mc.thePlayer.motionZ;
        }
    }

    @Override
    public void onDisable() {
        jumpResetPending = false;
        jumpResetLate = false;
        watchdogAbsorbed = false;
        watchdogHasVelocity = false;
        watchdogJumpPending = false;
        watchdogAttackRequested = false;
        releaseWatchdog();
        if (velocityHoldAbort) {
            velocityHoldAbort = false;
            clearVelocityHold();
        } else {
            releaseVelocityHold(false);
        }
        clampPending = false;
        resetModeState();
        active = false;
    }

    /** One tick of input with jump forced off for Ground's cancellation tick. */
    private static final class GroundInput extends MovementInput {

        private final MovementInput delegate;

        private GroundInput(MovementInput delegate) {
            this.delegate = delegate;
        }

        @Override
        public void updatePlayerMoveState() {
            delegate.updatePlayerMoveState();
            moveForward = delegate.moveForward;
            moveStrafe = delegate.moveStrafe;
            sneak = delegate.sneak;
            jump = false;
        }
    }
}