package com.potassium.module;

import com.potassium.settings.BooleanSetting;
import com.potassium.settings.ModeSetting;
import com.potassium.settings.Setting;
import com.potassium.settings.SliderSetting;
import com.potassium.util.Friends;
import com.potassium.util.MovementBurst;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.client.C02PacketUseEntity;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.potion.Potion;
import net.minecraft.util.AxisAlignedBB;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.List;

/**
 * Critical hits with several server-specific packet, motion and movement modes.
 *
 * <p>The important difference from an ordinary Criticals module is where the packet modes run.
 * In 1.8.9 {@code PlayerControllerMP.attackEntity} queues the C02 attack before
 * {@code EntityPlayer.attackTargetEntityWithCurrentItem} fires Forge's AttackEntityEvent. A
 * module that sends its fall packets from that event therefore sends them after the attack and
 * does not crit the hit it was called for. This module installs an outbound handler immediately
 * before {@code packet_handler}; when a C02 attack passes, it writes the fall packets on the same
 * event loop and then forwards the original C02. Netty sends the fall packets first, in order,
 * and the attack is still the same packet object with the same target.</p>
 *
 * <p>No packet is buffered, delayed, replaced or reordered. The Air mode's C03 rewrite only
 * changes the onGround flag, and the packet bursts are extra movement packets inserted directly
 * before one attack. That keeps the movement stream and the attack stream in their original
 * order, including when Blink or FakeLag are installed: MovementBurst tells those holders to let
 * the injected packets pass immediately.</p>
 *
 * <p>Packet modes are adapted from Potassium/TPAura's 1.8.9 sequence, LiquidBounce 0.43.0's NCP
 * sequence, OpenAugustus's configurable CustomPacket, OpenAdjust's collision-checked Packet and
 * Rewound offsets, OpenMyau's Delay/HurtTime/Visual settings, and Rise 6.95's Verus gate. Raven
 * B4 does not ship a standalone Criticals mode in the available source, so its useful contribution
 * here is the same target-gated, attack-driven shape used by its combat modules.</p>
 */
public class Criticals extends Module {

    public static final String MODE_JUMP = "Jump";
    public static final String MODE_PACKET = "Packet";
    public static final String MODE_AIR = "Air";
    public static final String MODE_NCP = "NCP";
    public static final String MODE_CUSTOM = "Custom";
    public static final String MODE_REWOUND = "Rewound";
    public static final String MODE_LOW_HOP = "LowHop";
    public static final String MODE_VERUS = "Verus";
    public static final String MODE_VISUAL = "Visual";

    private static final String HANDLER_NAME = "potassium_criticals";

    private final ModeSetting modeSetting = new ModeSetting("Mode", new String[]{
            MODE_JUMP, MODE_PACKET, MODE_AIR, MODE_NCP, MODE_CUSTOM, MODE_REWOUND,
            MODE_LOW_HOP, MODE_VERUS, MODE_VISUAL
    }, 1);

    private final SliderSetting delaySetting =
            new SliderSetting("Delay", "Delay", 0.0D, 0.0D, 1000.0D, 25.0D);
    private final SliderSetting hurtTimeSetting =
            new SliderSetting("Hurt Time", "HurtTime", 10.0D, 0.0D, 10.0D, 1.0D);
    private final BooleanSetting onlyKillAuraSetting =
            new BooleanSetting("Only While KillAura Target", "OnlyKillAuraTarget", false);
    private final BooleanSetting onlyJumpKeySetting =
            new BooleanSetting("Only While Jump Key", "OnlyWhileJumpKey", false);
    private final BooleanSetting blockCheckSetting =
            new BooleanSetting("Block Check", "BlockCheck", true);
    // Reuses the original Visuals key so configs written before the particle counts existed
    // keep the visual state they had.
    private final BooleanSetting visualsEnabledSetting =
            new BooleanSetting("Enabled", "Visuals", false);
    private final SliderSetting visualCriticalSetting =
            new SliderSetting("Critical", "Visuals.Critical", 1.0D, 0.0D, 20.0D, 1.0D);
    private final SliderSetting visualMagicSetting =
            new SliderSetting("Magic", "Visuals.Magic", 0.0D, 0.0D, 20.0D, 1.0D);

