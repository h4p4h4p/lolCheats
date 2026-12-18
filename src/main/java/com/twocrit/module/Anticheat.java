package com.twocrit.module;

import com.twocrit.command.CommandManager;
import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.SelectSetting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.Friends;
import com.twocrit.util.PacketBus;
import com.twocrit.util.SilentLook;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S0BPacketAnimation;
import net.minecraft.network.play.server.S12PacketEntityVelocity;
import net.minecraft.network.play.server.S14PacketEntity;
import net.minecraft.network.play.server.S14PacketEntity.S15PacketEntityRelMove;
import net.minecraft.network.play.server.S14PacketEntity.S17PacketEntityLookMove;
import net.minecraft.network.play.server.S18PacketEntityTeleport;
import net.minecraft.network.play.server.S19PacketEntityStatus;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import net.minecraft.world.WorldSettings;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Anticheat: a client-side detector that follows the rules of NoCheatPlus and Intave.
 *
 * <p>The movement side follows NCP's SurvivalFly envelope: its {@code Magic.WALK_SPEED}
 * of 0.221, the 1.3 sprint multiplier (0.2873), the {@code Magic.FRICTION_MEDIUM_AIR}
 * allowance of 0.98 against the previous move, the 2.5 ice modifier and the 0.13 sneak /
 * 0.16 using-item speeds. A single fast move is not enough to report: excess accumulates
 * and decays, and a position burst from a lagging connection resets the window instead of
 * counting as speed. Intave's Physics rules add the creative-game-mode exemptions, the
 * item-use slowdown check and the sprint checks for sneaking, blindness and moving
 * backwards.</p>
 *
 * <p>The fight side takes its distances from NCP's FightConfig: the 4.4 block survival
 * reach (6.0 in creative), and the 15 attacks/second Speed limit. Hits are read from the
 * server's hurt status packets rather than from {@code hurtTime}, so a target that is hit
 * on every tick still counts. A swing is only attributed to entities inside the attacker's
 * view cone, so two nearby fights are not mixed together. Intave's AttackRaytrace supplies
 * the Hitbox and Wall checks: the attacker's own eye ray must meet the target's hitbox and
 * must not pass through a solid block. NoSwing follows NCP's Fight check and reads the
 * server's arm animation packets.</p>
 *
 * <p>Velocity is checked from the server's own knockback packet: after an S12 that carries
 * upward motion, the victim has to rise over the next three ticks. A client that cancels
 * knockback stays on the ground instead. Local motion fields are not used, because they are
 * this client's prediction rather than evidence of what the other client did.</p>
 *
 * <p>Timer, AutoClicker and Fly use the same packet/position history: position packet rate,
 * swing interval spread and hovering or climbing without support below. BadPackets follows
 * Intave's ProtocolScanner and rejects invalid positions, rotations and pitch values.</p>
 *
 * <p>Every flag raises a per-player, per-check violation level, as NCP does. The Checks
 * dropdown is the allowlist for the whole module; only selected checks run. Self is a
 * separate toggle: turning it on lets the local player's own movement and attacks be
 * checked by the selected Speed, Sprint, NoSlowdown, BadPackets, Reach and KillAura checks.
 * Friends on the client's friend list are never flagged, and AntiBot's NPCs are always skipped.</p>
 */
public class Anticheat extends Module {

    // NoCheatPlus Magic constants.
    private static final double NCP_WALK_SPEED = 0.221D;
    private static final double NCP_SPRINT_MULTIPLIER = 1.3D;
    private static final double NCP_SNEAK_SPEED = 0.13D;
    private static final double NCP_BLOCK_SPEED = 0.16D;
    private static final double NCP_AIR_FRICTION = 0.98D;
    private static final double NCP_ICE_MULTIPLIER = 2.5D;
    private static final double NCP_POTION_STEP = 0.2D;

    // NoCheatPlus FightConfig defaults.
    private static final double NCP_REACH = 4.4D;
    private static final double NCP_REACH_MARGIN = 0.15D;
    private static final double NCP_CREATIVE_REACH = 6.0D;
    /** Vanilla reach is 3.0; the local player's eye trace needs no latency margin. */
    private static final double SELF_REACH = 3.15D;
    private static final int ATTACK_WINDOW_TICKS = 20;
    private static final int ATTACK_LIMIT = 15;

    /** One move is not a pattern; this much excess over the accumulated window is. */
    private static final double SPEED_TOLERANCE = 0.03D;
    private static final double SPEED_ALARM = 0.30D;
    private static final double SPEED_DECAY = 0.93D;
    /** Excess has to persist this many ticks before it can alarm. */
    private static final int SPEED_MIN_TICKS = 4;
    private static final double MAX_MOVEMENT = 5.0D;
    private static final double MAX_TELEPORT = 5.0D;
    private static final long REPORT_INTERVAL_MS = 1000L;
    private static final double AIM_RAY_LENGTH = 6.5D;

    /** A victim has to be inside this cone around the attacker's server-side look. */
    private static final double REACH_ANGLE_DEGREES = 60.0D;
    /** Intave's AttackRaytrace: the look ray must meet the hitbox and no solid block. */
    private static final double HITBOX_MARGIN = 0.25D;
    private static final double WALL_MARGIN = 0.50D;
    /** Above this ping the raytrace position is too uncertain to judge. */
    private static final int HITBOX_MAX_PING = 200;
    private static final int HITBOX_MAX_PING_DIFF = 150;
    private static final int HITBOX_STRIKES = 3;
    private static final int WALL_STRIKES = 3;
    /** A fast flick makes the client-side rotation ambiguous; skip the raytrace then. */
    private static final float ROTATION_SNAP_DEGREES = 15.0F;
    /** NCP Fight NoSwing: the arm animation must be this close to the hurt packet. */
    private static final int NOSWING_WINDOW_TICKS = 6;
    private static final int NOSWING_STRIKES = 3;
    /** Above this ping a late swing and hurt packet cannot be matched reliably. */
    private static final int NOSWING_MAX_PING = 200;
    /** Repeated sightings must fall inside this window, or the count starts again. */
    private static final int STRIKE_WINDOW_TICKS = 60;
    /** Hurt status packets are matched to a swing for this many ticks. */
    private static final int HURT_WINDOW_TICKS = 2;
    /** NCP SurvivalFly and Intave Physics: sprint while slowed or unfit is not vanilla. */
    private static final int SPRINT_TICKS = 3;
    private static final int NOSLOW_TICKS = 3;
    private static final double SPRINT_MIN_MOVE = 0.12D;
    private static final double SPRINT_MAX_MOVE = 1.0D;
    private static final double SPRINT_BACKWARDS_DOT = -0.5D;
    private static final int BAD_PACKET_STRIKES = 2;
    private static final double WORLD_BORDER = 3.0E7D;
    /** Two 5-block jumps inside a second are a pattern; one is a lag correction. */
    private static final int TELEPORT_STRIKE_TICKS = 20;

    // A knockback has to be strong enough to be worth checking, and the victim has
    // to rise by a fraction of the distance the packet asked for.
    private static final double MIN_VERTICAL_KNOCKBACK = 0.2D;
    private static final int VELOCITY_WINDOW_TICKS = 3;
    private static final double VELOCITY_RISE_FRACTION = 0.30D;
    private static final double VELOCITY_RISE_SCALE = 2.2D;
    private static final int VELOCITY_STRIKES = 2;

    /** Vanilla sends about one position packet per tick while moving. */
    private static final int TIMER_WINDOW_TICKS = 20;
    private static final int TIMER_PACKET_LIMIT = 27;
    private static final int TIMER_STRIKES = 2;
    private static final int PACKET_BURST = 2;

