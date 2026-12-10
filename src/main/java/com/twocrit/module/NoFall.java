package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.FallDistanceTracker;
import com.twocrit.util.MovementBurst;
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
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * LiquidBounce 0.43.0 NoFall, using the 1.8.9 movement packet.
 *
 * <p>The server accumulates fall distance from C03 movement packets and clears it when any of
 * them reports ground. Every mode therefore shapes that packet differently. SpoofGround and the
 * anticheat modes rewrite the flag on the movement packet vanilla already sends. Packet sends a
 * separate status packet. PacketJump sends a position packet just before landing. NoGround and
 * Watchdog alter the flag on a landing packet. MLG and Mount try to place water or mount a
 * rideable entity.</p>
 *
 * <p>Fall distance is read from {@link FallDistanceTracker} rather than Entity.fallDistance:
 * 1.8.9 has no safe-fall-distance attribute, and the entity field is reset by other modules
 * and by the module's own landing spoof. The tracker also supplies the 1.8.9 equivalent of
 * that attribute for the Smart threshold. SpoofLanding does not work on 1.8 servers and is
 * disabled with LB's notice; the Grim 1.9 mode and the elytra/mace Not conditions do not
 * exist on 1.8.9 and are omitted.</p>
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
    public static final String VERUS = "Verus";
    public static final String FORCE_JUMP = "Force Jump";
    public static final String CANCEL = "Cancel";
    public static final String BLINK = "Blink";
    public static final String WATCHDOG_PACKET = "Watchdog Packet";
    public static final String WATCHDOG = "Watchdog";
    public static final String BLOCKS_MC = "BlocksMC";
    public static final String FALL_DISTANCE_SMART = "Smart";
    public static final String FALL_DISTANCE_CONSTANT = "Constant";

    private final ModeSetting modeSetting = new ModeSetting("Mode", new String[]{
            SPOOF_GROUND, SPOOF_LANDING, NO_GROUND, PACKET, PACKET_JUMP, MLG, MOUNT,
            OLD_VULCAN, VULCAN, VERUS, FORCE_JUMP, CANCEL, BLINK, WATCHDOG_PACKET,
            WATCHDOG, BLOCKS_MC
    }, 0);
    private final ModeSetting fallDistanceModeSetting = new ModeSetting("Fall Distance Mode",
            "FallDistanceMode", new String[]{FALL_DISTANCE_SMART, FALL_DISTANCE_CONSTANT}, 0);
    private final SliderSetting fallDistanceSetting = new SliderSetting("Fall Distance",
            "FallDistance", 3.0D, 0.0D, 10.0D, 0.5D);
    private final BooleanSetting resetFallDistanceSetting =
            new BooleanSetting("Reset Fall Distance", "ResetFallDistance", true);
    private final SliderSetting mlgMinFallDistanceSetting =
            new SliderSetting("MLG Min Fall Distance", "MLG.MinFallDistance", 5.0D, 2.0D, 50.0D, 0.5D);
    private final SliderSetting mountMinFallDistanceSetting =
            new SliderSetting("Mount Min Fall Distance", "Mount.MinFallDistance", 5.0D, 2.0D, 50.0D, 0.5D);
    private final SliderSetting mountSearchRangeSetting =
            new SliderSetting("Mount Search Range", "Mount.SearchRange", 4.5D, 1.0D, 8.0D, 0.5D);

    private final Minecraft mc = Minecraft.getMinecraft();

    /** Client-thread snapshots; the outbound listener only reads these. */
    private volatile boolean spoofGroundNow;
    private volatile boolean oldVulcanNow;
    private volatile boolean vulcanNow;
    private volatile boolean verusNow;
    private volatile double watchdogY;
    private volatile double snapX;
    private volatile double snapZ;

    private final AtomicBoolean packetJumpFalling = new AtomicBoolean();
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

        String mode = mode();
        if (SPOOF_LANDING.equals(mode)) {
            disableUnsupported(player, "SpoofLanding does not work on 1.8 servers");
            return;
        }

        updateSharedState(player);

        if (NO_GROUND.equals(mode)) {
            return;
        }
        if (PACKET.equals(mode)) {
            if (shouldSpoof(player)) {
                sendGround();
                if (resetFallDistanceSetting.getValue()) resetFallDistance(player);
            }
            return;
        }
        if (WATCHDOG_PACKET.equals(mode)) {
            if (FallDistanceTracker.getDistance() - player.motionY >= 3.3D) {
                sendGround();
                resetFallDistance(player);
            }
            return;
        }
        if (PACKET_JUMP.equals(mode)) {
            packetJumpFalling.set(FallDistanceTracker.getDistance()
                    > fallDistanceThreshold(player));
            if (packetJumpFalling.get() && !player.onGround) {
                // LB's default Landing timing waits for the landing packet; the extra
                // falling packet here is the Falling form and must not clear the flag.
                sendPosition(player.posX, player.posY + 1.0E-9D, player.posZ, false);
            }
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
        if (OLD_VULCAN.equals(mode) || VULCAN.equals(mode) || VERUS.equals(mode)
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
     * Captures everything the packet handler needs on the client thread. The handler then only
     * changes packet fields, so it never races the tick by writing motion, fall distance or
     * movement input from Netty's event loop.
     */
    private void updateSharedState(EntityPlayerSP player) {
        String mode = mode();
        spoofGroundNow = shouldSpoof(player);
        double distance = FallDistanceTracker.getDistance();
        oldVulcanNow = distance > 7.0D;
        vulcanNow = distance >= 2.5D && distance <= 50.0D;
        verusNow = distance > 3.35D;
        watchdogY = player.posY + 0.09D;
        snapX = player.posX;
        snapZ = player.posZ;

        if (resetFallDistanceSetting.getValue() && !player.onGround
                && ((SPOOF_GROUND.equals(mode) && spoofGroundNow)
                || (OLD_VULCAN.equals(mode) && oldVulcanNow)
                || (VERUS.equals(mode) && verusNow))) {
            resetFallDistance(player);
        }

        if (OLD_VULCAN.equals(mode) && oldVulcanNow && !player.onGround) {
            player.motionY = 0.0D;
        }
        if (VERUS.equals(mode) && verusNow && !player.onGround) {
            player.motionY = 0.0D;
        }
        if (VULCAN.equals(mode) && vulcanNow && !player.onGround) {
            // The packet handler only spoofs the ground flag. The steep motion and sneak that
            // mode relies on are applied here, on the client thread, before the next move.
            player.motionY = -99.887575D;
            if (player.movementInput != null) player.movementInput.sneak = true;
        }
    }

    /** LB's Smart threshold reads the 1.9+ attribute; this is its 1.8.9 equivalent. */
    private double fallDistanceThreshold(EntityPlayerSP player) {
        if (FALL_DISTANCE_CONSTANT.equals(fallDistanceModeSetting.getValue())) {
            return fallDistanceSetting.getValue();
        }
        return FallDistanceTracker.getSafeFallDistance(player);
    }

    /** True where the server is already charging fall damage. */
    private boolean shouldSpoof(EntityPlayerSP player) {
        if (player.isDead || player.getHealth() <= 0.0F) return false;
        if (player.capabilities.isFlying || player.capabilities.disableDamage) return false;
        if (player.onGround || player.isRiding()) return false;
        if (player.isInWater() || player.isInLava() || player.isOnLadder()) return false;
        return FallDistanceTracker.getDistance() >= fallDistanceThreshold(player);
    }

    /** Resets the tracked fall together with the entity field when a spoof covers it. */
    private void resetFallDistance(EntityPlayerSP player) {
        player.fallDistance = 0.0F;
        FallDistanceTracker.reset();
    }

    private void sendGround() {
        if (mc.getNetHandler() == null) return;
        mc.getNetHandler().addToSendQueue(new C03PacketPlayer(true));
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
        packetJumpFalling.set(false);
        watchdogJump.set(false);
        blocksMcClip.set(false);
        if (mc.thePlayer != null && SPOOF_LANDING.equals(mode())) {
            disableUnsupported(mc.thePlayer, "SpoofLanding does not work on 1.8 servers");
        }
    }

    @Override
    public void onDisable() {
        packetJumpFalling.set(false);
        watchdogJump.set(false);
        blocksMcClip.set(false);
    }

    /** Bus listener: rewrites the movement packet the way each 0.43.0 mode shapes it. */
    private void onOutbound(PacketBus.Event event) {
        if (MovementBurst.isActive() || !isEnabled()) return;
        if (!(event.packet() instanceof C03PacketPlayer)) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return;
        event.replace(rewrite(player, (C03PacketPlayer) event.packet()));
    }

    private C03PacketPlayer rewrite(EntityPlayerSP player, C03PacketPlayer packet) {
        String mode = mode();

        if (NO_GROUND.equals(mode)) {
            return withOnGround(packet, false);
        }
        if (SPOOF_GROUND.equals(mode)) {
            if (!packet.isOnGround() && spoofGroundNow) {
                return withOnGround(packet, true);
            }
            return packet;
        }
        if (PACKET_JUMP.equals(mode)) {
            if (packet.isOnGround() && packetJumpFalling.compareAndSet(true, false)) {
                sendPosition(player.lastTickPosX, player.lastTickPosY + 1.0E-9D,
                        player.lastTickPosZ, false);
            }
            return packet;
        }
        if (OLD_VULCAN.equals(mode)) {
            if (oldVulcanNow && !packet.isOnGround()) {
                return withOnGround(packet, true);
            }
            return packet;
        }
        if (VULCAN.equals(mode)) {
            if (vulcanNow && !packet.isOnGround()) {
                return withOnGround(packet, true);
            }
            return packet;
        }
        if (VERUS.equals(mode)) {
            if (verusNow && !packet.isOnGround()) {
                return withOnGround(packet, true);
            }
            return packet;
        }
        if (WATCHDOG.equals(mode)) {
            if (packet.isOnGround() && watchdogJump.compareAndSet(true, false)) {
                return withGroundAndY(packet, watchdogY, false);
            }
            return packet;
        }
        if (BLOCKS_MC.equals(mode)) {
            if (packet.isOnGround() && blocksMcClip.compareAndSet(true, false)) {
                return withGroundAndY(packet, packet.getPositionY() - 0.1D, true);
            }
            return packet;
        }
        if (CANCEL.equals(mode) || BLINK.equals(mode)
                || MLG.equals(mode) || MOUNT.equals(mode)) {
            if (!packet.isOnGround() && spoofGroundNow) {
                return withOnGround(packet, true);
            }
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
