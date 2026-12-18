package com.twocrit.module;

import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.SilentLook;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraftforge.client.event.RenderPlayerEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.Random;

/**
 * Shows where the server thinks the player is aiming, without touching the camera, or turns
 * the player model.
 *
 * <p>Spin turns the rendered body and head at the configured number of degrees per tick; Rage
 * gives it a fresh random yaw and pitch every tick instead, within the configured ranges. Like Silent mode both only change
 * the angles for the render pass and put the real ones back afterwards, so the camera, movement
 * and the packets the server receives are untouched.
 *
 * <p>Modules such as Scaffold and Aura in Silent mode only write their aim into outgoing
 * movement packets, so the camera stays where the player is looking while the server is told
 * something else. This turns the character's head and body onto the rotation the server was
 * actually given, for the render that follows the tick the packet went out on, and puts the
 * player's own angles back before the frame ends.</p>
 *
 * <p>The aim comes from the packet layer's own record of what each movement packet carried,
 * not from sniffing the pipeline: a packet compared against a camera read on another thread
 * can be a look the player made a frame earlier and would be shown as a silent aim. A tick
 * with no silent rotation in it shows nothing at all, so the model never sits on an aim the
 * server was not told about.</p>
 *
 * <p>The previous and current sent aims are written to the player's own previous/current
 * rotation pair. Minecraft's living renderer then interpolates that pair with the frame's
 * partial tick, exactly as it does for the camera and for ordinary player rotations. That is
 * the correct interpolation: an Instant rotation is still one aim change on one tick, while a
 * smooth rotation is already stepped by the module that produced it. Adding a second
 * frame-time ease here over-smoothed Instant rotations and made them look delayed.</p>
 */
public class Rotations extends Module {

    public static final String MODE_SILENT = "Silent";
    public static final String MODE_SPIN = "Spin";
    public static final String MODE_RAGE = "Rage";

    public static final String PART_HEAD = "Head";
    public static final String PART_BODY = "Body";
    public static final String PART_BOTH = "Both";

    private final ModeSetting modeSetting =
            new ModeSetting("Mode", new String[]{MODE_SILENT, MODE_SPIN, MODE_RAGE}, 0);
    private final ModeSetting bodyPartSetting =
            new ModeSetting("Body Part", new String[]{PART_HEAD, PART_BODY, PART_BOTH}, 2);
    /** Degrees per tick the model turns in Spin mode. */
    private final SliderSetting speedSetting =
            new SliderSetting("Speed", 20.0D, 1.0D, 90.0D, 1.0D);
    /** Half-width of Rage's random yaw: the default covers the full -180..180 circle. */
    private final SliderSetting yawRangeSetting =
            new SliderSetting("Yaw Range", 180.0D, 0.0D, 180.0D, 1.0D);
    /** Half-width of Rage's random pitch: the default covers the full -90..90 arc. */
    private final SliderSetting pitchRangeSetting =
            new SliderSetting("Pitch Range", 90.0D, 0.0D, 90.0D, 1.0D);

    private final Minecraft mc = Minecraft.getMinecraft();

    private boolean active;
    private float serverYaw;
    private float serverPitch;
    /** The aim sent on the previous tick, paired with the current aim for interpolation. */
    private float previousServerYaw;
    private float previousServerPitch;
    private boolean hasServerAim;

    private float savedYawHead;
    private float savedPrevYawHead;
    private float savedRenderYawOffset;
    private float savedPrevRenderYawOffset;
    private float savedPitch;
    private float savedPrevPitch;
    private boolean overriding;

    /** Render angles used by Spin mode, interpolated the same way as the silent aim pair. */
    private float displayYaw;
    private float previousDisplayYaw;
    private float displayPitch;
    private float previousDisplayPitch;
    private boolean displayInitialised;
    private final Random random = new Random();

    public Rotations() {
        super("Rotations", Category.VISUALS);
        settings.add(modeSetting);
        settings.add(speedSetting);
        settings.add(yawRangeSetting);
        settings.add(pitchRangeSetting);
        settings.add(bodyPartSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == speedSetting) return MODE_SPIN.equals(modeSetting.getValue());
        if (setting == yawRangeSetting || setting == pitchRangeSetting) {
            return MODE_RAGE.equals(modeSetting.getValue());
        }
        if (setting == bodyPartSetting) return !MODE_SPIN.equals(modeSetting.getValue());
        return true;
    }

