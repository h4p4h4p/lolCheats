package com.potassium.module;

import com.potassium.settings.BooleanSetting;
import com.potassium.settings.ModeSetting;
import com.potassium.settings.Setting;
import com.potassium.settings.SliderSetting;
import com.potassium.util.MovementBurst;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityBoat;
import net.minecraft.entity.item.EntityMinecart;
import net.minecraft.entity.passive.EntityHorse;
import net.minecraft.entity.passive.EntityPig;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.network.NetworkManager;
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

/**
 * LiquidBounce 0.43.0 NoFall, using the 1.8.9 movement packet.
 *
 * <p>The server accumulates fall distance from C03 movement packets and clears it when any of
 * them reports ground. Every mode therefore shapes that packet differently. SpoofGround and the
 * anticheat modes rewrite the flag on the movement packet vanilla already sends. Packet and
 * Spartan send a separate status packet. PacketJump sends a position packet just before landing.
 * NoGround and Hypixel alter the flag on a landing packet. MLG, Rettungsplatform and Mount try
 * to place water, use the server's rescue item or mount a rideable entity.</p>
 *
 * <p>SpoofLanding needs the 1.9+ safe-fall-distance attribute and is disabled with LB's notice.
 * The Grim 1.9 mode and the elytra/mace Not conditions do not exist on 1.8.9 and are omitted.</p>
 */
public class NoFall extends Module {

    private static final String HANDLER_NAME = "potassium_nofall";

    // 0.43.0 order, with the 1.9+ Grim mode omitted.
    public static final String SPOOF_GROUND = "SpoofGround";
    public static final String SPOOF_LANDING = "SpoofLanding";
    public static final String NO_GROUND = "NoGround";
    public static final String PACKET = "Packet";
    public static final String PACKET_JUMP = "PacketJump";
    public static final String MLG = "MLG";
    public static final String MOUNT = "Mount";
    public static final String RETTUNGSPLATFORM = "Rettungsplatform";
    public static final String SPARTAN = "Spartan-Phase524";
    public static final String VULCAN_277 = "Vulcan-2.7.7";
    public static final String VULCAN_288 = "Vulcan-2.8.8";
    public static final String VERUS = "Verus-b3896";
    public static final String FORCE_JUMP = "ForceJump";
    public static final String CANCEL = "Cancel";
    public static final String BLINK = "Blink";
    public static final String HYPIXEL_PACKET = "HypixelPacket";
    public static final String HYPIXEL = "Hypixel";
    public static final String BLOCKS_MC = "BlocksMC";

    private final ModeSetting modeSetting = new ModeSetting("Mode", new String[]{
            SPOOF_GROUND, SPOOF_LANDING, NO_GROUND, PACKET, PACKET_JUMP, MLG, MOUNT,
            RETTUNGSPLATFORM, SPARTAN, VULCAN_277, VULCAN_288, VERUS, FORCE_JUMP, CANCEL,
            BLINK, HYPIXEL_PACKET, HYPIXEL, BLOCKS_MC
    }, 0);
    private final SliderSetting fallDistanceSetting = new SliderSetting("FallDistance",
            3.0D, 0.0D, 10.0D, 0.5D);
    private final BooleanSetting resetFallDistanceSetting =
            new BooleanSetting("ResetFallDistance", "ResetFallDistance", true);
    private final SliderSetting mlgMinFallDistanceSetting =
            new SliderSetting("MLG MinFallDistance", "MLG.MinFallDistance", 5.0D, 2.0D, 50.0D, 0.5D);
    private final SliderSetting mountMinFallDistanceSetting =
            new SliderSetting("Mount MinFallDistance", "Mount.MinFallDistance", 5.0D, 2.0D, 50.0D, 0.5D);
    private final SliderSetting mountSearchRangeSetting =
            new SliderSetting("Mount SearchRange", "Mount.SearchRange", 4.5D, 1.0D, 8.0D, 0.5D);

    private final Minecraft mc = Minecraft.getMinecraft();

    private Channel boundChannel;
    private GroundHandler handler;

    private boolean packetJumpFalling;
    private boolean hypixelJump;
    private boolean blocksMcClip;

