package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ColorSetting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.ChamsRenderer;
import com.twocrit.util.RenderUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.ModelBase;
import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.World;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Leaves a fading chams silhouette of a player at the spot they were hit.
 *
 * <p>Damage is read from each player's health change instead of {@code LivingHurtEvent}: the
 * client never runs the hurt path for another player, so a hurt event only exists for the local
 * player and on an integrated server's thread. The metadata health update is the one signal
 * every player's damage produces on the client.</p>
 *
 * <p>The silhouette is a world-space model frozen where the hit landed, so it needs no ESP box
 * and works in 3D and Skeleton modes as well as the 2D ones. A second hit on the same player
 * refreshes that ghost rather than stacking silhouettes on one spot, and moving or dying does
 * not drag it along.</p>
 *
 * <p>On Hit swaps the trigger: the ghost is left where the player we attacked stood, instead of
 * where their health dropped. That catches a hit the health metadata never reports as damage and
 * fires on the same tick as the attack rather than on the server's update.</p>
 */
public class LossGhost extends Module {

    private static final long NANOS_PER_SECOND = 1_000_000_000L;

    private final ColorSetting ghostColorSetting =
            new ColorSetting("Ghost Color", 0xFFFF5555);
    private final SliderSetting ghostTimeSetting =
            new SliderSetting("Ghost Time", 1.0, 0.2, 3.0, 0.1);
    /** Show the ghost where the player we hit stood instead of where their health dropped. */
    private final BooleanSetting onHitSetting = new BooleanSetting("On Hit", false);

    private final Minecraft mc = Minecraft.getMinecraft();
    private final List<Ghost> ghosts = new ArrayList<>();

    /** Health at the end of the previous tick, keyed by account so a reused entity id cannot
     * turn a new player's full health into a hit. */
    private Map<UUID, Float> lastHealth = new HashMap<>();
    private World lastWorld;