    /** A jump lasts about ten ticks; a full second airborne with no drift is not one. */
    private static final int FLY_WINDOW_TICKS = 20;
    private static final double FLY_DRIFT = 0.25D;
    private static final double FLY_ASCEND = 0.5D;
    private static final double FLY_SUPPORT_DEPTH = 4.0D;

    private static final int AUTOCLICK_SWINGS = 25;
    private static final double AUTOCLICK_STDDEV = 0.35D;
    private static final double AUTOCLICK_MEAN_TICKS = 4.0D;

    /** NCP's violation level falls one step after this many quiet ticks. */
    private static final int VL_DECAY_TICKS = 200;

    private static final String CHECK_SPEED = "Speed";
    private static final String CHECK_FLY = "Fly";
    private static final String CHECK_TELEPORT = "Teleport";
    private static final String CHECK_VELOCITY = "Velocity";
    private static final String CHECK_REACH = "Reach";
    private static final String CHECK_HITBOX = "Hitbox";
    private static final String CHECK_WALL = "Wall";
    private static final String CHECK_KILL_AURA = "KillAura";
    private static final String CHECK_NO_SWING = "NoSwing";
    private static final String CHECK_NO_SLOWDOWN = "NoSlowdown";
    private static final String CHECK_SPRINT = "Sprint";
    private static final String CHECK_BAD_PACKETS = "BadPackets";
    private static final String CHECK_TIMER = "Timer";
    private static final String CHECK_AUTO_CLICKER = "AutoClicker";
    private static final String[] CHECKS = {
            CHECK_SPEED, CHECK_FLY, CHECK_TELEPORT, CHECK_VELOCITY, CHECK_REACH,
            CHECK_HITBOX, CHECK_WALL, CHECK_KILL_AURA, CHECK_NO_SWING, CHECK_NO_SLOWDOWN,
            CHECK_SPRINT, CHECK_BAD_PACKETS, CHECK_TIMER, CHECK_AUTO_CLICKER
    };

    /** Selected checks are the allowlist; all are on by default. */
    private final SelectSetting checksSetting = new SelectSetting("Checks", CHECKS).selectAll();
    /** Whether the local player's own movement and attacks are checked too. */
    private final BooleanSetting selfSetting = new BooleanSetting("Self", true);
    /** Chat alerts start at this level; the level still rises below it. */
    private final SliderSetting alertVlSetting =
            new SliderSetting("Alert VL", 1.0D, 1.0D, 10.0D, 1.0D);
    private final Minecraft mc = Minecraft.getMinecraft();
    private final Map<Integer, SpeedState> speedStates = new HashMap<>();
    private final Map<Integer, Deque<Integer>> attackTicks = new HashMap<>();
    /** Player id + victim id, to the hurt tick that pair was last read. */
    private final Map<Long, Integer> lastCombatTicks = new HashMap<>();
    /** Victim id to the tick its hurt status packet arrived. */
    private final Map<Integer, Integer> hurtTicks = new HashMap<>();
    private final Map<String, Long> lastReport = new HashMap<>();
    private final Deque<Integer> selfAttackTicks = new ArrayDeque<>();
    private final Map<Integer, Integer> lastTeleportTicks = new HashMap<>();
    private final Map<Integer, Integer> lastAttackTicks = new HashMap<>();
    private final Map<Integer, Integer> multiAttackTicks = new HashMap<>();

    private final Map<Integer, IncomingVelocity> pendingVelocities = new HashMap<>();
    private final Map<Integer, VelocityWatch> velocityWatches = new HashMap<>();
    private final Map<Integer, Integer> velocityStrikes = new HashMap<>();

    private final Map<Integer, FlyState> flyStates = new HashMap<>();
    private final Map<Integer, TimerState> timerStates = new HashMap<>();
    private final Map<Integer, Deque<Integer>> swingTicks = new HashMap<>();
    private final Map<Integer, Float> swingProgress = new HashMap<>();
    /** Server arm animations: entity id to the tick the swing arrived. */
    private final Map<Integer, Integer> lastSwingTicks = new HashMap<>();
    private final Map<Integer, SprintState> sprintStates = new HashMap<>();
    /** Checks that need a few close sightings before they report, keyed name:check. */
    private final Map<String, CombatStrike> combatStrikes = new HashMap<>();
    /** Hurt packets waiting for a late arm swing, keyed attacker/victim pair. */
    private final Map<Long, Deque<Integer>> pendingNoSwing = new HashMap<>();
    /** NCP-style violation level and the tick it last rose, keyed name:check. */
    private final Map<String, Violation> violations = new HashMap<>();

    /** Position packets drained this tick, and the gap before they arrived. */
    private final Map<Integer, Integer> packetCounts = new HashMap<>();
    private final Map<Integer, Integer> packetGaps = new HashMap<>();
    private final Map<Integer, Integer> lastPacketTicks = new HashMap<>();

    /** Filled on the channel thread, read on the client thread. */
    private final Queue<Packet> inbound = new ConcurrentLinkedQueue<>();
    private volatile boolean listening;
    private World world;

    public Anticheat() {
        super("Anticheat", Category.EXPLOITS);
        settings.add(checksSetting);
        settings.add(selfSetting);
        settings.add(alertVlSetting);
        MinecraftForge.EVENT_BUS.register(this);
        // After the modules that rewrite packets, so the checks see what the server sent.
        PacketBus.subscribe("Anticheat", PacketBus.Direction.INBOUND, -100, event -> {
            if (!listening) return;
            Packet packet = event.packet();
            if (packet instanceof S0BPacketAnimation
                    || packet instanceof S12PacketEntityVelocity
                    || packet instanceof S19PacketEntityStatus
                    || packet instanceof S15PacketEntityRelMove
                    || packet instanceof S17PacketEntityLookMove
                    || packet instanceof S18PacketEntityTeleport) {
                inbound.add(packet);
            }
        });
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;
        if (mc.theWorld == null || mc.thePlayer == null) {
            resetState();
            return;
        }
        if (mc.theWorld != world) {
            world = mc.theWorld;
            resetState();
        }
        listening = true;

        int tick = mc.thePlayer.ticksExisted;
        packetCounts.clear();
        packetGaps.clear();
        drainInbound(tick);

        Set<Integer> present = new HashSet<>();
        for (EntityPlayer player : mc.theWorld.playerEntities) {
            if (player == null) continue;
            present.add(player.getEntityId());
            boolean self = player == mc.thePlayer;
            if (self) {
                // The local player is still checked for movement, which also exercises
                // the client's own Speed, AutoSprint and NoSlowdown modules. Attacks are
                // checked in onAttack.
                if (selfSetting.getValue()) {
                    if (checksSetting.isSelected(CHECK_SPEED)) checkSpeed(player);
                    if (checksSetting.isSelected(CHECK_SPRINT)) checkSprint(player);
                    if (checksSetting.isSelected(CHECK_NO_SLOWDOWN)) checkNoSlowdown(player);
                    if (checksSetting.isSelected(CHECK_BAD_PACKETS)) checkBadPackets(player);
                }
                continue;
            }
            if (Friends.isFriend(player)) continue;
            if (AntiBot.isBot(player)) continue;

            if (checksSetting.isSelected(CHECK_SPEED)) checkSpeed(player);
            if (checksSetting.isSelected(CHECK_FLY)) checkFly(player, tick);
            if (checksSetting.isSelected(CHECK_TELEPORT)) checkTeleport(player, tick);
            if (checksSetting.isSelected(CHECK_VELOCITY)) checkVelocity(player, tick);
            if (checksSetting.isSelected(CHECK_TIMER)) checkTimer(player, tick);
            if (checksSetting.isSelected(CHECK_AUTO_CLICKER)) checkAutoClicker(player, tick);
            if (checksSetting.isSelected(CHECK_SPRINT)) checkSprint(player);
            if (checksSetting.isSelected(CHECK_NO_SLOWDOWN)) checkNoSlowdown(player);
            if (checksSetting.isSelected(CHECK_BAD_PACKETS)) checkBadPackets(player);
            if (checksSetting.isSelected(CHECK_REACH)
                    || checksSetting.isSelected(CHECK_HITBOX)
                    || checksSetting.isSelected(CHECK_WALL)
                    || checksSetting.isSelected(CHECK_NO_SWING)
                    || checksSetting.isSelected(CHECK_KILL_AURA)) {
                checkCombat(player, tick);
            }
        }

        speedStates.keySet().retainAll(present);
        attackTicks.keySet().retainAll(present);
        lastCombatTicks.entrySet().removeIf(entry -> tick - entry.getValue() > 10);
        hurtTicks.values().removeIf(hurtTick -> tick - hurtTick > HURT_WINDOW_TICKS + 1);
        lastTeleportTicks.keySet().retainAll(present);
        lastAttackTicks.keySet().retainAll(present);
        multiAttackTicks.keySet().retainAll(present);
        pendingVelocities.keySet().retainAll(present);
        velocityWatches.keySet().retainAll(present);
        velocityStrikes.keySet().retainAll(present);
        flyStates.keySet().retainAll(present);
        timerStates.keySet().retainAll(present);
        swingTicks.keySet().retainAll(present);
        swingProgress.keySet().retainAll(present);
        lastSwingTicks.keySet().retainAll(present);
        sprintStates.keySet().retainAll(present);
        lastPacketTicks.keySet().retainAll(present);
        combatStrikes.entrySet().removeIf(entry ->
                tick - entry.getValue().lastTick > STRIKE_WINDOW_TICKS);
        Iterator<Map.Entry<Long, Deque<Integer>>> pendingIterator =
                pendingNoSwing.entrySet().iterator();
        while (pendingIterator.hasNext()) {
            Deque<Integer> hurts = pendingIterator.next().getValue();
            while (!hurts.isEmpty() && tick - hurts.peekFirst() > NOSWING_WINDOW_TICKS) {
                hurts.pollFirst();
            }
            if (hurts.isEmpty()) pendingIterator.remove();
        }
        while (!selfAttackTicks.isEmpty()
                && tick - selfAttackTicks.peekFirst() >= ATTACK_WINDOW_TICKS) {
            selfAttackTicks.pollFirst();
        }
        decayViolations(tick);
    }

