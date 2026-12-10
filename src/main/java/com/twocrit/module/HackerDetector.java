package com.twocrit.module;

import com.twocrit.command.CommandManager;
import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.SelectSetting;
import com.twocrit.util.Friends;
import com.twocrit.util.PacketBus;
import com.twocrit.util.SilentLook;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.network.Packet;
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
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Client-side approximation of the NoCheatPlus checks.
 *
 * <p>The movement side follows SurvivalFly's horizontal envelope: its
 * {@code Magic.WALK_SPEED} of 0.221, the 1.3 sprint multiplier (0.2873), the
 * {@code Magic.FRICTION_MEDIUM_AIR} allowance of 0.98 against the previous move,
 * the 2.5 ice modifier and the 0.13 sneak / 0.16 using-item speeds. A single fast
 * move is not enough to report: excess accumulates and decays, and a position
 * burst from a lagging connection resets the window instead of counting as speed.</p>
 *
 * <p>The fight side takes its distances from NCP's FightConfig: the 4.4 block
 * survival reach, and the 15 attacks/second Speed limit. Hits are read from the
 * server's hurt status packets rather than from {@code hurtTime}, so a target that
 * is hit on every tick (and therefore keeps its hurt timer pinned) still counts.
 * A swing is only attributed to entities inside the attacker's view cone, so two
 * nearby fights are not mixed together, and a swing that hurt more than one entity
 * is reported as a multi-target aura.</p>
 *
 * <p>Velocity is checked from the server's own knockback packet: after an S12 that
 * carries upward motion, the victim has to rise over the next three ticks. A client
 * that cancels knockback stays on the ground instead. Local motion fields are not
 * used, because they are this client's prediction rather than evidence of what the
 * other client did.</p>
 *
 * <p>Timer, AutoClicker and Fly use the same packet/position history: position
 * packet rate, swing interval spread and hovering without support below.</p>
 *
 * <p>The Checks dropdown is the allowlist for the whole module; only selected checks run.
 * Self is a separate toggle: turning it on lets the local player's own movement and attacks
 * be checked by the selected Speed, Reach and KillAura checks. Friends on the client's friend
 * list are never flagged.</p>
 */
public class HackerDetector extends Module {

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
    private static final double AIM_RAY_LENGTH = 6.0D;

    /** A victim has to be inside this cone around the attacker's server-side look. */
    private static final double REACH_ANGLE_DEGREES = 60.0D;
    /** Hurt status packets are matched to a swing for this many ticks. */
    private static final int HURT_WINDOW_TICKS = 2;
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
    private static final double FLY_SUPPORT_DEPTH = 4.0D;

    private static final int AUTOCLICK_SWINGS = 25;
    private static final double AUTOCLICK_STDDEV = 0.35D;
    private static final double AUTOCLICK_MEAN_TICKS = 4.0D;

    private static final String CHECK_SPEED = "Speed";
    private static final String CHECK_FLY = "Fly";
    private static final String CHECK_TELEPORT = "Teleport";
    private static final String CHECK_VELOCITY = "Velocity";
    private static final String CHECK_REACH = "Reach";
    private static final String CHECK_KILL_AURA = "KillAura";
    private static final String CHECK_TIMER = "Timer";
    private static final String CHECK_AUTO_CLICKER = "AutoClicker";
    private static final String[] CHECKS = {
            CHECK_SPEED, CHECK_FLY, CHECK_TELEPORT, CHECK_VELOCITY, CHECK_REACH,
            CHECK_KILL_AURA, CHECK_TIMER, CHECK_AUTO_CLICKER
    };

    /** Selected checks are the allowlist; all are on by default. */
    private final SelectSetting checksSetting = new SelectSetting("Checks", CHECKS).selectAll();
    /** Whether the local player's own movement and attacks are checked too. */
    private final BooleanSetting selfSetting = new BooleanSetting("Self", true);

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

    /** Position packets drained this tick, and the gap before they arrived. */
    private final Map<Integer, Integer> packetCounts = new HashMap<>();
    private final Map<Integer, Integer> packetGaps = new HashMap<>();
    private final Map<Integer, Integer> lastPacketTicks = new HashMap<>();

    /** Filled on the channel thread, read on the client thread. */
    private final Queue<Packet> inbound = new ConcurrentLinkedQueue<>();
    private volatile boolean listening;
    private World world;

