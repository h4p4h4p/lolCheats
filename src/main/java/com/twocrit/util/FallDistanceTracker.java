package com.twocrit.util;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.potion.Potion;
import net.minecraft.world.World;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * Client-side fall distance and safe fall distance for 1.8.9.
 *
 * <p>1.8.9 has no safe-fall-distance attribute, and the single Entity.fallDistance field is
 * reset by several modules (Flight, Criticals, AntiVoid and NoFall's own landing spoof). This
 * keeps its own copy from the movement the client actually made, so NoFall can decide whether
 * the server is about to charge fall damage without depending on that shared field.</p>
 */
public final class FallDistanceTracker {

    /** Vanilla's safe_fall_distance attribute value; Jump Boost raises it in 1.8.9. */
    private static final double VANILLA_SAFE_FALL_DISTANCE = 3.0D;

    private static final Minecraft mc = Minecraft.getMinecraft();

    private static volatile double distance;
    private static EntityPlayerSP trackedPlayer;
    private static World trackedWorld;
    private static double lastY = Double.NaN;
    private static boolean registered;

    private FallDistanceTracker() {
    }

    /** Subscribes to the player tick. Call once, from init. */
    public static void init() {
        if (registered) return;
        registered = true;
        MinecraftForge.EVENT_BUS.register(new Watcher());
    }

    public static double getDistance() {
        return distance;
    }

    /** Forgets the fall so far; used when a spoof packet made the server forget it too. */
    public static void reset() {
        distance = 0.0D;
    }

    /**
     * The 1.9+ safe-fall-distance attribute for 1.8.9: three blocks, plus one block per Jump
     * Boost level because 1.8.9 subtracts the effect from the fall distance before damage.
     */
    public static double getSafeFallDistance(EntityPlayerSP player) {
        double safe = VANILLA_SAFE_FALL_DISTANCE;
        if (player != null && player.isPotionActive(Potion.jump)) {
            safe += player.getActivePotionEffect(Potion.jump).getAmplifier() + 1;
        }
        return safe;
    }

    private static final class Watcher {

        @SubscribeEvent
        public void onPlayerTick(TickEvent.PlayerTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;
            if (event.player == null || event.player != mc.thePlayer) return;

            EntityPlayerSP player = mc.thePlayer;
            if (player == null || player.worldObj == null) {
                forget();
                return;
            }
            if (player != trackedPlayer || player.worldObj != trackedWorld
                    || Double.isNaN(lastY)) {
                trackedPlayer = player;
                trackedWorld = player.worldObj;
                lastY = player.posY;
                distance = 0.0D;
                return;
            }

            // The distance the position packets just moved the server through.
            double dy = lastY - player.posY;
            lastY = player.posY;

            if (player.onGround || player.capabilities.isFlying
                    || player.capabilities.disableDamage || player.isRiding()
                    || player.isInWater() || player.isInLava() || player.isOnLadder()
                    || player.isDead || player.getHealth() <= 0.0F) {
                distance = 0.0D;
                return;
            }
            if (dy > 0.0D) {
                distance += dy;
            }
        }
    }

    private static void forget() {
        trackedPlayer = null;
        trackedWorld = null;
        lastY = Double.NaN;
        distance = 0.0D;
    }
}