    // ---- Packet history --------------------------------------------------

    /** Moves the channel thread's packets onto the client thread, with the current tick. */
    private void drainInbound(int tick) {
        Packet packet;
        int drained = 0;
        while ((packet = inbound.poll()) != null) {
            if (++drained > 2048) {
                // A frozen client should not spend a whole tick on a backlog; the queue
                // keeps the rest for the next tick.
                break;
            }
            if (packet instanceof S0BPacketAnimation) {
                S0BPacketAnimation animation = (S0BPacketAnimation) packet;
                if (animation.getAnimationType() == 0) {
                    lastSwingTicks.put(animation.getEntityID(), tick);
                }
            } else if (packet instanceof S19PacketEntityStatus) {
                S19PacketEntityStatus status = (S19PacketEntityStatus) packet;
                if (status.getOpCode() == 2) {
                    Entity entity = status.getEntity(mc.theWorld);
                    if (entity != null) hurtTicks.put(entity.getEntityId(), tick);
                }
            } else if (packet instanceof S12PacketEntityVelocity) {
                S12PacketEntityVelocity velocity = (S12PacketEntityVelocity) packet;
                pendingVelocities.put(velocity.getEntityID(), new IncomingVelocity(
                        velocity.getMotionY() / 8000.0D,
                        Math.hypot(velocity.getMotionX() / 8000.0D,
                                velocity.getMotionZ() / 8000.0D)));
            } else if (packet instanceof S15PacketEntityRelMove
                    || packet instanceof S17PacketEntityLookMove
                    || packet instanceof S18PacketEntityTeleport) {
                int id;
                if (packet instanceof S18PacketEntityTeleport) {
                    id = ((S18PacketEntityTeleport) packet).getEntityId();
                } else {
                    // The relative-move packets are nested in S14PacketEntity and only
                    // expose the entity through the world.
                    Entity moved = ((S14PacketEntity) packet).getEntity(mc.theWorld);
                    if (moved == null) continue;
                    id = moved.getEntityId();
                }
                Integer last = lastPacketTicks.get(id);
                if (last != null) {
                    int gap = tick - last;
                    Integer previous = packetGaps.get(id);
                    if (previous == null || gap > previous) packetGaps.put(id, gap);
                }
                lastPacketTicks.put(id, tick);
                packetCounts.merge(id, 1, Integer::sum);
            }
        }
    }

    /**
     * A lagging connection delivers several position packets at once, and a correction
     * replaces the position outright. Neither is a movement packet, so the movement
     * checks skip that tick instead of adding the jump to the buffer.
     */
    private boolean reliableMovement(EntityPlayer player) {
        int id = player.getEntityId();
        return packetCounts.getOrDefault(id, 0) <= PACKET_BURST
                && packetGaps.getOrDefault(id, 0) <= PACKET_BURST;
    }

    // ---- Movement --------------------------------------------------------

    /**
     * SurvivalFly's horizontal limit: the applicable base speed, or the previous
     * move after air friction, whichever is larger.
     */
    private void checkSpeed(EntityPlayer player) {
        SpeedState state = speedStates.get(player.getEntityId());
        if (state == null) {
            state = new SpeedState();
            speedStates.put(player.getEntityId(), state);
        }

        if (!canCheckMovement(player) || !reliableMovement(player)) {
            state.reset();
            return;
        }

        double dx = player.posX - player.lastTickPosX;
        double dz = player.posZ - player.lastTickPosZ;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        if (horizontal > MAX_MOVEMENT) {
            state.reset();
            return;
        }

        // On the ground the base speed is the whole allowance: vanilla sprinting is
        // 0.2806, below NCP's 0.2873. In the air the previous move after friction is
        // allowed to carry, which is what keeps a sprint jump legal.
        double base = baseSpeed(player);
        double allowed = player.onGround ? base
                : Math.max(base, state.lastHorizontal * NCP_AIR_FRICTION);
        if (onIce(player)) allowed = Math.max(allowed, base * NCP_ICE_MULTIPLIER);

        double excess = horizontal - allowed;
        if (excess > SPEED_TOLERANCE) {
            state.fastTicks++;
            state.buffer += excess;
        } else {
            state.fastTicks = 0;
            state.buffer *= SPEED_DECAY;
        }
        if (state.fastTicks >= SPEED_MIN_TICKS && state.buffer > SPEED_ALARM) {
            report(player, "Speed", String.format(Locale.ROOT, "%.2f > %.2f",
                    horizontal, allowed));
            state.buffer = 0.0D;
            state.fastTicks = 0;
        }
        state.lastHorizontal = horizontal;
    }

    private boolean canCheckMovement(EntityPlayer player) {
        if (player.ticksExisted < 20) return false;
        if (player.isDead || player.getHealth() <= 0.0F || player.isSpectator()) return false;
        if (isCreative(player) || player.capabilities.isFlying) return false;
        if (player.isRiding() || player.isOnLadder()) return false;
        if (player.isInWater() || player.isInLava()) return false;
        if (player.hurtTime > 0) return false;
        return mc.theWorld == null || !insideWeb(player);
    }