    private final SliderSetting jumpRangeSetting =
            new SliderSetting("Jump Range", "Jump.Range", 4.0D, 1.0D, 6.0D, 0.5D);
    private final SliderSetting hopMotionSetting =
            new SliderSetting("Hop Motion", "LowHop.Motion", 0.1D, 0.01D, 0.42D, 0.01D);

    private final SliderSetting customCountSetting =
            new SliderSetting("Packet Count", "Custom.Count", 2.0D, 1.0D, 4.0D, 1.0D);
    private final BooleanSetting customC06Setting =
            new BooleanSetting("Use C06", "Custom.UseC06", false);
    private final SliderSetting customY1Setting =
            new SliderSetting("Y Add 1", "Custom.YAdd1", 0.0625D, 0.0D, 1.0D, 0.0001D);
    private final BooleanSetting customGround1Setting =
            new BooleanSetting("Ground 1", "Custom.Ground1", true);
    private final SliderSetting customY2Setting =
            new SliderSetting("Y Add 2", "Custom.YAdd2", 0.0D, 0.0D, 1.0D, 0.0001D);
    private final BooleanSetting customGround2Setting =
            new BooleanSetting("Ground 2", "Custom.Ground2", false);
    private final SliderSetting customY3Setting =
            new SliderSetting("Y Add 3", "Custom.YAdd3", 0.0D, 0.0D, 1.0D, 0.0001D);
    private final BooleanSetting customGround3Setting =
            new BooleanSetting("Ground 3", "Custom.Ground3", false);
    private final SliderSetting customY4Setting =
            new SliderSetting("Y Add 4", "Custom.YAdd4", 0.0D, 0.0D, 1.0D, 0.0001D);
    private final BooleanSetting customGround4Setting =
            new BooleanSetting("Ground 4", "Custom.Ground4", false);

    private final Minecraft mc = Minecraft.getMinecraft();

    private Channel boundChannel;
    private CriticalsHandler handler;
    private boolean airSeeded;
    private volatile int groundTicks;
    private volatile long lastAttackAt;

    public Criticals() {
        super("Criticals", Category.COMBAT);
        settings.add(modeSetting);
        settings.add(delaySetting);
        settings.add(hurtTimeSetting);
        settings.add(onlyKillAuraSetting);
        settings.add(onlyJumpKeySetting);
        settings.add(blockCheckSetting);
        visualsEnabledSetting.setGroup("Visuals");
        visualCriticalSetting.setGroup("Visuals");
        visualMagicSetting.setGroup("Visuals");
        settings.add(visualsEnabledSetting);
        settings.add(visualCriticalSetting);
        settings.add(visualMagicSetting);

        jumpRangeSetting.setGroup("Jump");
        settings.add(jumpRangeSetting);
        hopMotionSetting.setGroup("LowHop");
        settings.add(hopMotionSetting);

        customCountSetting.setGroup("Custom");
        customC06Setting.setGroup("Custom");
        customY1Setting.setGroup("Custom");
        customGround1Setting.setGroup("Custom");
        customY2Setting.setGroup("Custom");
        customGround2Setting.setGroup("Custom");
        customY3Setting.setGroup("Custom");
        customGround3Setting.setGroup("Custom");
        customY4Setting.setGroup("Custom");
        customGround4Setting.setGroup("Custom");
        settings.add(customCountSetting);
        settings.add(customC06Setting);
        settings.add(customY1Setting);
        settings.add(customGround1Setting);
        settings.add(customY2Setting);
        settings.add(customGround2Setting);
        settings.add(customY3Setting);
        settings.add(customGround3Setting);
        settings.add(customY4Setting);
        settings.add(customGround4Setting);

        MinecraftForge.EVENT_BUS.register(this);
    }

    private String mode() {
        String mode = modeSetting.getValue();
        return mode == null ? MODE_PACKET : mode;
    }