    public NoFall() {
        super("NoFall", Category.PLAYER);
        settings.add(modeSetting);
        settings.add(fallDistanceSetting);
        settings.add(resetFallDistanceSetting);
        settings.add(mlgMinFallDistanceSetting);
        settings.add(mountMinFallDistanceSetting);
        settings.add(mountSearchRangeSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    private String mode() {
        String mode = modeSetting.getValue();
        return mode == null ? SPOOF_GROUND : mode;
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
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
        if (player == null || mc.theWorld == null) {
            detachHandler();
            return;
        }

        String mode = mode();
        if (SPOOF_LANDING.equals(mode)) {
            disableUnsupported(player, "SpoofLanding requires the 1.9+ fall distance attribute");
            return;
        }

        if (NO_GROUND.equals(mode)) {
            armChannel();
            return;
        }
        if (PACKET.equals(mode)) {
            if (shouldSpoof(player)) {
                sendGround();
                if (resetFallDistanceSetting.getValue()) player.fallDistance = 0.0F;
            }
            return;
        }
        if (SPARTAN.equals(mode)) {
            if (player.fallDistance > 2.0F) sendGround();
            return;
        }
        if (HYPIXEL_PACKET.equals(mode)) {
            if (player.fallDistance - player.motionY >= 3.3D) {
                sendGround();
                player.fallDistance = 0.0F;
            }
            return;
        }
        if (PACKET_JUMP.equals(mode)) {
            packetJumpFalling = player.fallDistance > fallDistanceSetting.getValue();
            if (packetJumpFalling && !player.onGround) {
                // LB's default Landing timing waits for the landing packet; the extra
                // falling packet here is the Falling form and must not clear the flag.
                sendPosition(player.posX, player.posY + 1.0E-9D, player.posZ, false);
            }
            armChannel();
            return;
        }
        if (HYPIXEL.equals(mode)) {
            if (player.fallDistance >= 3.3D) hypixelJump = true;
            armChannel();
            return;
        }
        if (BLOCKS_MC.equals(mode)) {
            if (player.motionY < -0.7D) blocksMcClip = true;
            armChannel();
            return;
        }
        if (VULCAN_277.equals(mode) || VULCAN_288.equals(mode) || VERUS.equals(mode)
                || CANCEL.equals(mode) || BLINK.equals(mode)) {
            armChannel();
            return;
        }
        if (FORCE_JUMP.equals(mode)) {
            forceJump(player);
            armChannel();
            return;
        }
        if (MLG.equals(mode)) {
            mlg(player);
            armChannel();
            return;
        }
        if (RETTUNGSPLATFORM.equals(mode)) {
            placePlatform(player);
            armChannel();
            return;
        }
        if (MOUNT.equals(mode)) {
            mount(player);
            armChannel();
            return;
        }

        armChannel();
    }

    /** True where the server is already charging fall damage. */
    private boolean shouldSpoof(EntityPlayerSP player) {
        if (player.isDead || player.getHealth() <= 0.0F) return false;
        if (player.capabilities.isFlying || player.capabilities.disableDamage) return false;
        if (player.onGround || player.isRiding()) return false;
        if (player.isInWater() || player.isInLava() || player.isOnLadder()) return false;
        return player.fallDistance >= fallDistanceSetting.getValue();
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
        if (player.fallDistance <= mlgMinFallDistanceSetting.getValue()) return;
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
        player.fallDistance = 0.0F;
    }

    /**
     * GommeHD's rescue platform is used with a blaze rod or magma cream, the same items LB
     * searches for. Sending the use on the block under the player is all the client can do;
     * the server's custom item decides what appears.
     */
    private void placePlatform(EntityPlayerSP player) {
        if (player.fallDistance <= 2.0F) return;

        int item = findHotbar(Items.blaze_rod);
        if (item < 0) item = findHotbar(Items.magma_cream);
        if (item < 0) return;

        Vec3 eyes = player.getPositionEyes(1.0F);
        MovingObjectPosition hit = mc.theWorld.rayTraceBlocks(eyes,
                eyes.addVector(0.0D, -4.5D, 0.0D), false, true, false);
        if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) return;

        player.inventory.currentItem = item;
        mc.playerController.onPlayerRightClick(player, mc.theWorld,
                player.inventory.getCurrentItem(), hit.getBlockPos(), hit.sideHit, hit.hitVec);
    }

    private void forceJump(EntityPlayerSP player) {
        if (player.onGround || player.fallDistance <= fallDistanceSetting.getValue()) return;

        AxisAlignedBB below = player.getEntityBoundingBox().offset(0.0D, -1.0D, 0.0D);
        if (mc.theWorld.getCollidingBoundingBoxes(player, below).isEmpty()) return;

        player.motionY = 0.42D;
        player.fallDistance = 0.0F;
    }

    private void mount(EntityPlayerSP player) {
        if (player.ridingEntity != null) return;
        if (player.fallDistance <= mountMinFallDistanceSetting.getValue()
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

    private void armChannel() {
        if (mc.getNetHandler() == null) return;
        NetworkManager manager = mc.getNetHandler().getNetworkManager();
        if (manager == null) return;
        Channel channel = manager.channel();
        if (channel == null || !channel.isActive()) return;

        if (boundChannel != channel) {
            removeFrom(boundChannel);
            boundChannel = channel;
            handler = null;
        }
        if (channel.pipeline().get(HANDLER_NAME) != null) return;

        final GroundHandler created = new GroundHandler();
        handler = created;
        try {
            channel.eventLoop().execute(() -> {
                try {
                    if (isEnabled() && channel.isActive()
                            && channel.pipeline().get(HANDLER_NAME) == null) {
                        channel.pipeline().addBefore("packet_handler", HANDLER_NAME, created);
                    }
                } catch (Exception ignored) {
                }
            });
        } catch (Exception ignored) {
        }
    }

    private void detachHandler() {
        handler = null;
        Channel channel = boundChannel;
        boundChannel = null;
        removeFrom(channel);
    }

    private void removeFrom(Channel channel) {
        if (channel == null || !channel.isActive()) return;
        try {
            channel.eventLoop().execute(() -> {
                try {
                    if (channel.pipeline().get(HANDLER_NAME) != null) {
                        channel.pipeline().remove(HANDLER_NAME);
                    }
                } catch (Exception ignored) {
                }
            });
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onEnable() {
        handler = null;
        packetJumpFalling = false;
        hypixelJump = false;
        blocksMcClip = false;
        if (mc.thePlayer != null && SPOOF_LANDING.equals(mode())) {
            disableUnsupported(mc.thePlayer, "SpoofLanding requires the 1.9+ fall distance attribute");
        }
    }

    @Override
    public void onDisable() {
        detachHandler();
        packetJumpFalling = false;
        hypixelJump = false;
        blocksMcClip = false;
    }

    /** Rewrites the movement packet the way each 0.43.0 mode shapes it. */
    private class GroundHandler extends ChannelOutboundHandlerAdapter {

        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise)
                throws Exception {
            if (!MovementBurst.isActive() && msg instanceof C03PacketPlayer && isEnabled()) {
                EntityPlayerSP player = mc.thePlayer;
                if (player != null) {
                    msg = rewrite(player, (C03PacketPlayer) msg);
                }
            }
            super.write(ctx, msg, promise);
        }

        private Object rewrite(EntityPlayerSP player, C03PacketPlayer packet) {
            String mode = mode();

            if (NO_GROUND.equals(mode)) {
                return withOnGround(packet, false);
            }
            if (SPOOF_GROUND.equals(mode)) {
                if (!packet.isOnGround() && shouldSpoof(player)) {
                    if (resetFallDistanceSetting.getValue()) player.fallDistance = 0.0F;
                    return withOnGround(packet, true);
                }
                return packet;
            }
            if (PACKET_JUMP.equals(mode)) {
                if (packet.isOnGround() && packetJumpFalling) {
                    packetJumpFalling = false;
                    sendPosition(player.lastTickPosX, player.lastTickPosY + 1.0E-9D,
                            player.lastTickPosZ, false);
                }
                return packet;
            }
            if (VULCAN_277.equals(mode)) {
                if (player.fallDistance > 7.0D && !packet.isOnGround()) {
                    player.fallDistance = 0.0F;
                    player.motionY = 0.0D;
                    return withOnGround(packet, true);
                }
                return packet;
            }
            if (VULCAN_288.equals(mode)) {
                if (player.fallDistance >= 2.5D && player.fallDistance <= 50.0D
                        && !packet.isOnGround()) {
                    player.motionY = -99.887575D;
                    player.movementInput.sneak = true;
                    return withOnGround(packet, true);
                }
                return packet;
            }
            if (VERUS.equals(mode)) {
                if (player.fallDistance > 3.35D && !packet.isOnGround()) {
                    player.fallDistance = 0.0F;
                    player.motionY = 0.0D;
                    return withOnGround(packet, true);
                }
                return packet;
            }
            if (HYPIXEL.equals(mode)) {
                if (packet.isOnGround() && hypixelJump) {
                    hypixelJump = false;
                    return withGroundAndY(packet, player.posY + 0.09D, false);
                }
                return packet;
            }
            if (BLOCKS_MC.equals(mode)) {
                if (packet.isOnGround() && blocksMcClip) {
                    blocksMcClip = false;
                    return withGroundAndY(packet, packet.getPositionY() - 0.1D, true);
                }
                return packet;
            }
            if (CANCEL.equals(mode) || BLINK.equals(mode)
                    || MLG.equals(mode) || RETTUNGSPLATFORM.equals(mode) || MOUNT.equals(mode)) {
                if (!packet.isOnGround() && shouldSpoof(player)) {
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
            return new C03PacketPlayer.C04PacketPlayerPosition(
                    mc.thePlayer.posX, y, mc.thePlayer.posZ, onGround);
        }
    }
}