    public LossGhost() {
        super("LossGhost", Category.RENDER);
        settings.add(ghostColorSetting);
        settings.add(ghostTimeSetting);
        settings.add(onHitSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    /**
     * Reads health changes once a tick. A drop is a hit; a rise (regen, respawn, a new world)
     * only moves the reference value so the next drop is measured from the new health.
     */
    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (!isEnabled() || mc.thePlayer == null || mc.theWorld == null) {
            lastHealth.clear();
            lastWorld = null;
            ghosts.clear();
            return;
        }
        if (lastWorld != mc.theWorld) {
            lastWorld = mc.theWorld;
            lastHealth.clear();
            ghosts.clear();
            return;
        }

        Map<UUID, Float> current = new HashMap<>();
        // Copy the list: a metadata update can add or remove a player mid-iteration.
        for (EntityPlayer player : new ArrayList<>(mc.theWorld.playerEntities)) {
            if (player == mc.thePlayer) continue;
            float health = Math.max(0.0F, player.getHealth());
            Float previous = lastHealth.get(player.getUniqueID());
            // On Hit replaces the damage trigger, so the health drop only moves the reference.
            if (!onHitSetting.getValue() && previous != null && previous - health > 0.05F
                    && !AntiBot.isBot(player)) {
                trackGhost(player);
            }
            current.put(player.getUniqueID(), health);
        }
        lastHealth = current;
    }

    /**
     * On Hit's trigger. Forge fires this from {@code PlayerControllerMP.attackEntity} after the
     * C02 is queued, on the client thread, for manual clicks and KillAura's attacks alike.
     */
    @SubscribeEvent
    public void onAttack(AttackEntityEvent event) {
        if (!isEnabled() || !onHitSetting.getValue()) return;
        if (event.entityPlayer != mc.thePlayer || mc.theWorld == null) return;
        Entity target = event.target;
        if (!(target instanceof EntityPlayer) || target == mc.thePlayer) return;
        EntityPlayer player = (EntityPlayer) target;
        if (player.worldObj != mc.theWorld || player.isDead || AntiBot.isBot(player)) return;
        trackGhost(player);
    }

    /**
     * Freezes the player's pose and position at the hit, so the ghost keeps standing where the
     * damage landed instead of following the player around.
     */
    private void trackGhost(EntityPlayer player) {
        Ghost ghost = null;
        for (Ghost entry : ghosts) {
            if (entry.player == player) {
                ghost = entry;
                break;
            }
        }
        if (ghost == null) {
            Object render = mc.getRenderManager().getEntityRenderObject(player);
            if (!(render instanceof RendererLivingEntity)) return;
            ModelBase model = ((RendererLivingEntity) render).getMainModel();
            if (model == null) return;
            ghost = new Ghost(player, model);
            ghosts.add(ghost);
        }
        ghost.capture(player);
        ghost.hitAt = System.nanoTime();
    }

    @SubscribeEvent
    public void onRenderWorld(RenderWorldLastEvent event) {
        if (!isEnabled()) {
            ghosts.clear();
            return;
        }
        renderGhosts(System.nanoTime());
    }

    /**
     * The ghost is a chams silhouette frozen at the spot the hit landed on, fading out from the
     * hit. It is drawn in the world pass from the stored pose, so the player can move or die
     * without dragging it along.
     */
    private void renderGhosts(long now) {
        if (ghosts.isEmpty()) return;
        float lifetime = (float) ghostTimeSetting.getValue();
        if (lifetime <= 0.0F) return;
        int ghostColor = ghostColorSetting.getValue();
        double camX = mc.getRenderManager().viewerPosX;
        double camY = mc.getRenderManager().viewerPosY;
        double camZ = mc.getRenderManager().viewerPosZ;

        for (Iterator<Ghost> iterator = ghosts.iterator(); iterator.hasNext(); ) {
            Ghost ghost = iterator.next();
            EntityPlayer player = ghost.player;
            if (player == null || player.worldObj != mc.theWorld) {
                iterator.remove();
                continue;
            }
            float elapsed = (now - ghost.hitAt) / (float) NANOS_PER_SECOND;
            if (elapsed >= lifetime) {
                iterator.remove();
                continue;
            }
            float progress = 1.0F - elapsed / lifetime;
            ChamsRenderer.renderPose(player, ghost.model,
                    ghost.x - camX, ghost.y - camY, ghost.z - camZ,
                    ghost.bodyYaw, ghost.netHeadYaw, ghost.headPitch,
                    ghost.limbSwing, ghost.limbSwingAmount, ghost.ageInTicks,
                    ghost.swingProgress, 1.0F,
                    RenderUtil.withAlpha(ghostColor, progress * progress));
        }
    }

    @Override
    public void onEnable() {
        ghosts.clear();
        lastHealth.clear();
        lastWorld = null;
    }

    @Override
    public void onDisable() {
        ghosts.clear();
        lastHealth.clear();
        lastWorld = null;
    }

    private static final class Ghost {

        private final EntityPlayer player;
        private final ModelBase model;
        private double x;
        private double y;
        private double z;
        private float bodyYaw;
        private float netHeadYaw;
        private float headPitch;
        private float limbSwing;
        private float limbSwingAmount;
        private float ageInTicks;
        private float swingProgress;
        private long hitAt;

        private Ghost(EntityPlayer player, ModelBase model) {
            this.player = player;
            this.model = model;
        }

        private void capture(EntityPlayer player) {
            x = player.posX;
            y = player.posY;
            z = player.posZ;
            bodyYaw = player.renderYawOffset;
            netHeadYaw = player.rotationYawHead - player.renderYawOffset;
            headPitch = player.rotationPitch;
            limbSwing = player.limbSwing;
            limbSwingAmount = Math.min(1.0F, player.limbSwingAmount);
            ageInTicks = (float) player.ticksExisted;
            swingProgress = player.swingProgress;
        }
    }
}