    /**
     * Runs at the end of the tick, after the movement packet has been built, so the aim read
     * here is the one the server was just sent. No silent rotation this tick means no aim.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;

        if (!isEnabled() || mc.thePlayer == null || mc.theWorld == null) {
            reset();
            return;
        }

        if (isDisplayMode(modeSetting.getValue())) {
            tickDisplayMode();
            return;
        }
        displayInitialised = false;

        if (SilentLook.sentAimTick() < 0) {
            active = false;
            hasServerAim = false;
            return;
        }

        float sentYaw = SilentLook.sentAimYaw();
        float sentPitch = SilentLook.sentAimPitch();
        if (active && hasServerAim) {
            // The aim the last tick sent becomes this tick's previous angle. Vanilla's
            // renderer interpolates this pair with partialTicks; no extra frame-time easing.
            previousServerYaw = serverYaw;
            previousServerPitch = serverPitch;
        } else {
            // First tick of a burst: do not interpolate from a stale aim.
            previousServerYaw = sentYaw;
            previousServerPitch = sentPitch;
        }
        serverYaw = sentYaw;
        serverPitch = sentPitch;
        active = true;
        hasServerAim = true;
    }

    /** Renders the player model on the server aim or the spin angle, then restores it. */
    @SubscribeEvent
    public void onRenderPlayerPre(RenderPlayerEvent.Pre event) {
        if (!isEnabled()) return;
        // Scaffold writes the same head and body angles for its own aim. Two renderers
        // restoring each other would leave either one's save on the model.
        if (Scaffold.isRenderingAim()) return;
        EntityPlayer player = event.entityPlayer;
        if (player != mc.thePlayer) return;

        String mode = modeSetting.getValue();
        if (isDisplayMode(mode)) {
            if (!displayInitialised) return;
            savePlayerAngles(player);
            boolean rage = MODE_RAGE.equals(mode);
            if (!(rage && PART_BODY.equals(bodyPartSetting.getValue()))) {
                player.rotationYawHead = displayYaw;
                player.prevRotationYawHead = previousDisplayYaw;
                if (rage) {
                    player.rotationPitch = displayPitch;
                    player.prevRotationPitch = previousDisplayPitch;
                }
            }
            if (!(rage && PART_HEAD.equals(bodyPartSetting.getValue()))) {
                player.renderYawOffset = displayYaw;
                player.prevRenderYawOffset = previousDisplayYaw;
            }
            return;
        }
        if (!active) return;

        savePlayerAngles(player);

        float yaw = serverYaw;
        float pitch = serverPitch;

        if (!PART_BODY.equals(bodyPartSetting.getValue())) {
            player.rotationYawHead = yaw;
            player.prevRotationYawHead = previousServerYaw;
            player.rotationPitch = pitch;
            player.prevRotationPitch = previousServerPitch;
        }
        if (!PART_HEAD.equals(bodyPartSetting.getValue())) {
            player.renderYawOffset = yaw;
            player.prevRenderYawOffset = previousServerYaw;
        }
    }

    private void savePlayerAngles(EntityPlayer player) {
        savedYawHead = player.rotationYawHead;
        savedPrevYawHead = player.prevRotationYawHead;
        savedRenderYawOffset = player.renderYawOffset;
        savedPrevRenderYawOffset = player.prevRenderYawOffset;
        savedPitch = player.rotationPitch;
        savedPrevPitch = player.prevRotationPitch;
        overriding = true;
    }

    /**
     * Advances the rendered model once per tick. The first tick starts from where the model
     * already is, so switching modes does not snap it before the turn or the first random pair.
     */
    private void tickDisplayMode() {
        active = false;
        hasServerAim = false;
        if (!displayInitialised) {
            displayYaw = mc.thePlayer.renderYawOffset;
            displayPitch = mc.thePlayer.rotationPitch;
            previousDisplayYaw = displayYaw;
            previousDisplayPitch = displayPitch;
            displayInitialised = true;
            return;
        }
        previousDisplayYaw = displayYaw;
        previousDisplayPitch = displayPitch;
        if (MODE_RAGE.equals(modeSetting.getValue())) {
            // Rage does not follow the server aim or a fixed speed: a random look per tick,
            // drawn from the configured half-widths. A zero range keeps that axis still.
            float yawRange = (float) yawRangeSetting.getValue();
            float pitchRange = (float) pitchRangeSetting.getValue();
            displayYaw = yawRange <= 0.0F ? 0.0F
                    : random.nextFloat() * 2.0F * yawRange - yawRange;
            displayPitch = pitchRange <= 0.0F ? 0.0F
                    : random.nextFloat() * 2.0F * pitchRange - pitchRange;
        } else {
            displayYaw = wrapAngle(displayYaw + (float) speedSetting.getValue());
        }
    }

    private static boolean isDisplayMode(String mode) {
        return MODE_SPIN.equals(mode) || MODE_RAGE.equals(mode);
    }

    private static float wrapAngle(float angle) {
        angle %= 360.0F;
        if (angle >= 180.0F) angle -= 360.0F;
        if (angle < -180.0F) angle += 360.0F;
        return angle;
    }

    @SubscribeEvent
    public void onRenderPlayerPost(RenderPlayerEvent.Post event) {
        if (!overriding) return;
        EntityPlayer player = event.entityPlayer;
        if (player != mc.thePlayer) return;

        overriding = false;
        player.rotationYawHead = savedYawHead;
        player.prevRotationYawHead = savedPrevYawHead;
        player.renderYawOffset = savedRenderYawOffset;
        player.prevRenderYawOffset = savedPrevRenderYawOffset;
        player.rotationPitch = savedPitch;
        player.prevRotationPitch = savedPrevPitch;
    }

    private void reset() {
        active = false;
        hasServerAim = false;
        displayInitialised = false;
    }

    @Override
    public void onEnable() {
        reset();
    }

    @Override
    public void onDisable() {
        reset();
    }
}
