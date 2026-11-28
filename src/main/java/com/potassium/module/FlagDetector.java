package com.potassium.module;

import com.google.common.collect.Multimap;
import com.potassium.command.CommandManager;
import com.potassium.settings.BooleanSetting;
import com.potassium.util.PacketBus;
import com.potassium.util.RotationManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.attributes.AttributeModifier;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.world.World;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Augustus's FlagDetector: counts the server pushing back.
 *
 * <p>A movement packet is split by what it actually corrected. A <em>setback</em> moves the
 * player; a <em>rotation</em> flag turns them. Packets that only repeat the position and
 * rotation the server already had are resyncs, not flags, and are not counted. A combat flag
 * is a hit that removed less health than the held weapon's damage, which is what a failed
 * reach, a damage cap or a cancelled hit looks like from the client.</p>
 *
 * <p>The bus listener runs at a priority above {@link NoRotate}, which replaces S08 packets
 * with our own saved angles. Without that ordering the counters would depend on which module
 * happened to be enabled last.</p>
 */
public class FlagDetector extends Module {

    private static final String LISTENER = "FlagDetector";
    /** Above NoRotate's 0, so the detector always reads the packet the server actually sent. */
    private static final int RAW_PACKET_PRIORITY = 100;
    /** A correction moves the player a step or two; anything larger is a server teleport. */
    private static final double MAX_SETBACK_DISTANCE_SQ = 64.0D;
    /** Below this the packet is echoing the rotation the server already had. */
    private static final float ROTATION_EPSILON = 0.1F;

    private final BooleanSetting movementSetting = new BooleanSetting("Movement", true);
    private final BooleanSetting combatSetting = new BooleanSetting("Combat", true);
    private final BooleanSetting chatSetting = new BooleanSetting("Chat", true);
    private final BooleanSetting overlaySetting = new BooleanSetting("Overlay", true);

    private final Minecraft mc = Minecraft.getMinecraft();
    private int setbackFlags;
    private int rotationFlags;
    private int combatFlags;

    private final PacketBus.Listener listener = event -> {
        if (!isEnabled() || !movementSetting.getValue()) return;
        if (!(event.packet() instanceof S08PacketPlayerPosLook)) return;

        S08PacketPlayerPosLook packet = (S08PacketPlayerPosLook) event.packet();
        EntityPlayerSP player = mc.thePlayer;
        Set<S08PacketPlayerPosLook.EnumFlags> flags = packet.func_179834_f();

        // Relative entries are offsets from the player's current position and rotation, the
        // same way vanilla's handler applies them.
        double packetX = packet.getX();
        double packetY = packet.getY();
        double packetZ = packet.getZ();
        if (player != null) {
            if (flags.contains(S08PacketPlayerPosLook.EnumFlags.X)) packetX += player.posX;
            if (flags.contains(S08PacketPlayerPosLook.EnumFlags.Y)) packetY += player.posY;
            if (flags.contains(S08PacketPlayerPosLook.EnumFlags.Z)) packetZ += player.posZ;
        }

        double dx = player == null ? 0.0D : packetX - player.posX;
        double dy = player == null ? 0.0D : packetY - player.posY;
        double dz = player == null ? 0.0D : packetZ - player.posZ;
        double distanceSq = dx * dx + dy * dy + dz * dz;
        // A spawn, portal or /tp moves the player across the world; that is not a setback.
        if (distanceSq > MAX_SETBACK_DISTANCE_SQ) return;

        float yawDelta = 0.0F;
        float pitchDelta = 0.0F;
        if (player != null) {
            // A relative entry is already the amount to turn, so a zero is "keep the current
            // rotation" and not a correction. An absolute entry is compared with the rotation
            // the server is known to hold.
            if (flags.contains(S08PacketPlayerPosLook.EnumFlags.Y_ROT)) {
                yawDelta = Math.abs(wrapDegrees(packet.getYaw()));
            } else {
                float baseYaw = RotationManager.hasServerRotation()
                        ? RotationManager.serverYaw() : player.rotationYaw;
                yawDelta = Math.abs(wrapDegrees(packet.getYaw() - baseYaw));
            }
            if (flags.contains(S08PacketPlayerPosLook.EnumFlags.X_ROT)) {
                pitchDelta = Math.abs(packet.getPitch());
            } else {
                float basePitch = RotationManager.hasServerRotation()
                        ? RotationManager.serverPitch() : player.rotationPitch;
                pitchDelta = Math.abs(packet.getPitch() - basePitch);
            }
        }

        boolean moved = distanceSq > 1.0E-4D;
        boolean turned = yawDelta > ROTATION_EPSILON || pitchDelta > ROTATION_EPSILON;
        // Repeating the server's own state is a resync, not a flag.
        if (!moved && !turned) return;

        if (moved) setbackFlags++;
        if (turned) rotationFlags++;

        if (chatSetting.getValue()) {
            String kind = moved && turned ? "Setback + rotation"
                    : moved ? "Setback" : "Rotation";
            String detail = moved
                    ? String.format(Locale.ROOT, "%.2f blocks", Math.sqrt(distanceSq))
                    : String.format(Locale.ROOT, "%.1f\u00b0/%.1f\u00b0", yawDelta, pitchDelta);
            int total = moved ? setbackFlags : rotationFlags;
            CommandManager.sendMessage("\u00a77[\u00a7fFlagDetector\u00a77] \u00a7c" + kind
                    + " \u00a77(" + total + ") \u00a78" + detail);
        }
    };

