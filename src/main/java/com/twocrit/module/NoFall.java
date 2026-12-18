package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.FallDistanceTracker;
import com.twocrit.util.MovementBurst;
import com.twocrit.util.MovementInputStack;
import com.twocrit.util.PacketBus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityBoat;
import net.minecraft.entity.item.EntityMinecart;
import net.minecraft.entity.passive.EntityHorse;
import net.minecraft.entity.passive.EntityPig;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * LiquidBounce 0.43.0 NoFall, using the 1.8.9 movement packet.
 *
 * <p>1.8.9 applies fall damage before it clears fall distance on a packet that reports ground.
 * A ground spoof must therefore arrive while the server still holds less than three blocks of
 * fall, and it must carry the current position: the server ignores that packet's downward move.
 * The spoof decision is taken at the end of the player tick, after movement and before vanilla
 * builds its movement packet, and starts two blocks into a fall. SpoofGround and the anticheat
 * modes rewrite the ground flag on the movement packet vanilla already sends. Packet and
 * Watchdog Packet send a ground position packet before the vanilla packet, so the vanilla
 * packet has no distance left to add. Packet Jump sends that ground packet and a small upward
 * position packet before landing. NoGround keeps the flag false. Watchdog and BlocksMC also
 * alter the landing packet. MLG and Mount try to place water or mount a rideable entity.</p>
 *
 * <p>Fall distance is read from {@link FallDistanceTracker} rather than Entity.fallDistance:
 * 1.8.9 has no safe-fall-distance attribute, and the entity field is reset by other modules
 * and by the module's own landing spoof. The tracker also supplies the 1.8.9 equivalent of
 * that attribute for the Smart threshold; ground spoofs cap the trigger below three blocks.
 * SpoofLanding does not work on 1.8 servers and is disabled with LB's notice; the Grim 1.9
 * mode and the elytra/mace Not conditions do not exist on 1.8.9 and are omitted.</p>
 */
public class NoFall extends Module {

    // 0.43.0 order, with the 1.9+ Grim mode omitted.
    public static final String SPOOF_GROUND = "Spoof Ground";
    public static final String SPOOF_LANDING = "Spoof Landing";
    public static final String NO_GROUND = "No Ground";
    public static final String PACKET = "Packet";
    public static final String PACKET_JUMP = "Packet Jump";
    public static final String MLG = "MLG";
    public static final String MOUNT = "Mount";
    public static final String OLD_VULCAN = "Old Vulcan";
    public static final String VULCAN = "Vulcan";
    /** Verus' old ground spoof. New Verus prediction checks reject it. */
    public static final String OLD_VERUS = "OldVerus";
    public static final String FORCE_JUMP = "Force Jump";
    public static final String CANCEL = "Cancel";
    public static final String BLINK = "Blink";
    public static final String WATCHDOG_PACKET = "Watchdog Packet";
    public static final String WATCHDOG = "Watchdog";
    public static final String BLOCKS_MC = "BlocksMC";
    public static final String FALL_DISTANCE_SMART = "Smart";
    public static final String FALL_DISTANCE_CONSTANT = "Constant";
    /** 1.8.9 damages a fall above three blocks; spoof ground at two to leave a margin. */
    private static final double SPOOF_GROUND_LIMIT = 2.0D;

