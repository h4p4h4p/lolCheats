package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.Setting;
import com.twocrit.util.ClickState;
import com.twocrit.util.CombatArbiter;
import com.twocrit.util.RotationManager;
import com.twocrit.util.RotationUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.projectile.EntityFireball;
import net.minecraft.util.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Rise's Anti Fire Ball, adapted to lolCheats.
 *
 * <p>Rise scans the loaded entities for fireballs within six blocks, aims its rotation manager
 * at the nearest one, and attacks a fireball inside three blocks once. The attack is what
 * deflects the projectile; the use-entity packet carries the entity id, so the camera does not
 * need to be facing it for the server to apply the hit. A per-fireball UUID set stops the same
 * projectile being hit every tick.</p>
 *
 * <p>The local version hands the aim to the shared silent rotation path, so the camera stays
 * where the player put it, and uses the client's one-attack-per-tick budget. Rise also zeroes
 * horizontal motion while a fireball is nearby; that would freeze ordinary walking, so this
 * port leaves movement to MoveFix and only turns the aim.</p>
 */
public class AntiFireball extends Module {

    /** Rise's scan radius and the distance at which it attacks a fireball. */
    private static final double SEARCH_RANGE = 6.0D;
    private static final double ATTACK_RANGE = 3.0D;

    private final BooleanSetting rotateSetting = new BooleanSetting("Rotate", true);
    private final BooleanSetting movementCorrectionSetting =
            new BooleanSetting("Movement Correction", true);
    private final BooleanSetting badPacketsSetting =
            new BooleanSetting("Bad Packets Check", false);

    private final Minecraft mc = Minecraft.getMinecraft();
    /** Fireballs already hit this session, keyed by UUID as in Rise. */
    private final Set<UUID> attacked = new HashSet<UUID>();
    private WorldClient lastWorld;

    public AntiFireball() {
        super("AntiFireball", Category.PLAYER);
        settings.add(rotateSetting);
        settings.add(movementCorrectionSetting);
        settings.add(badPacketsSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == movementCorrectionSetting) return rotateSetting.getValue();
        return super.isSettingVisible(setting);
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !isEnabled()) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || event.player != player || mc.theWorld == null
                || mc.currentScreen != null || player.isDead) {
            return;
        }

        if (mc.theWorld != lastWorld) {
            attacked.clear();
            lastWorld = mc.theWorld;
        }

        EntityFireball fireball = findFireball(player);
        if (fireball == null) return;

        if (rotateSetting.getValue()) aim(player, fireball);
        if (player.getDistanceSqToEntity(fireball) <= ATTACK_RANGE * ATTACK_RANGE) {
            attack(player, fireball);
        }
    }

    /** The closest live fireball inside Rise's six-block scan radius. */
    private EntityFireball findFireball(EntityPlayerSP player) {
        EntityFireball closest = null;
        double closestDistance = SEARCH_RANGE * SEARCH_RANGE;
        for (Entity entity : mc.theWorld.loadedEntityList) {
            if (!(entity instanceof EntityFireball) || !entity.isEntityAlive()) continue;
            double distance = player.getDistanceSqToEntity(entity);
            if (distance > closestDistance) continue;
            closestDistance = distance;
            closest = (EntityFireball) entity;
        }
        return closest;
    }

    /** A silent look at the fireball's centre, with Rise's movement-correction choice. */
    private void aim(EntityPlayerSP player, EntityFireball fireball) {
        Vec3 point = new Vec3(fireball.posX,
                fireball.posY + fireball.height * 0.5D, fireball.posZ);
        float[] rotations = RotationUtil.getRotations(point, player.getPositionEyes(1.0F));
        String movement = movementCorrectionSetting.getValue() ? null : MoveFix.MODE_NONE;
        RotationManager.request("AntiFireball", CombatArbiter.PRIORITY_COMBAT,
                rotations[0], rotations[1], true, movement);
    }

    /**
     * Deflects one fireball per UUID. The bad-packets option follows Rise by standing down
     * when another click or item use has already claimed this tick.
     */
    private void attack(EntityPlayerSP player, EntityFireball fireball) {
        if (mc.playerController == null) return;
        UUID id = fireball.getUniqueID();
        if (id == null || attacked.contains(id)) return;
        int tick = player.ticksExisted;
        if (badPacketsSetting.getValue() && !ClickState.canAttack(tick)) return;

        player.swingItem();
        mc.playerController.attackEntity(player, fireball);
        ClickState.markAttack(tick);
        attacked.add(id);
    }

    @Override
    public void onEnable() {
        attacked.clear();
        lastWorld = null;
    }

    @Override
    public void onDisable() {
        attacked.clear();
        lastWorld = null;
    }
}