    public HackerDetector() {
        super("HackerDetector", Category.EXPLOITS);
        settings.add(checksSetting);
        settings.add(selfSetting);
        MinecraftForge.EVENT_BUS.register(this);
        // After the modules that rewrite packets, so the checks see what the server sent.
        PacketBus.subscribe("HackerDetector", PacketBus.Direction.INBOUND, -100, event -> {
            if (!listening) return;
            Packet packet = event.packet();
            if (packet instanceof S12PacketEntityVelocity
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
                // the client's own Speed module. Attacks are checked in onAttack.
                if (selfSetting.getValue() && checksSetting.isSelected(CHECK_SPEED)) {
                    checkSpeed(player);
                }
                continue;
            }
            if (Friends.isFriend(player)) continue;

            if (checksSetting.isSelected(CHECK_SPEED)) checkSpeed(player);
            if (checksSetting.isSelected(CHECK_FLY)) checkFly(player, tick);
            if (checksSetting.isSelected(CHECK_TELEPORT)) checkTeleport(player, tick);
            if (checksSetting.isSelected(CHECK_VELOCITY)) checkVelocity(player, tick);
            if (checksSetting.isSelected(CHECK_TIMER)) checkTimer(player, tick);
            if (checksSetting.isSelected(CHECK_AUTO_CLICKER)) checkAutoClicker(player, tick);
            if (checksSetting.isSelected(CHECK_REACH)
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
        lastPacketTicks.keySet().retainAll(present);
        while (!selfAttackTicks.isEmpty()
                && tick - selfAttackTicks.peekFirst() >= ATTACK_WINDOW_TICKS) {
            selfAttackTicks.pollFirst();
        }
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
            if (packet instanceof S19PacketEntityStatus) {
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
        if (player.capabilities.isCreativeMode || player.capabilities.isFlying) return false;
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
        if (player.ticksExisted < 20 || player.capabilities.isCreativeMode) return;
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
        if (player.isInWater() || player.isInLava() || player.isOnLadder()) return false;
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
        if (player.ticksExisted < 20 || player.capabilities.isCreativeMode
                || player.capabilities.isFlying || player.isSpectator()
                || player.isDead || player.getHealth() <= 0.0F
                || player.onGround || player.isInWater() || player.isInLava()
                || player.isOnLadder() || player.isRiding() || player.hurtTime > 0) {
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
        double drift = Math.abs(player.posY - state.startY);
        state.startTick = tick;
        state.startY = player.posY;
        if (noSupport && drift < FLY_DRIFT) {
            report(player, "Fly", "hover");
        }
    }

    private boolean hasSupportBelow(EntityPlayer player) {
        AxisAlignedBB box = player.getEntityBoundingBox();
        AxisAlignedBB below = new AxisAlignedBB(box.minX + 0.1D, box.minY - FLY_SUPPORT_DEPTH,
                box.minZ + 0.1D, box.maxX - 0.1D, box.minY - 0.1D, box.maxZ - 0.1D);
        return !mc.theWorld.getCollidingBoundingBoxes(player, below).isEmpty();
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
     * Attributes hurt status packets to a nearby swinging player and runs the NCP reach
     * and attack-frequency checks. A pair is read once per hurt packet, so a hit that
     * stays in the hurt window for two ticks is not counted twice.
     */
    private void checkCombat(EntityPlayer player, int tick) {
        if (player.swingProgress <= 0.0F) return;
        List<EntityLivingBase> victims = freshVictims(player, tick);
        if (victims.isEmpty()) return;

        int id = player.getEntityId();
        boolean newAttack = false;
        for (EntityLivingBase victim : victims) {
            int victimId = victim.getEntityId();
            int hurtTick = hurtTicks.getOrDefault(victimId, -100);
            long pair = combatPair(id, victimId);
            Integer processed = lastCombatTicks.get(pair);
            if (processed != null && processed >= hurtTick) continue;
            lastCombatTicks.put(pair, hurtTick);
            newAttack = true;

            if (checksSetting.isSelected(CHECK_REACH)) {
                double distance = ncpReach(player, victim);
                if (distance > NCP_REACH + NCP_REACH_MARGIN) {
                    report(player, "Reach", String.format(Locale.ROOT, "%.2f", distance));
                }
            }
        }
        if (!newAttack || !checksSetting.isSelected(CHECK_KILL_AURA)) return;

        if (victims.size() > 1) {
            Integer lastMulti = multiAttackTicks.put(id, tick);
            if (lastMulti != null && tick - lastMulti <= ATTACK_WINDOW_TICKS) {
                report(player, "KillAura", victims.size() + " targets");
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
            report(player, "KillAura", attacks.size() + " hits/20t");
        }
    }

    /** A collision-free key for one attacker/victim pair. */
    private static long combatPair(int attacker, int victim) {
        return ((long) attacker << 32) ^ (victim & 0xFFFFFFFFL);
    }

    /** Every entity that was hurt recently and is inside the attacker's view cone. */
    private List<EntityLivingBase> freshVictims(EntityPlayer player, int tick) {
        List<EntityLivingBase> victims = new ArrayList<>();
        Vec3 look = lookVector(player.rotationYaw, player.rotationPitch);
        double cosLimit = Math.cos(Math.toRadians(REACH_ANGLE_DEGREES));
        double eyeY = player.posY + player.getEyeHeight();
        for (Entity entity : mc.theWorld.loadedEntityList) {
            if (!(entity instanceof EntityLivingBase) || entity == player) continue;
            EntityLivingBase living = (EntityLivingBase) entity;
            Integer hurtTick = hurtTicks.get(living.getEntityId());
            if (hurtTick == null || tick - hurtTick > HURT_WINDOW_TICKS) continue;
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
            // attacks with it up; LeftClicker and a real click keep it down.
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
            if (distance > SELF_REACH) {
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
        long now = System.currentTimeMillis();
        String key = name + ":" + check;
        Long last = lastReport.get(key);
        if (last != null && now - last < REPORT_INTERVAL_MS) return;
        lastReport.put(key, now);

        String who = player == mc.thePlayer ? "You" : name;
        String suffix = detail == null || detail.isEmpty() ? "" : " \u00a78(" + detail + ")";
        CommandManager.sendMessage("\u00a77[\u00a7fHackerDetector\u00a77] \u00a7c" + who
                + "\u00a77 failed \u00a7c" + check + "\u00a77 check" + suffix);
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
}