    private final ModeSetting modeSetting = new ModeSetting("Mode", new String[]{
            SPOOF_GROUND, SPOOF_LANDING, NO_GROUND, PACKET, PACKET_JUMP, MLG, MOUNT,
            OLD_VULCAN, VULCAN, OLD_VERUS, FORCE_JUMP, CANCEL, BLINK, WATCHDOG_PACKET,
            WATCHDOG, BLOCKS_MC
    }, 0);
    private final ModeSetting fallDistanceModeSetting = new ModeSetting("Fall Distance Mode",
            "FallDistanceMode", new String[]{FALL_DISTANCE_SMART, FALL_DISTANCE_CONSTANT}, 0);
    private final SliderSetting fallDistanceSetting = new SliderSetting("Fall Distance",
            "FallDistance", 2.0D, 0.0D, 2.0D, 0.5D);
    private final BooleanSetting resetFallDistanceSetting =
            new BooleanSetting("Reset Fall Distance", "ResetFallDistance", true);
    private final SliderSetting mlgMinFallDistanceSetting =
            new SliderSetting("MLG Min Fall Distance", "MLG.MinFallDistance", 5.0D, 2.0D, 50.0D, 0.5D);
    private final SliderSetting mountMinFallDistanceSetting =
            new SliderSetting("Mount Min Fall Distance", "Mount.MinFallDistance", 5.0D, 2.0D, 50.0D, 0.5D);
    private final SliderSetting mountSearchRangeSetting =
            new SliderSetting("Mount Search Range", "Mount.SearchRange", 4.5D, 1.0D, 8.0D, 0.5D);

    private final Minecraft mc = Minecraft.getMinecraft();

    /** Client-thread state; the outbound listener only reads the volatile fields. */
    private volatile boolean active;
    private volatile String activeMode = SPOOF_GROUND;
    private volatile boolean spoofGroundNow;
    private volatile double watchdogY;
    private volatile double snapX;
    private volatile double snapZ;
    private boolean oldVulcanNow;
    private boolean vulcanNow;
    private boolean oldVerusNow;

    private final AtomicBoolean watchdogJump = new AtomicBoolean();
    private final AtomicBoolean blocksMcClip = new AtomicBoolean();

    public NoFall() {
        super("NoFall", Category.PLAYER);
        settings.add(modeSetting);
        settings.add(fallDistanceModeSetting);
        settings.add(fallDistanceSetting);
        settings.add(resetFallDistanceSetting);
        settings.add(mlgMinFallDistanceSetting);
        settings.add(mountMinFallDistanceSetting);
        settings.add(mountSearchRangeSetting);
        MinecraftForge.EVENT_BUS.register(this);
        PacketBus.subscribe("NoFall", PacketBus.Direction.OUTBOUND, 40, this::onOutbound);
    }