    private double baseSpeed(EntityPlayer player) {
        double base;
        if (player.isSneaking()) {
            base = NCP_SNEAK_SPEED;
        } else if (player.isBlocking() || usingItem(player)) {
            // The 0x10 entity flag covers eating, drinking, drawing a bow and blocking
            // for remote players; isBlocking() only knows about local item use.
            base = NCP_BLOCK_SPEED;
        } else {
            base = NCP_WALK_SPEED * (player.isSprinting() ? NCP_SPRINT_MULTIPLIER : 1.0D);
        }
        PotionEffect speed = player.getActivePotionEffect(Potion.moveSpeed);
        if (speed != null) base *= 1.0D + NCP_POTION_STEP * (speed.getAmplifier() + 1);
        return base;
    }

    private static boolean usingItem(EntityPlayer player) {
        return (player.getDataWatcher().getWatchableObjectByte(0) & 0x10) != 0;
    }

    private boolean onIce(EntityPlayer player) {
        if (mc.theWorld == null) return false;
        BlockPos pos = new BlockPos(player.posX,
                player.getEntityBoundingBox().minY - 0.1D, player.posZ);
        Block block = mc.theWorld.getBlockState(pos).getBlock();
        return block == Blocks.ice || block == Blocks.packed_ice;
    }

    private boolean insideWeb(EntityPlayer player) {
        Block block = mc.theWorld.getBlockState(new BlockPos(player.posX, player.posY,
                player.posZ)).getBlock();
        return block == Blocks.web;
    }

    // ---- Other players ---------------------------------------------------

    private void checkTeleport(EntityPlayer player, int tick) {
        if (player.ticksExisted < 20 || isCreative(player) || player.isSpectator()) return;
        if (player.isRiding() || player.isDead || player.getHealth() <= 0.0F) return;
        // Explosions and knockback launches are not teleports, and a position burst
        // from a lagging client is not one either.
        if (player.hurtTime > 0 || !reliableMovement(player)) return;
        double xDiff = Math.abs(player.lastTickPosX - player.posX);
        double zDiff = Math.abs(player.lastTickPosZ - player.posZ);
        if (xDiff <= MAX_TELEPORT && zDiff <= MAX_TELEPORT) return;

        Integer last = lastTeleportTicks.get(player.getEntityId());
        lastTeleportTicks.put(player.getEntityId(), tick);
        if (last != null && tick - last <= TELEPORT_STRIKE_TICKS) {
            report(player, "Teleport", String.format(Locale.ROOT, "%.1f blocks",
                    Math.max(xDiff, zDiff)));
        }
    }

    /**
     * An S12 for a remote player is evidence of the knockback the server sent, not of
     * what that client did with it. The victim has to rise by a fraction of the motion
     * in the packet; a client that cancels knockback stays on the ground.
     */
    private void checkVelocity(EntityPlayer player, int tick) {
        int id = player.getEntityId();
        IncomingVelocity incoming = pendingVelocities.remove(id);
        if (incoming != null && incoming.vertical > MIN_VERTICAL_KNOCKBACK
                && canCheckVelocity(player)) {
            velocityWatches.put(id, new VelocityWatch(incoming.vertical, player.posY,
                    tick, hasHeadroom(player)));
        }

        VelocityWatch watch = velocityWatches.get(id);
        if (watch == null || tick - watch.startTick < VELOCITY_WINDOW_TICKS) return;
        velocityWatches.remove(id);
        if (!canCheckVelocity(player)) {
            velocityStrikes.remove(id);
            return;
        }

        double rise = player.posY - watch.startY;
        // A low ceiling clips the rise even on a legitimate hit, so only a player with
        // room above is checked.
        if (watch.headroom && rise < watch.vertical * VELOCITY_RISE_SCALE
                * VELOCITY_RISE_FRACTION) {
            int strikes = velocityStrikes.getOrDefault(id, 0) + 1;
            if (strikes >= VELOCITY_STRIKES) {
                report(player, "Velocity", String.format(Locale.ROOT, "rise %.2f", rise));
                strikes = 0;
            }
            velocityStrikes.put(id, strikes);
        } else {
            velocityStrikes.remove(id);
        }
    }

    private boolean canCheckVelocity(EntityPlayer player) {
        if (player.ticksExisted < 20) return false;
        if (player.isDead || player.getHealth() <= 0.0F || player.isSpectator()) return false;
        if (isCreative(player)) return false;
        if (player.isInWater() || player.isInLava() || player.isOnLadder()) return false;
        if (!reliableMovement(player)) return false;
        return !player.isRiding();
    }

    private boolean hasHeadroom(EntityPlayer player) {
        AxisAlignedBB box = player.getEntityBoundingBox();
        AxisAlignedBB above = new AxisAlignedBB(box.minX + 0.05D, box.minY + 1.0D,
                box.minZ + 0.05D, box.maxX - 0.05D, box.maxY + 1.0D, box.maxZ - 0.05D);
        return mc.theWorld.getCollidingBoundingBoxes(player, above).isEmpty();
    }

    private void checkFly(EntityPlayer player, int tick) {
        int id = player.getEntityId();
        if (player.ticksExisted < 20 || isCreative(player)
                || player.capabilities.isFlying || player.isSpectator()
                || player.isDead || player.getHealth() <= 0.0F
                || player.onGround || player.isInWater() || player.isInLava()
                || player.isOnLadder() || player.isRiding() || player.hurtTime > 0
                || !reliableMovement(player)
                || Math.abs(player.posY - player.lastTickPosY) > MAX_TELEPORT) {
            flyStates.remove(id);
            return;
        }

        FlyState state = flyStates.get(id);
        if (state == null) {
            flyStates.put(id, new FlyState(tick, player.posY));
            return;
        }
        if (tick - state.startTick < FLY_WINDOW_TICKS) return;

        boolean noSupport = !hasSupportBelow(player);
        double rise = player.posY - state.startY;
        double drift = Math.abs(rise);
        state.startTick = tick;
        state.startY = player.posY;
        if (noSupport && drift < FLY_DRIFT) {
            report(player, "Fly", "hover");
        } else if (noSupport && rise > FLY_ASCEND && !player.isPotionActive(Potion.jump)) {
            report(player, "Fly", String.format(Locale.ROOT, "ascend %.1f", rise));
        }
    }

    private boolean hasSupportBelow(EntityPlayer player) {
        AxisAlignedBB box = player.getEntityBoundingBox();
        AxisAlignedBB below = new AxisAlignedBB(box.minX + 0.1D, box.minY - FLY_SUPPORT_DEPTH,
                box.minZ + 0.1D, box.maxX - 0.1D, box.minY - 0.1D, box.maxZ - 0.1D);
        return !mc.theWorld.getCollidingBoundingBoxes(player, below).isEmpty();
    }

    /**
     * NCP SurvivalFly's sprint checks: a vanilla client cannot keep sprinting while
     * sneaking, blind or moving backwards. Intave's Physics check enforces the same
     * rule as part of its movement simulation.
     */
    private void checkSprint(EntityPlayer player) {
        int id = player.getEntityId();
        SprintState state = sprintStates.get(id);
        if (state == null) {
            state = new SprintState();
            sprintStates.put(id, state);
        }
        if (!canCheckSprint(player) || !player.isSprinting()) {
            state.reset();
            return;
        }

        if (player.isSneaking()) {
            if (++state.sneakTicks >= SPRINT_TICKS) {
                report(player, CHECK_SPRINT, "sneak");
                state.sneakTicks = 0;
            }
        } else {
            state.sneakTicks = 0;
        }

        if (player.isPotionActive(Potion.blindness)) {
            if (++state.blindTicks >= SPRINT_TICKS) {
                report(player, CHECK_SPRINT, "blind");
                state.blindTicks = 0;
            }
        } else {
            state.blindTicks = 0;
        }

        if (movingBackwards(player)) {
            if (++state.backTicks >= SPRINT_TICKS) {
                report(player, CHECK_SPRINT, "backwards");
                state.backTicks = 0;
            }
        } else {
            state.backTicks = 0;
        }
    }