    private EntityLivingBase pendingTarget;
    private float pendingHealth;
    private float pendingDamage;

    private World world;
    private boolean subscribed;

    public FlagDetector() {
        super("FlagDetector", Category.EXPLOITS);
        settings.add(movementSetting);
        settings.add(combatSetting);
        settings.add(chatSetting);
        settings.add(overlaySetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        if (mc.theWorld != world) {
            world = mc.theWorld;
            setbackFlags = 0;
            rotationFlags = 0;
            combatFlags = 0;
            pendingTarget = null;
        }
        if (!isEnabled()) return;

        EntityLivingBase target = pendingTarget;
        if (target == null) return;
        // Damage lands after the attack packet, so the health drop is read once hurtTime says
        // the hit was applied.
        if (target.hurtTime >= 9) {
            float taken = pendingHealth - target.getHealth();
            if (taken + 1.0E-3F < pendingDamage) {
                combatFlags++;
                if (chatSetting.getValue()) {
                    CommandManager.sendMessage("\u00a77[\u00a7fFlagDetector\u00a77] \u00a7cCombat mitigation \u00a77("
                            + combatFlags + ") \u00a78" + String.format(Locale.ROOT, "%.1f<%.1f", taken, pendingDamage));
                }
            }
            pendingTarget = null;
        } else if (target.isDead || target.getHealth() <= 0.0F) {
            pendingTarget = null;
        }
    }

    @SubscribeEvent
    public void onAttack(AttackEntityEvent event) {
        if (!isEnabled() || !combatSetting.getValue()) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || event.entityPlayer != player) return;
        if (!(event.target instanceof EntityLivingBase)) return;
        EntityLivingBase target = (EntityLivingBase) event.target;

        float damage = expectedDamage(player.getHeldItem());
        if (damage <= 0.0F) return;
        pendingTarget = target;
        pendingHealth = target.getHealth();
        pendingDamage = damage;
    }

    /**
     * Damage the held stack is expected to deal before armour. The item's own attack-damage
     * modifiers cover swords, axes and the other tools; the sword accessor stays as a fallback
     * for stacks whose modifiers are missing. Bare hands are skipped: one point against any
     * armour would read as a flag every time.
     */
    private float expectedDamage(ItemStack held) {
        if (held == null) return 0.0F;

        float damage = 0.0F;
        Multimap<String, AttributeModifier> modifiers = held.getAttributeModifiers();
        String attackDamage = SharedMonsterAttributes.attackDamage.getAttributeUnlocalizedName();
        for (Map.Entry<String, AttributeModifier> entry : modifiers.entries()) {
            if (attackDamage.equals(entry.getKey())) {
                damage += (float) entry.getValue().getAmount();
            }
        }
        if (damage <= 0.0F && held.getItem() instanceof ItemSword) {
            damage = ((ItemSword) held.getItem()).getDamageVsEntity();
        }
        if (damage <= 0.0F) return 0.0F;

        int sharpness = EnchantmentHelper.getEnchantmentLevel(Enchantment.sharpness.effectId, held);
        return damage + sharpness * 1.25F;
    }

    @SubscribeEvent
    public void onOverlay(RenderGameOverlayEvent.Post event) {
        if (event.type != RenderGameOverlayEvent.ElementType.ALL) return;
        if (!isEnabled() || !overlaySetting.getValue() || mc.fontRendererObj == null) return;
        ScaledResolution resolution = event.resolution;
        int x = resolution.getScaledWidth() / 2;
        int y = 100;
        String setbacks = "Setbacks: " + setbackFlags;
        String rotations = "Rotation Flags: " + rotationFlags;
        String combat = "Combat Flags: " + combatFlags;
        mc.fontRendererObj.drawStringWithShadow(setbacks,
                x - mc.fontRendererObj.getStringWidth(setbacks) / 2, y, 0xFF00FF00);
        y += mc.fontRendererObj.FONT_HEIGHT + 2;
        mc.fontRendererObj.drawStringWithShadow(rotations,
                x - mc.fontRendererObj.getStringWidth(rotations) / 2, y, 0xFFFFD24A);
        y += mc.fontRendererObj.FONT_HEIGHT + 2;
        mc.fontRendererObj.drawStringWithShadow(combat,
                x - mc.fontRendererObj.getStringWidth(combat) / 2, y, 0xFFFF5555);
    }

    @Override
    public String getTag() {
        return "S" + setbackFlags + " R" + rotationFlags + " C" + combatFlags;
    }

    /** Normalises an angle to [-180, 180) so the comparison takes the short way around. */
    private static float wrapDegrees(float degrees) {
        float d = degrees % 360.0F;
        if (d >= 180.0F) d -= 360.0F;
        if (d < -180.0F) d += 360.0F;
        return d;
    }

    @Override
    public void onEnable() {
        if (!subscribed) {
            subscribed = true;
            PacketBus.subscribe(LISTENER, PacketBus.Direction.INBOUND, RAW_PACKET_PRIORITY, listener);
        }
        pendingTarget = null;
    }

    @Override
    public void onDisable() {
        if (subscribed) {
            subscribed = false;
            PacketBus.unsubscribe(LISTENER);
        }
        pendingTarget = null;
    }
}