    private String mode() {
        String mode = modeSetting.getValue();
        return mode == null ? SPOOF_GROUND : mode;
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == fallDistanceSetting) {
            return FALL_DISTANCE_CONSTANT.equals(fallDistanceModeSetting.getValue());
        }
        if (setting == mlgMinFallDistanceSetting) return MLG.equals(mode());
        if (setting == mountMinFallDistanceSetting || setting == mountSearchRangeSetting) {
            return MOUNT.equals(mode());
        }
        return true;
    }

    @Override
    public String getTag() {
        return mode();
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null) return;

        activeMode = mode();
        String mode = activeMode;
        if (SPOOF_LANDING.equals(mode)) {
            disableUnsupported(player, "SpoofLanding does not work on 1.8 servers");
            return;
        }

        updateSharedState(player);

        if (NO_GROUND.equals(mode) || PACKET.equals(mode)
                || WATCHDOG_PACKET.equals(mode) || PACKET_JUMP.equals(mode)) {
            // These modes send or rewrite their ground packet at the end of the player tick.
            return;
        }
        if (WATCHDOG.equals(mode)) {
            if (FallDistanceTracker.getDistance() >= 3.3D) watchdogJump.set(true);
            return;
        }
        if (BLOCKS_MC.equals(mode)) {
            if (player.motionY < -0.7D) blocksMcClip.set(true);
            return;
        }
        if (OLD_VULCAN.equals(mode) || VULCAN.equals(mode) || OLD_VERUS.equals(mode)
                || CANCEL.equals(mode) || BLINK.equals(mode)) {
            return;
        }
        if (FORCE_JUMP.equals(mode)) {
            forceJump(player);
            return;
        }
        if (MLG.equals(mode)) {
            mlg(player);
            return;
        }
        if (MOUNT.equals(mode)) {
            mount(player);
            return;
        }

    }

    /**
     * Runs after movement and after FallDistanceTracker has counted this tick's fall, but before
     * EntityPlayerSP builds the movement packet. The ground spoof therefore covers the current
     * tick's drop and arrives while the server still holds less than three blocks of fall.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onPlayerTickEnd(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !isEnabled()) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null || event.player != player) return;

        String mode = mode();
        activeMode = mode;
        if (SPOOF_LANDING.equals(mode)) return;

        boolean spoof = shouldSpoofGround(player);
        spoofGroundNow = spoof;
        if (PACKET.equals(mode) || WATCHDOG_PACKET.equals(mode)) {
            if (!spoof) return;
            sendPosition(player.posX, player.getEntityBoundingBox().minY, player.posZ, true);
            if (WATCHDOG_PACKET.equals(mode) || resetFallDistanceSetting.getValue()) {
                resetFallDistance(player);
            }
            return;
        }
        if (PACKET_JUMP.equals(mode)) {
            if (!spoof) return;
            double y = player.getEntityBoundingBox().minY;
            sendPosition(player.posX, y, player.posZ, true);
            sendPosition(player.posX, y + 1.0E-9D, player.posZ, false);
            if (resetFallDistanceSetting.getValue()) resetFallDistance(player);
            return;
        }
        if (resetFallDistanceSetting.getValue() && !player.onGround
                && ((SPOOF_GROUND.equals(mode) && spoof)
                || (OLD_VULCAN.equals(mode) && oldVulcanNow)
                || (OLD_VERUS.equals(mode) && oldVerusNow))) {
            resetFallDistance(player);
        }
    }

    /**
     * Captures everything the packet handler needs on the client thread. The handler then only
     * changes packet fields, so it never races the tick by writing motion, fall distance or
     * movement input from Netty's event loop.
     */
    private void updateSharedState(EntityPlayerSP player) {
        String mode = mode();
        double distance = FallDistanceTracker.getDistance();
        oldVulcanNow = distance > 7.0D;
        vulcanNow = distance >= 2.5D && distance <= 50.0D;
        oldVerusNow = distance > 3.35D;
        watchdogY = player.posY + 0.09D;
        snapX = player.posX;
        snapZ = player.posZ;

        if (OLD_VULCAN.equals(mode) && oldVulcanNow && !player.onGround) {
            player.motionY = 0.0D;
        }
        if (OLD_VERUS.equals(mode) && oldVerusNow && !player.onGround) {
            player.motionY = 0.0D;
        }
        if (VULCAN.equals(mode) && vulcanNow && !player.onGround) {
            // The packet handler only spoofs the ground flag. The steep motion and sneak that
            // mode relies on are applied here, on the client thread, before the next move.
            player.motionY = -99.887575D;
            if (player.movementInput != null) player.movementInput.sneak = true;
            MovementInputStack.forceSneak(true);
        }
    }

    /** LB's Smart threshold reads the 1.9+ attribute; this is its 1.8.9 equivalent. */
    private double fallDistanceThreshold(EntityPlayerSP player) {
        if (FALL_DISTANCE_CONSTANT.equals(fallDistanceModeSetting.getValue())) {
            return fallDistanceSetting.getValue();
        }
        return FallDistanceTracker.getSafeFallDistance(player);
    }

    /** A ground spoof must leave a margin below the three-block damage line. */
    private double spoofGroundTrigger(EntityPlayerSP player) {
        return Math.min(SPOOF_GROUND_LIMIT, fallDistanceThreshold(player));
    }

    /** True when a ground spoof is safe and needed for the server's current fall distance. */
    private boolean shouldSpoofGround(EntityPlayerSP player) {
        if (player == null || player.isDead || player.getHealth() <= 0.0F) return false;
        if (player.isSpectator()) return false;
        if (player.capabilities.isFlying || player.capabilities.disableDamage) return false;
        if (player.onGround || player.isRiding()) return false;
        if (player.isInWater() || player.isInLava() || player.isOnLadder()) return false;
        return FallDistanceTracker.getDistance() >= spoofGroundTrigger(player);
    }

    /** Resets the tracked fall together with the entity field when a spoof covers it. */
    private void resetFallDistance(EntityPlayerSP player) {
        player.fallDistance = 0.0F;
        FallDistanceTracker.reset();
    }

    private void sendPosition(double x, double y, double z, boolean ground) {
        if (mc.getNetHandler() == null) return;
        mc.getNetHandler().addToSendQueue(
                new C03PacketPlayer.C04PacketPlayerPosition(x, y, z, ground));
    }

    private void mlg(EntityPlayerSP player) {
        // Vanilla never starts a use while an item is already in use; doing it here would
        // restart that item's timer and keep the server in its slowed-by-using-item state.
        if (player.isUsingItem()) return;
        if (FallDistanceTracker.getDistance() <= mlgMinFallDistanceSetting.getValue()) return;
        Vec3 eyes = player.getPositionEyes(1.0F);
        MovingObjectPosition hit = mc.theWorld.rayTraceBlocks(eyes,
                eyes.addVector(0.0D, -5.0D, 0.0D), true, true, false);
        if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) return;

        int bucket = findHotbar(Items.water_bucket);
        if (bucket < 0) return;

        player.inventory.currentItem = bucket;
        if (mc.getNetHandler() != null) {
            mc.getNetHandler().addToSendQueue(
                    new net.minecraft.network.play.client.C09PacketHeldItemChange(bucket));
        }
        mc.playerController.sendUseItem(player, mc.theWorld,
                player.inventory.getCurrentItem());
        resetFallDistance(player);
    }

    private void forceJump(EntityPlayerSP player) {
        if (player.onGround || FallDistanceTracker.getDistance()
                <= fallDistanceThreshold(player)) {
            return;
        }

        AxisAlignedBB below = player.getEntityBoundingBox().offset(0.0D, -1.0D, 0.0D);
        if (mc.theWorld.getCollidingBoundingBoxes(player, below).isEmpty()) return;

        player.motionY = 0.42D;
        resetFallDistance(player);
    }

    private void mount(EntityPlayerSP player) {
        if (player.ridingEntity != null) return;
        // The interact below is paired with a swing. While an item is in use that swing is
        // Grim's MultiActionsE, so wait until the use finishes instead.
        if (player.isUsingItem()) return;
        if (FallDistanceTracker.getDistance() <= mountMinFallDistanceSetting.getValue()
                || player.motionY >= 0.0D || player.onGround) {
            return;
        }

        double range = mountSearchRangeSetting.getValue();
        List<Entity> entities = mc.theWorld.loadedEntityList;
        Entity best = null;
        double bestDistance = range * range;
        for (Entity entity : entities) {
            if (entity == player || entity.riddenByEntity != null) continue;
            if (!(entity instanceof EntityBoat) && !(entity instanceof EntityMinecart)
                    && !(entity instanceof EntityHorse) && !(entity instanceof EntityPig)) {
                continue;
            }
            double distance = player.getDistanceSqToEntity(entity);
            if (distance <= bestDistance) {
                bestDistance = distance;
                best = entity;
            }
        }
        if (best != null && mc.getNetHandler() != null) {
            player.swingItem();
            mc.getNetHandler().addToSendQueue(new net.minecraft.network.play.client.C02PacketUseEntity(
                    best, net.minecraft.network.play.client.C02PacketUseEntity.Action.INTERACT));
        }
    }

    private int findHotbar(net.minecraft.item.Item item) {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = mc.thePlayer.inventory.getStackInSlot(i);
            if (stack != null && stack.getItem() == item) return i;
        }
        return -1;
    }

    private void disableUnsupported(EntityPlayerSP player, String reason) {
        if (player != null) {
            player.addChatMessage(new ChatComponentText("[NoFall] " + reason + "; module disabled."));
        }
        setEnabled(false);
    }

    @Override
    public void onEnable() {
        watchdogJump.set(false);
        blocksMcClip.set(false);
        active = true;
        activeMode = mode();
        if (mc.thePlayer != null && SPOOF_LANDING.equals(mode())) {
            disableUnsupported(mc.thePlayer, "SpoofLanding does not work on 1.8 servers");
        }
    }

    @Override
    public void onDisable() {
        active = false;
        spoofGroundNow = false;
        watchdogJump.set(false);
        blocksMcClip.set(false);
    }

    /** Bus listener: rewrites the movement packet the way each 0.43.0 mode shapes it. */
    private void onOutbound(PacketBus.Event event) {
        if (!active || MovementBurst.isActive()) return;
        if (!(event.packet() instanceof C03PacketPlayer)) return;
        event.replace(rewrite((C03PacketPlayer) event.packet()));
    }

    private C03PacketPlayer rewrite(C03PacketPlayer packet) {
        String mode = activeMode;

        if (NO_GROUND.equals(mode)) {
            return withOnGround(packet, false);
        }
        if (PACKET.equals(mode) || WATCHDOG_PACKET.equals(mode)
                || PACKET_JUMP.equals(mode)) {
            // These modes send their own ground packet before vanilla's packet; neither packet
            // needs a rewrite here, and the upward Packet Jump packet must stay off the ground.
            return packet;
        }
        if (WATCHDOG.equals(mode)) {
            if (packet.isOnGround() && watchdogJump.compareAndSet(true, false)) {
                return withGroundAndY(packet, watchdogY, false);
            }
            return spoofGround(packet);
        }
        if (BLOCKS_MC.equals(mode)) {
            if (packet.isOnGround() && blocksMcClip.compareAndSet(true, false)) {
                return withGroundAndY(packet, packet.getPositionY() - 0.1D, true);
            }
            return spoofGround(packet);
        }
        if (SPOOF_GROUND.equals(mode)
                || OLD_VULCAN.equals(mode) || VULCAN.equals(mode)
                || OLD_VERUS.equals(mode) || FORCE_JUMP.equals(mode)
                || CANCEL.equals(mode) || BLINK.equals(mode)
                || MLG.equals(mode) || MOUNT.equals(mode)) {
            return spoofGround(packet);
        }
        return packet;
    }

    private C03PacketPlayer spoofGround(C03PacketPlayer packet) {
        if (!packet.isOnGround() && spoofGroundNow) {
            return withOnGround(packet, true);
        }
        return packet;
    }

    private C03PacketPlayer withOnGround(C03PacketPlayer packet, boolean onGround) {
        if (packet instanceof C03PacketPlayer.C06PacketPlayerPosLook) {
            return new C03PacketPlayer.C06PacketPlayerPosLook(
                    packet.getPositionX(), packet.getPositionY(), packet.getPositionZ(),
                    packet.getYaw(), packet.getPitch(), onGround);
        }
        if (packet instanceof C03PacketPlayer.C04PacketPlayerPosition) {
            return new C03PacketPlayer.C04PacketPlayerPosition(
                    packet.getPositionX(), packet.getPositionY(), packet.getPositionZ(), onGround);
        }
        if (packet instanceof C03PacketPlayer.C05PacketPlayerLook) {
            return new C03PacketPlayer.C05PacketPlayerLook(
                    packet.getYaw(), packet.getPitch(), onGround);
        }
        return new C03PacketPlayer(onGround);
    }

    private C03PacketPlayer withGroundAndY(C03PacketPlayer packet, double y, boolean onGround) {
        if (packet instanceof C03PacketPlayer.C06PacketPlayerPosLook) {
            return new C03PacketPlayer.C06PacketPlayerPosLook(
                    packet.getPositionX(), y, packet.getPositionZ(),
                    packet.getYaw(), packet.getPitch(), onGround);
        }
        if (packet instanceof C03PacketPlayer.C04PacketPlayerPosition) {
            return new C03PacketPlayer.C04PacketPlayerPosition(
                    packet.getPositionX(), y, packet.getPositionZ(), onGround);
        }
        // Look-only and bare packets carry no position; the Y change needs one, so it goes out
        // with the position the client had when the packet was shaped.
        return new C03PacketPlayer.C04PacketPlayerPosition(snapX, y, snapZ, onGround);
    }
}