    /**
     * NCP's SurvivalFly no-slowdown mode and Intave's Physics item-use rule: a player
     * who keeps sprinting while eating, drinking, drawing or blocking ignores the
     * slowdown the server expects.
     */
    private void checkNoSlowdown(EntityPlayer player) {
        int id = player.getEntityId();
        SprintState state = sprintStates.get(id);
        if (state == null) {
            state = new SprintState();
            sprintStates.put(id, state);
        }
        if (!canCheckSprint(player) || !player.isSprinting()
                || (!usingItem(player) && !player.isBlocking())) {
            state.useTicks = 0;
            return;
        }
        if (++state.useTicks >= NOSLOW_TICKS) {
            report(player, CHECK_NO_SLOWDOWN, "using item");
            state.useTicks = 0;
        }
    }

    private boolean canCheckSprint(EntityPlayer player) {
        if (player.ticksExisted < 20) return false;
        if (player.isDead || player.getHealth() <= 0.0F || player.isSpectator()) return false;
        if (player.capabilities.isFlying) return false;
        if (player.isRiding() || player.isOnLadder()) return false;
        if (player.isInWater() || player.isInLava()) return false;
        if (!reliableMovement(player)) return false;
        return player.hurtTime <= 0;
    }

    /** True when the horizontal move points more than 120 degrees away from the look. */
    private static boolean movingBackwards(EntityPlayer player) {
        double dx = player.posX - player.lastTickPosX;
        double dz = player.posZ - player.lastTickPosZ;
        double length = Math.hypot(dx, dz);
        if (length < SPRINT_MIN_MOVE || length > SPRINT_MAX_MOVE) return false;
        double yaw = Math.toRadians(player.rotationYaw);
        double dot = (dx * -Math.sin(yaw) + dz * Math.cos(yaw)) / length;
        return dot < SPRINT_BACKWARDS_DOT;
    }

    /** Intave ProtocolScanner: positions and rotations must stay inside the protocol. */
    private void checkBadPackets(EntityPlayer player) {
        if (player.ticksExisted < 5 || player.isDead || player.isSpectator()) return;
        String detail = null;
        if (!isFinite(player.posX) || !isFinite(player.posY) || !isFinite(player.posZ)
                || Math.abs(player.posX) > WORLD_BORDER
                || Math.abs(player.posZ) > WORLD_BORDER) {
            detail = "position";
        } else if (!isFinite(player.rotationYaw) || !isFinite(player.rotationPitch)) {
            detail = "rotation";
        } else if (player.rotationPitch < -90.001F || player.rotationPitch > 90.001F) {
            detail = "pitch";
        }
        if (detail == null) {
            clearStrike(player, CHECK_BAD_PACKETS);
        } else {
            strike(player, CHECK_BAD_PACKETS, detail, BAD_PACKET_STRIKES);
        }
    }

    /** The tab list carries the real game mode; capabilities only know the local player. */
    private boolean isCreative(EntityPlayer player) {
        if (player.capabilities.isCreativeMode) return true;
        if (mc.getNetHandler() == null) return false;
        NetworkPlayerInfo info = mc.getNetHandler().getPlayerInfo(player.getUniqueID());
        return info != null && info.getGameType() == WorldSettings.GameType.CREATIVE;
    }

    /** The server-reported ping; 0 when the player has no tab-list entry. */
    private int ping(EntityPlayer player) {
        if (mc.getNetHandler() == null) return 0;
        NetworkPlayerInfo info = mc.getNetHandler().getPlayerInfo(player.getUniqueID());
        return info == null ? 0 : info.getResponseTime();
    }

    private static boolean isFinite(double value) {
        return !Double.isNaN(value) && !Double.isInfinite(value);
    }

    private static boolean isFinite(float value) {
        return !Float.isNaN(value) && !Float.isInfinite(value);
    }

    private void checkTimer(EntityPlayer player, int tick) {
        int id = player.getEntityId();
        TimerState state = timerStates.get(id);
        if (state == null) {
            state = new TimerState(tick);
            timerStates.put(id, state);
        }
        state.packets += packetCounts.getOrDefault(id, 0);
        if (tick - state.startTick < TIMER_WINDOW_TICKS) return;

        if (state.packets > TIMER_PACKET_LIMIT) {
            state.strikes++;
            if (state.strikes >= TIMER_STRIKES) {
                report(player, "Timer", state.packets + "/20t");
                state.strikes = 0;
            }
        } else {
            state.strikes = 0;
        }
        state.startTick = tick;
        state.packets = 0;
    }

    /**
     * Autoclickers keep a swing interval that is too regular for a hand. The swing is
     * read from the arm animation, which remote players send, and a single extra sample
     * from the end of an animation only adds spread.
     */
    private void checkAutoClicker(EntityPlayer player, int tick) {
        int id = player.getEntityId();
        float progress = player.swingProgress;
        Float previous = swingProgress.put(id, progress);
        if (previous == null || progress >= previous - 0.05F) return;

        Deque<Integer> swings = swingTicks.get(id);
        if (swings == null) {
            swings = new ArrayDeque<>();
            swingTicks.put(id, swings);
        }
        swings.addLast(tick);
        while (swings.size() > AUTOCLICK_SWINGS) swings.pollFirst();
        if (swings.size() < AUTOCLICK_SWINGS - 1) return;

        int intervals = 0;
        int total = 0;
        int last = -1;
        for (int swing : swings) {
            if (last >= 0) {
                total += swing - last;
                intervals++;
            }
            last = swing;
        }
        if (intervals == 0) return;
        double mean = total / (double) intervals;
        double variance = 0.0D;
        last = -1;
        for (int swing : swings) {
            if (last >= 0) {
                double delta = (swing - last) - mean;
                variance += delta * delta;
            }
            last = swing;
        }
        variance /= intervals;
        if (mean <= AUTOCLICK_MEAN_TICKS
                && Math.sqrt(variance) <= AUTOCLICK_STDDEV) {
            report(player, "AutoClicker", String.format(Locale.ROOT, "%.1f CPS",
                    20.0D / mean));
            swings.clear();
        }
    }