    @Override
    public String getTag() {
        return mode();
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == jumpRangeSetting) return MODE_JUMP.equals(mode());
        if (setting == hopMotionSetting) return MODE_LOW_HOP.equals(mode());
        if (setting == customCountSetting || setting == customC06Setting
                || setting == customY1Setting || setting == customGround1Setting
                || setting == customY2Setting || setting == customGround2Setting
                || setting == customY3Setting || setting == customGround3Setting
                || setting == customY4Setting || setting == customGround4Setting) {
            if (!MODE_CUSTOM.equals(mode())) return false;
            int count = customCount();
            if (setting == customCountSetting || setting == customC06Setting) return true;
            if (setting == customY1Setting || setting == customGround1Setting) return count >= 1;
            if (setting == customY2Setting || setting == customGround2Setting) return count >= 2;
            if (setting == customY3Setting || setting == customGround3Setting) return count >= 3;
            return count >= 4;
        }
        return true;
    }

    private int customCount() {
        return Math.max(1, Math.min(4, (int) Math.round(customCountSetting.getValue())));
    }

    @SubscribeEvent
    public void onAttack(AttackEntityEvent event) {
        if (!isEnabled()) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null) return;
        if (event.entityPlayer != player || !(event.target instanceof EntityLivingBase)) return;
        EntityLivingBase target = (EntityLivingBase) event.target;
        if (!isValidTarget(player, target)) return;

        // AttackEntityEvent is after the C02, so this path is for client-only effects and motion
        // that prepares the following hit. The packet modes run in the C02 handler below.
        if (visualsEnabledSetting.getValue() || MODE_VISUAL.equals(mode())) {
            showCriticals(player, target);
        }

        if (MODE_LOW_HOP.equals(mode()) && canUsePlayer(player)) {
            if (!player.onGround || target.hurtTime > hurtTimeSetting.getValue()
                    || !delayReady()) return;
            player.motionY = hopMotionSetting.getValue();
            player.fallDistance = 0.1F;
            player.onGround = false;
            lastAttackAt = System.currentTimeMillis();
        }
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null) {
            groundTicks = 0;
            airSeeded = false;
            removeHandler();
            return;
        }

        groundTicks = player.onGround ? groundTicks + 1 : 0;
        if (!isEnabled()) return;

        armChannel();
        if (MODE_AIR.equals(mode())) {
            if (!airSeeded && player.onGround && mc.getNetHandler() != null) {
                sendAirSeed(player);
                airSeeded = true;
            }
        } else {
            airSeeded = false;
        }

        if (MODE_JUMP.equals(mode())) {
            autoJump(player);
        }
    }

    private void autoJump(EntityPlayerSP player) {
        if (!player.onGround || !canUsePlayer(player)) return;
        EntityLivingBase target = jumpTarget(player);
        if (target == null) return;
        if (player.getDistanceToEntity(target) > jumpRangeSetting.getValue()) return;
        player.jump();
    }

    /** Prefers the crosshair target, then the closest visible target when the aura has one. */
    private EntityLivingBase jumpTarget(EntityPlayerSP player) {
        if (mc.objectMouseOver != null
                && mc.objectMouseOver.entityHit instanceof EntityLivingBase) {
            EntityLivingBase looked = (EntityLivingBase) mc.objectMouseOver.entityHit;
            if (isValidTarget(player, looked)) return looked;
        }
        if (!KillAura.hasTarget()) return null;

        double range = jumpRangeSetting.getValue();
        AxisAlignedBB area = player.getEntityBoundingBox().expand(range, 1.0D, range);
        List<EntityLivingBase> candidates =
                mc.theWorld.getEntitiesWithinAABB(EntityLivingBase.class, area);
        EntityLivingBase best = null;
        double bestDistance = Double.MAX_VALUE;
        for (EntityLivingBase candidate : candidates) {
            if (!isValidTarget(player, candidate)) continue;
            if (!player.canEntityBeSeen(candidate)) continue;
            double distance = player.getDistanceSqToEntity(candidate);
            if (distance < bestDistance) {
                best = candidate;
                bestDistance = distance;
            }
        }
        return best;
    }

    private boolean canInject(EntityLivingBase target) {
        if (!isEnabled()) return false;
        EntityPlayerSP player = mc.thePlayer;
        if (!canUsePlayer(player) || !isValidTarget(player, target)) return false;
        if (!injectsPackets()) return false;
        if (!player.onGround) return false;
        if (target.hurtTime > hurtTimeSetting.getValue()) return false;
        if (MODE_VERUS.equals(mode())) {
            if (groundTicks <= 2 || target.hurtTime == 0) return false;
        }
        if (blockCheckSetting.getValue() && collides(player)) return false;
        return delayReady();
    }

    private boolean canUsePlayer(EntityPlayerSP player) {
        if (player == null || mc.theWorld == null || mc.playerController == null) return false;
        if (player.isDead || player.isSpectator() || player.isUsingItem()) return false;
        if (player.isInWater() || player.isInLava() || player.isOnLadder()
                || mc.theWorld.isMaterialInBB(player.getEntityBoundingBox(), Material.web)
                || player.isRiding()) return false;
        if (player.isPotionActive(Potion.blindness) || player.capabilities.isFlying) return false;
        if (onlyKillAuraSetting.getValue() && !KillAura.hasTarget()) return false;
        if (onlyJumpKeySetting.getValue() && !mc.gameSettings.keyBindJump.isKeyDown()) return false;
        return true;
    }

    private boolean isValidTarget(EntityPlayerSP player, EntityLivingBase target) {
        if (target == null || target == player || !target.isEntityAlive()) return false;
        if (target instanceof EntityPlayer && Friends.isFriend((EntityPlayer) target)) return false;
        return true;
    }

    private boolean collides(EntityPlayerSP player) {
        AxisAlignedBB box = player.getEntityBoundingBox().offset(0.0D, 0.0625D, 0.0D);
        return !mc.theWorld.getCollidingBoundingBoxes(player, box).isEmpty();
    }

    private boolean delayReady() {
        return delaySetting.getValue() <= 0.0D
                || System.currentTimeMillis() - lastAttackAt >= (long) delaySetting.getValue();
    }

    private boolean injectsPackets() {
        String mode = mode();
        return MODE_PACKET.equals(mode) || MODE_NCP.equals(mode) || MODE_CUSTOM.equals(mode)
                || MODE_REWOUND.equals(mode) || MODE_VERUS.equals(mode);
    }

    private void showCriticals(EntityPlayerSP player, EntityLivingBase target) {
        int critical = particleCount(visualCriticalSetting);
        for (int i = 0; i < critical; i++) {
            player.onCriticalHit(target);
        }
        int magic = particleCount(visualMagicSetting);
        for (int i = 0; i < magic; i++) {
            player.onEnchantmentCritical(target);
        }
    }

    private int particleCount(SliderSetting setting) {
        return Math.max(0, Math.min(20, (int) Math.round(setting.getValue())));
    }

    private void sendAirSeed(EntityPlayerSP player) {
        if (mc.getNetHandler() == null) return;
        MovementBurst.begin();
        try {
            sendFallPackets(player);
        } finally {
            MovementBurst.end();
        }
    }

    /**
     * The original client's four-packet fall. The first packet stays inside the server's ground
     * epsilon while claiming ground, then the drop claims air. The seed is sent with the burst
     * window open so Blink/FakeLag cannot move it behind the next attack.
     */
    private void sendFallPackets(EntityPlayerSP player) {
        double x = player.posX;
        double y = player.posY;
        double z = player.posZ;
        mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C04PacketPlayerPosition(
                x, y + 0.0625D, z, true));
        mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C04PacketPlayerPosition(
                x, y, z, false));
        mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C04PacketPlayerPosition(
                x, y + 1.1E-5D, z, false));
        mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C04PacketPlayerPosition(
                x, y, z, false));
    }

    private void injectAttackBurst(ChannelHandlerContext ctx) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return;
        MovementBurst.begin();
        try {
            String mode = mode();
            if (MODE_PACKET.equals(mode)) {
                writeC04(ctx, player, 0.0625D, true);
                writeC04(ctx, player, 0.0D, false);
                writeC04(ctx, player, 1.1E-5D, false);
                writeC04(ctx, player, 0.0D, false);
            } else if (MODE_NCP.equals(mode)) {
                writeC04(ctx, player, 0.11D, false);
                writeC04(ctx, player, 0.1100013579D, false);
                writeC04(ctx, player, 1.3579E-6D, false);
            } else if (MODE_REWOUND.equals(mode)) {
                writeC04(ctx, player, 0.0301D, false);
                writeC04(ctx, player, 0.0D, false);
            } else if (MODE_VERUS.equals(mode)) {
                writeC04(ctx, player, 0.0625D, false);
                writeC04(ctx, player, 0.0D, false);
            } else if (MODE_CUSTOM.equals(mode)) {
                int count = customCount();
                if (count >= 1) writeCustom(ctx, player, customY1Setting.getValue(),
                        customGround1Setting.getValue());
                if (count >= 2) writeCustom(ctx, player, customY2Setting.getValue(),
                        customGround2Setting.getValue());
                if (count >= 3) writeCustom(ctx, player, customY3Setting.getValue(),
                        customGround3Setting.getValue());
                if (count >= 4) writeCustom(ctx, player, customY4Setting.getValue(),
                        customGround4Setting.getValue());
            }
        } finally {
            MovementBurst.end();
        }
        lastAttackAt = System.currentTimeMillis();
    }

    private void writeC04(ChannelHandlerContext ctx, EntityPlayerSP player, double addY,
                          boolean onGround) {
        ctx.write(new C03PacketPlayer.C04PacketPlayerPosition(
                player.posX, player.posY + addY, player.posZ, onGround), ctx.newPromise());
    }

    private void writeCustom(ChannelHandlerContext ctx, EntityPlayerSP player, double addY,
                             boolean onGround) {
        if (customC06Setting.getValue()) {
            ctx.write(new C03PacketPlayer.C06PacketPlayerPosLook(
                    player.posX, player.posY + addY, player.posZ,
                    player.rotationYaw, player.rotationPitch, onGround), ctx.newPromise());
        } else {
            writeC04(ctx, player, addY, onGround);
        }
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
        if (handler != null) return;

        final CriticalsHandler created = new CriticalsHandler();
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

    private void removeHandler() {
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
        airSeeded = false;
        groundTicks = 0;
        lastAttackAt = 0L;
        armChannel();
    }

    @Override
    public void onDisable() {
        airSeeded = false;
        groundTicks = 0;
        removeHandler();
    }

    /**
     * The C02 and C03 rewrite point. The C02 is still forwarded unchanged after the injected
     * movement, so the server sees one ordered movement burst followed by the original attack.
     */
    private class CriticalsHandler extends ChannelOutboundHandlerAdapter {

        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise)
                throws Exception {
            if (!isEnabled()) {
                super.write(ctx, msg, promise);
                return;
            }

            if (msg instanceof C02PacketUseEntity) {
                C02PacketUseEntity attack = (C02PacketUseEntity) msg;
                if (attack.getAction() == C02PacketUseEntity.Action.ATTACK
                        && injectsPackets()) {
                    Entity entity = mc.theWorld == null ? null
                            : attack.getEntityFromWorld(mc.theWorld);
                    if (entity instanceof EntityLivingBase
                            && canInject((EntityLivingBase) entity)) {
                        injectAttackBurst(ctx);
                    }
                }
            } else if (MODE_AIR.equals(mode()) && !MovementBurst.isActive()
                    && msg instanceof C03PacketPlayer) {
                EntityPlayerSP player = mc.thePlayer;
                if (player != null && player.onGround && !player.isRiding()) {
                    // onGround is protected in 1.8.9, so rebuild the packet with the flag
                    // flipped while preserving its position and rotation.
                    msg = withOnGround((C03PacketPlayer) msg);
                }
            }
            super.write(ctx, msg, promise);
        }

        private C03PacketPlayer withOnGround(C03PacketPlayer packet) {
            if (packet instanceof C03PacketPlayer.C06PacketPlayerPosLook) {
                return new C03PacketPlayer.C06PacketPlayerPosLook(
                        packet.getPositionX(), packet.getPositionY(), packet.getPositionZ(),
                        packet.getYaw(), packet.getPitch(), false);
            }
            if (packet instanceof C03PacketPlayer.C04PacketPlayerPosition) {
                return new C03PacketPlayer.C04PacketPlayerPosition(
                        packet.getPositionX(), packet.getPositionY(), packet.getPositionZ(),
                        false);
            }
            if (packet instanceof C03PacketPlayer.C05PacketPlayerLook) {
                return new C03PacketPlayer.C05PacketPlayerLook(
                        packet.getYaw(), packet.getPitch(), false);
            }
            return new C03PacketPlayer(false);
        }
    }
}