    /**
     * Attributes hurt status packets to a nearby swinging player and runs the NCP reach,
     * Intave hitbox/wall and attack-frequency checks. A pair is read once per hurt packet,
     * so a hit that stays in the hurt window for two ticks is not counted twice.
     */
    private void checkCombat(EntityPlayer player, int tick) {
        if (player.ticksExisted < 20 || player.isSpectator()
                || player.isDead || player.getHealth() <= 0.0F) return;
        if (!isFinite(player.rotationYaw) || !isFinite(player.rotationPitch)) return;
        resolvePendingNoSwing(player, tick);
        boolean swung = player.swingProgress > 0.0F || hasRecentSwing(player, tick);
        if (!swung && !checksSetting.isSelected(CHECK_NO_SWING)) return;
        if (hurtTicks.isEmpty()) return;
        List<EntityLivingBase> victims = freshVictims(player, tick);
        if (victims.isEmpty()) return;

        boolean rayChecks = checksSetting.isSelected(CHECK_HITBOX)
                || checksSetting.isSelected(CHECK_WALL);
        EntityLivingBase rayVictim = rayChecks ? selectRayVictim(player, victims) : null;
        if (rayChecks && rayVictim == null) {
            clearStrike(player, CHECK_HITBOX);
            clearStrike(player, CHECK_WALL);
        }
        double limit = isCreative(player) ? NCP_CREATIVE_REACH : NCP_REACH;

        int id = player.getEntityId();
        boolean newAttack = false;
        for (EntityLivingBase victim : victims) {
            int victimId = victim.getEntityId();
            int hurtTick = hurtTicks.getOrDefault(victimId, -100);
            long pair = combatPair(id, victimId);
            Integer processed = lastCombatTicks.get(pair);
            if (processed != null && processed >= hurtTick) continue;

            double distance = ncpReach(player, victim);
            if (!swung) {
                // A hurt packet can belong to another nearby fighter. Only call it a
                // missing swing when no other player close to the victim has swung.
                if (hasOtherSwingingAttacker(player, victim, tick)) {
                    lastCombatTicks.put(pair, hurtTick);
                    clearStrike(player, CHECK_NO_SWING);
                    pendingNoSwing.remove(pair);
                    continue;
                }
                if (checksSetting.isSelected(CHECK_NO_SWING)
                        && distance <= limit + NCP_REACH_MARGIN
                        && ping(player) <= NOSWING_MAX_PING
                        && (!(victim instanceof EntityPlayer)
                        || ping((EntityPlayer) victim) <= NOSWING_MAX_PING)) {
                    // The server sends the hurt status before the arm animation, so do
                    // not judge this hit until the swing window has passed.
                    addPendingNoSwing(pair, hurtTick);
                } else {
                    clearStrike(player, CHECK_NO_SWING);
                }
            } else {
                clearStrike(player, CHECK_NO_SWING);
                pendingNoSwing.remove(pair);
            }

            lastCombatTicks.put(pair, hurtTick);
            newAttack = true;

            if (checksSetting.isSelected(CHECK_REACH)
                    && distance > limit + NCP_REACH_MARGIN) {
                report(player, CHECK_REACH, String.format(Locale.ROOT, "%.2f", distance));
            }

            // A hurt packet from a sweep or a projectile can belong to a victim off the
            // aim ray. Only the best victim on the ray is judged, so one attack makes at
            // most one raytrace sighting.
            if (swung && rayChecks && victim == rayVictim) {
                boolean reliable = reliableMovement(player)
                        && (!(victim instanceof EntityPlayer)
                        || reliableMovement((EntityPlayer) victim))
                        && combatLatency(player, victim);
                if (distance <= limit + NCP_REACH_MARGIN && reliable) {
                    checkHitbox(player, victim);
                } else {
                    clearStrike(player, CHECK_HITBOX);
                    clearStrike(player, CHECK_WALL);
                }
            }
        }
        if (!newAttack || !checksSetting.isSelected(CHECK_KILL_AURA)) return;

        if (victims.size() > 1) {
            Integer lastMulti = multiAttackTicks.put(id, tick);
            if (lastMulti != null && tick - lastMulti <= ATTACK_WINDOW_TICKS) {
                report(player, CHECK_KILL_AURA, victims.size() + " targets");
            }
        }

        Integer lastAttack = lastAttackTicks.get(id);
        if (lastAttack != null && lastAttack == tick) return;
        lastAttackTicks.put(id, tick);

        Deque<Integer> attacks = attackTicks.get(id);
        if (attacks == null) {
            attacks = new ArrayDeque<>();
            attackTicks.put(id, attacks);
        }
        while (!attacks.isEmpty() && tick - attacks.peekFirst() >= ATTACK_WINDOW_TICKS) {
            attacks.pollFirst();
        }
        attacks.addLast(tick);
        if (attacks.size() > ATTACK_LIMIT) {
            report(player, CHECK_KILL_AURA, attacks.size() + " hits/20t");
        }
    }

    /** A collision-free key for one attacker/victim pair. */
    private static long combatPair(int attacker, int victim) {
        return ((long) attacker << 32) ^ (victim & 0xFFFFFFFFL);
    }

    /** Every entity that was hurt recently and is inside the attacker's view cone. */
    private List<EntityLivingBase> freshVictims(EntityPlayer player, int tick) {
        List<EntityLivingBase> victims = new ArrayList<>();
        if (hurtTicks.isEmpty()) return victims;
        Vec3 look = lookVector(player.rotationYaw, player.rotationPitch);
        double cosLimit = Math.cos(Math.toRadians(REACH_ANGLE_DEGREES));
        double eyeY = player.posY + player.getEyeHeight();
        // Only recently hurt entities can matter; scanning the whole loaded list once
        // per player would make the NoSwing pass expensive on crowded servers.
        for (Map.Entry<Integer, Integer> entry : hurtTicks.entrySet()) {
            if (tick - entry.getValue() > HURT_WINDOW_TICKS) continue;
            Entity entity = mc.theWorld.getEntityByID(entry.getKey());
            if (!(entity instanceof EntityLivingBase) || entity == player) continue;
            EntityLivingBase living = (EntityLivingBase) entity;
            if (living.getHealth() <= 0.0F) continue;
            if (player.getDistanceToEntity(living) > 6.0D) continue;

            double dx = living.posX - player.posX;
            double dy = living.posY + living.height * 0.5D - eyeY;
            double dz = living.posZ - player.posZ;
            double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
            // At point-blank range the direction vector is too short to be meaningful.
            if (length > 0.01D
                    && (dx * look.xCoord + dy * look.yCoord + dz * look.zCoord) / length
                    < cosLimit) {
                continue;
            }
            victims.add(living);
        }
        return victims;
    }

    /** True when the server sent an arm animation or the swing is still in progress. */
    private boolean hasRecentSwing(EntityPlayer player, int tick) {
        if (player.swingProgress > 0.0F) return true;
        Integer swing = lastSwingTicks.get(player.getEntityId());
        return swing != null && tick - swing <= NOSWING_WINDOW_TICKS;
    }

    /**
     * Decides a deferred NoSwing sighting after the swing window. A lagging server pair
     * can deliver the hurt status several ticks before the arm animation; judging on the
     * hurt tick alone would flag the real swing that is still on the way.
     */
    private void addPendingNoSwing(long pair, int hurtTick) {
        Deque<Integer> hurts = pendingNoSwing.get(pair);
        if (hurts == null) {
            hurts = new ArrayDeque<>();
            pendingNoSwing.put(pair, hurts);
        }
        hurts.addLast(hurtTick);
    }

    private void resolvePendingNoSwing(EntityPlayer player, int tick) {
        if (!checksSetting.isSelected(CHECK_NO_SWING)) {
            pendingNoSwing.clear();
            return;
        }
        int id = player.getEntityId();
        Iterator<Map.Entry<Long, Deque<Integer>>> iterator =
                pendingNoSwing.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Long, Deque<Integer>> entry = iterator.next();
            if ((int) (entry.getKey() >> 32) != id) continue;

            Deque<Integer> hurts = entry.getValue();
            while (!hurts.isEmpty()) {
                int hurtTick = hurts.peekFirst();
                int age = tick - hurtTick;
                if (age < NOSWING_WINDOW_TICKS) break;
                hurts.pollFirst();
                // A skipped client tick makes the animation order unclear; do not judge it.
                if (age > NOSWING_WINDOW_TICKS) continue;

                Integer swing = lastSwingTicks.get(id);
                boolean answered = swing != null && swing >= hurtTick
                        && swing - hurtTick <= NOSWING_WINDOW_TICKS;
                if (!answered) {
                    strike(player, CHECK_NO_SWING, "no arm swing", NOSWING_STRIKES);
                }
            }
            if (hurts.isEmpty()) iterator.remove();
        }
    }

    /** Both players' reported latency must be close enough for a raytrace to mean anything. */
    private boolean combatLatency(EntityPlayer attacker, EntityLivingBase victim) {
        int attackerPing = ping(attacker);
        if (attackerPing > HITBOX_MAX_PING) return false;
        if (!(victim instanceof EntityPlayer)) return true;
        int victimPing = ping((EntityPlayer) victim);
        return victimPing <= HITBOX_MAX_PING
                && Math.abs(attackerPing - victimPing) <= HITBOX_MAX_PING_DIFF;
    }

    /**
     * Picks the hurt victim the attacker's eye ray is actually on. A sweep hit damages
     * entities beside the target, and those boxes are off the ray; checking every hurt
     * victim would flag the sweep as a hitbox miss. When the ray misses all of them, the
     * closest victim is used so a silent-aim hit still counts once.
     */
    private EntityLivingBase selectRayVictim(EntityPlayer attacker,
                                             List<EntityLivingBase> victims) {
        double limit = isCreative(attacker) ? NCP_CREATIVE_REACH : NCP_REACH;
        Vec3 eyes = attacker.getPositionEyes(1.0F);
        EntityLivingBase best = null;
        double bestDistance = Double.MAX_VALUE;
        for (EntityLivingBase victim : victims) {
            if (ncpReach(attacker, victim) > limit + NCP_REACH_MARGIN) continue;
            MovingObjectPosition hit = hitboxIntercept(attacker, victim);
            double distance = hit == null ? Double.MAX_VALUE : hit.hitVec.distanceTo(eyes);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = victim;
            }
        }
        if (best != null) return best;

        bestDistance = Double.MAX_VALUE;
        for (EntityLivingBase victim : victims) {
            double distance = ncpReach(attacker, victim);
            if (distance <= limit + NCP_REACH_MARGIN && distance < bestDistance) {
                bestDistance = distance;
                best = victim;
            }
        }
        return best;
    }

    /** Whether a different nearby player can explain the victim's hurt packet. */
    private boolean hasOtherSwingingAttacker(EntityPlayer attacker, EntityLivingBase victim,
                                             int tick) {
        for (EntityPlayer other : mc.theWorld.playerEntities) {
            if (other == null || other == attacker || other == victim) continue;
            if (AntiBot.isBot(other)) continue;
            if (other.getDistanceToEntity(victim) > NCP_REACH + 0.5D) continue;
            if (other.swingProgress > 0.0F || hasRecentSwing(other, tick)) return true;
        }
        return false;
    }

    /**
     * Intave's AttackRaytrace: run the attacker's own eye ray against the target hitbox.
     * The current and previous tick boxes are both tried, and a small margin covers the
     * position difference a lagging connection can produce.
     */
    private void checkHitbox(EntityPlayer attacker, EntityLivingBase victim) {
        float yawDelta = Math.abs(MathHelper.wrapAngleTo180_float(
                attacker.rotationYaw - attacker.prevRotationYaw));
        float pitchDelta = Math.abs(attacker.rotationPitch - attacker.prevRotationPitch);
        if (yawDelta > ROTATION_SNAP_DEGREES || pitchDelta > ROTATION_SNAP_DEGREES) {
            clearStrike(attacker, CHECK_HITBOX);
            clearStrike(attacker, CHECK_WALL);
            return;
        }

        MovingObjectPosition hit = hitboxIntercept(attacker, victim);
        if (hit == null) {
            if (checksSetting.isSelected(CHECK_HITBOX)) {
                strike(attacker, CHECK_HITBOX, "ray miss", HITBOX_STRIKES);
            }
            clearStrike(attacker, CHECK_WALL);
            return;
        }
        clearStrike(attacker, CHECK_HITBOX);
        if (!checksSetting.isSelected(CHECK_WALL)) return;

        if (wallBetween(attacker, hit)) {
            strike(attacker, CHECK_WALL, "through wall", WALL_STRIKES);
        } else {
            clearStrike(attacker, CHECK_WALL);
        }
    }

    private MovingObjectPosition hitboxIntercept(EntityPlayer attacker, EntityLivingBase victim) {
        Vec3 eyes = attacker.getPositionEyes(1.0F);
        Vec3 look = lookVector(attacker.rotationYaw, attacker.rotationPitch);
        Vec3 end = eyes.addVector(look.xCoord * AIM_RAY_LENGTH, look.yCoord * AIM_RAY_LENGTH,
                look.zCoord * AIM_RAY_LENGTH);

        AxisAlignedBB raw = victim.getEntityBoundingBox();
        AxisAlignedBB box = new AxisAlignedBB(raw.minX - HITBOX_MARGIN, raw.minY - HITBOX_MARGIN,
                raw.minZ - HITBOX_MARGIN, raw.maxX + HITBOX_MARGIN, raw.maxY + HITBOX_MARGIN,
                raw.maxZ + HITBOX_MARGIN);
        double dx = victim.lastTickPosX - victim.posX;
        double dy = victim.lastTickPosY - victim.posY;
        double dz = victim.lastTickPosZ - victim.posZ;
        AxisAlignedBB previous = new AxisAlignedBB(box.minX + dx, box.minY + dy,
                box.minZ + dz, box.maxX + dx, box.maxY + dy, box.maxZ + dz);

        MovingObjectPosition current = box.calculateIntercept(eyes, end);
        MovingObjectPosition last = previous.calculateIntercept(eyes, end);
        if (current == null) return last;
        if (last == null) return current;
        return current.hitVec.distanceTo(eyes) <= last.hitVec.distanceTo(eyes)
                ? current : last;
    }

    /** Intave's AttackRaytrace line-of-sight part: a solid block before the hit is a wall. */
    private boolean wallBetween(EntityPlayer attacker, MovingObjectPosition hit) {
        Vec3 eyes = attacker.getPositionEyes(1.0F);
        Vec3 look = lookVector(attacker.rotationYaw, attacker.rotationPitch);
        Vec3 end = eyes.addVector(look.xCoord * AIM_RAY_LENGTH, look.yCoord * AIM_RAY_LENGTH,
                look.zCoord * AIM_RAY_LENGTH);
        MovingObjectPosition block = mc.theWorld.rayTraceBlocks(eyes, end, false, true, false);
        if (block == null || block.hitVec == null) return false;
        // A block at the eyes is the attacker's own cover or a lag clip, not a wall hit.
        if (block.hitVec.distanceTo(eyes) < 0.5D) return false;
        if (!mc.theWorld.getBlockState(block.getBlockPos()).getBlock().isOpaqueCube()) {
            return false;
        }
        return block.hitVec.distanceTo(eyes) < hit.hitVec.distanceTo(eyes) - WALL_MARGIN;
    }

    /** A check that needs a few close sightings before it reports, to ride out bad packets. */
    private void strike(EntityPlayer player, String check, String detail, int required) {
        String key = player.getName() + ":" + check;
        int tick = mc.thePlayer == null ? 0 : mc.thePlayer.ticksExisted;
        CombatStrike state = combatStrikes.get(key);
        if (state == null || tick - state.lastTick > STRIKE_WINDOW_TICKS) {
            state = new CombatStrike();
        }
        state.count++;
        state.lastTick = tick;
        if (state.count >= required) {
            report(player, check, detail);
            state.count = 0;
        }
        combatStrikes.put(key, state);
    }

    private void clearStrike(EntityPlayer player, String check) {
        combatStrikes.remove(player.getName() + ":" + check);
    }

    /** NCP's distance: from the attacker's eyes to the target's centre on the eye's height. */
    private double ncpReach(EntityPlayer attacker, EntityLivingBase victim) {
        double eyeY = attacker.posY + attacker.getEyeHeight();
        double feetY = victim.getEntityBoundingBox().minY;
        double targetY = MathHelper.clamp_double(eyeY, feetY, feetY + victim.height);
        double dx = victim.posX - attacker.posX;
        double dy = targetY - eyeY;
        double dz = victim.posZ - attacker.posZ;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    // ---- Local player's attacks -----------------------------------------

    @SubscribeEvent
    public void onAttack(AttackEntityEvent event) {
        if (!isEnabled() || !selfSetting.getValue() || mc.thePlayer == null) return;
        if (event.entityPlayer != mc.thePlayer) return;
        if (!(event.target instanceof EntityLivingBase) || event.target == mc.thePlayer) return;
        EntityLivingBase target = (EntityLivingBase) event.target;
        EntityPlayer player = mc.thePlayer;
        int tick = player.ticksExisted;

        if (checksSetting.isSelected(CHECK_KILL_AURA)) {
            selfAttackTicks.addLast(tick);
            while (!selfAttackTicks.isEmpty()
                    && tick - selfAttackTicks.peekFirst() >= ATTACK_WINDOW_TICKS) {
                selfAttackTicks.pollFirst();
            }
            if (selfAttackTicks.size() > ATTACK_LIMIT) {
                report(player, "KillAura", selfAttackTicks.size() + " hits/20t");
            }

            // A click only exists while the attack key is held. KillAura
            // attacks with it up; AutoClicker and a real click keep it down.
            if (mc.gameSettings != null && !mc.gameSettings.keyBindAttack.isKeyDown()) {
                report(player, "KillAura", "auto attack");
            }

            // The server can be aimed silently while the camera looks elsewhere. The
            // camera ray is the same one vanilla uses to pick the target; a click that
            // the crosshair is not on is not something a real click produces.
            if (!cameraAimsAt(target)) {
                report(player, "KillAura", "silent aim");
            }
        }

        if (checksSetting.isSelected(CHECK_REACH)) {
            double distance = eyeToBox(player, target);
            double limit = isCreative(player) ? NCP_CREATIVE_REACH : SELF_REACH;
            if (distance > limit) {
                report(player, "Reach", String.format(Locale.ROOT, "%.2f", distance));
            }
        }
    }

    /** Whether the real camera, not the silent rotation, is on the victim. */
    private boolean cameraAimsAt(EntityLivingBase target) {
        EntityPlayer player = mc.thePlayer;
        Vec3 eyes = player.getPositionEyes(1.0F);
        Vec3 look = lookVector(SilentLook.cameraYaw(), SilentLook.cameraPitch());
        Vec3 end = eyes.addVector(look.xCoord * AIM_RAY_LENGTH, look.yCoord * AIM_RAY_LENGTH,
                look.zCoord * AIM_RAY_LENGTH);
        return target.getEntityBoundingBox().calculateIntercept(eyes, end) != null;
    }

    private static Vec3 lookVector(float yaw, float pitch) {
        double yawRadians = Math.toRadians(yaw);
        double pitchRadians = Math.toRadians(pitch);
        double cosPitch = Math.cos(pitchRadians);
        return new Vec3(-Math.sin(yawRadians) * cosPitch, -Math.sin(pitchRadians),
                Math.cos(yawRadians) * cosPitch);
    }

    /** Distance from the player's eyes to the closest point on the victim's box. */
    private static double eyeToBox(EntityPlayer player, EntityLivingBase target) {
        Vec3 eyes = player.getPositionEyes(1.0F);
        AxisAlignedBB box = target.getEntityBoundingBox();
        double x = MathHelper.clamp_double(eyes.xCoord, box.minX, box.maxX);
        double y = MathHelper.clamp_double(eyes.yCoord, box.minY, box.maxY);
        double z = MathHelper.clamp_double(eyes.zCoord, box.minZ, box.maxZ);
        double dx = eyes.xCoord - x;
        double dy = eyes.yCoord - y;
        double dz = eyes.zCoord - z;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    // ---- Reporting -------------------------------------------------------

    private void report(EntityPlayer player, String check, String detail) {
        String name = player.getName();
        String key = name + ":" + check;
        Violation violation = violations.get(key);
        if (violation == null) {
            violation = new Violation();
            violations.put(key, violation);
        }
        violation.level++;
        // Remote players have their own age counter; the decay runs on the local tick.
        violation.lastTick = mc.thePlayer == null ? 0 : mc.thePlayer.ticksExisted;
        if (violation.level < (int) alertVlSetting.getValue()) return;

        long now = System.currentTimeMillis();
        Long last = lastReport.get(key);
        if (last != null && now - last < REPORT_INTERVAL_MS) return;
        lastReport.put(key, now);

        String who = player == mc.thePlayer ? "You" : name;
        String suffix = detail == null || detail.isEmpty() ? "" : " \u00a78(" + detail + ")";
        CommandManager.sendMessage("\u00a77[\u00a7fAnticheat\u00a77] \u00a7c" + who
                + "\u00a77 failed \u00a7c" + check + "\u00a77 check \u00a78[VL "
                + violation.level + "]" + suffix);
    }

    /** NCP's violation level fades after a quiet period; one step per decay window. */
    private void decayViolations(int tick) {
        Iterator<Map.Entry<String, Violation>> iterator = violations.entrySet().iterator();
        while (iterator.hasNext()) {
            Violation violation = iterator.next().getValue();
            if (tick - violation.lastTick < VL_DECAY_TICKS) continue;
            violation.level--;
            violation.lastTick = tick;
            if (violation.level <= 0) iterator.remove();
        }
    }

    private void resetState() {
        speedStates.clear();
        attackTicks.clear();
        lastCombatTicks.clear();
        hurtTicks.clear();
        selfAttackTicks.clear();
        lastTeleportTicks.clear();
        lastAttackTicks.clear();
        multiAttackTicks.clear();
        pendingVelocities.clear();
        velocityWatches.clear();
        velocityStrikes.clear();
        flyStates.clear();
        timerStates.clear();
        swingTicks.clear();
        swingProgress.clear();
        lastSwingTicks.clear();
        sprintStates.clear();
        combatStrikes.clear();
        pendingNoSwing.clear();
        violations.clear();
        lastReport.clear();
        packetCounts.clear();
        packetGaps.clear();
        lastPacketTicks.clear();
        inbound.clear();
    }

    @Override
    public void onEnable() {
        world = null;
        listening = true;
        resetState();
        lastReport.clear();
    }

    @Override
    public void onDisable() {
        listening = false;
        resetState();
        lastReport.clear();
    }

    private static final class SpeedState {
        private double lastHorizontal;
        private double buffer;
        private int fastTicks;

        private void reset() {
            lastHorizontal = 0.0D;
            buffer = 0.0D;
            fastTicks = 0;
        }
    }

    private static final class IncomingVelocity {
        private final double vertical;
        private final double horizontal;

        private IncomingVelocity(double vertical, double horizontal) {
            this.vertical = vertical;
            this.horizontal = horizontal;
        }
    }

    private static final class VelocityWatch {
        private final double vertical;
        private final double startY;
        private final int startTick;
        private final boolean headroom;

        private VelocityWatch(double vertical, double startY, int startTick, boolean headroom) {
            this.vertical = vertical;
            this.startY = startY;
            this.startTick = startTick;
            this.headroom = headroom;
        }
    }

    private static final class FlyState {
        private int startTick;
        private double startY;

        private FlyState(int startTick, double startY) {
            this.startTick = startTick;
            this.startY = startY;
        }
    }

    private static final class TimerState {
        private int startTick;
        private int packets;
        private int strikes;

        private TimerState(int startTick) {
            this.startTick = startTick;
        }
    }

    private static final class SprintState {
        private int sneakTicks;
        private int useTicks;
        private int blindTicks;
        private int backTicks;

        private void reset() {
            sneakTicks = 0;
            useTicks = 0;
            blindTicks = 0;
            backTicks = 0;
        }
    }

    private static final class CombatStrike {
        private int count;
        private int lastTick;
    }

    private static final class Violation {
        private int level;
        private int lastTick;
    }
}
