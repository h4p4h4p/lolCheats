package com.potassium.module;

import com.potassium.command.CommandManager;
import com.potassium.settings.BooleanSetting;
import com.potassium.util.PacketBus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.world.World;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * Augustus's FlagDetector: counts the server pushing back. A movement flag is an
 * {@code S08PacketPlayerPosLook}, the packet a setback or a rotation correction arrives in; a
 * combat flag is a hit that removed less health than the held sword's damage, which is what a
 * failed reach, a damage cap or a cancelled hit looks like from the client.
 */
public class FlagDetector extends Module {

    private static final String LISTENER = "FlagDetector";

    private final BooleanSetting movementSetting = new BooleanSetting("Movement", true);
    private final BooleanSetting combatSetting = new BooleanSetting("Combat", true);
    private final BooleanSetting chatSetting = new BooleanSetting("Chat", true);
    private final BooleanSetting overlaySetting = new BooleanSetting("Overlay", true);

    private final Minecraft mc = Minecraft.getMinecraft();
    private int movementFlags;
    private int combatFlags;

    private final PacketBus.Listener listener = event -> {
        if (!isEnabled() || !movementSetting.getValue()) return;
        if (!(event.packet() instanceof S08PacketPlayerPosLook)) return;

        // A spawn, portal or /tp moves the player across the world; counting those as
        // setbacks made the counter and the chat line meaningless. A real correction moves
        // the player by at most a step or two.
        S08PacketPlayerPosLook packet = (S08PacketPlayerPosLook) event.packet();
        EntityPlayerSP player = mc.thePlayer;
        if (player != null) {
            double dx = packet.getX() - player.posX;
            double dy = packet.getY() - player.posY;
            double dz = packet.getZ() - player.posZ;
            if (dx * dx + dy * dy + dz * dz > 64.0D) return;
        }

        movementFlags++;
        if (chatSetting.getValue()) {
            CommandManager.sendMessage("§7[§fFlagDetector§7] §cMovement mitigation §7(" + movementFlags + ")");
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
            movementFlags = 0;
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
                    CommandManager.sendMessage("§7[§fFlagDetector§7] §cCombat mitigation §7("
                            + combatFlags + ") §8" + String.format("%.1f<%.1f", taken, pendingDamage));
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

        float damage = 0.0F;
        ItemStack held = player.getHeldItem();
        if (held != null && held.getItem() instanceof ItemSword) {
            damage = ((ItemSword) held.getItem()).getDamageVsEntity();
            int sharpness = EnchantmentHelper.getEnchantmentLevel(Enchantment.sharpness.effectId, held);
            damage += sharpness * 1.25F;
        }
        if (damage <= 0.0F) return;
        pendingTarget = target;
        pendingHealth = target.getHealth();
        pendingDamage = damage;
    }

    @SubscribeEvent
    public void onOverlay(RenderGameOverlayEvent.Post event) {
        if (event.type != RenderGameOverlayEvent.ElementType.ALL) return;
        if (!isEnabled() || !overlaySetting.getValue() || mc.fontRendererObj == null) return;
        ScaledResolution resolution = event.resolution;
        int x = resolution.getScaledWidth() / 2;
        String movement = "Movement Flags: " + movementFlags;
        String combat = "Combat Flags: " + combatFlags;
        mc.fontRendererObj.drawStringWithShadow(movement,
                x - mc.fontRendererObj.getStringWidth(movement) / 2, 100, 0xFF00FF00);
        mc.fontRendererObj.drawStringWithShadow(combat,
                x - mc.fontRendererObj.getStringWidth(combat) / 2,
                100 + mc.fontRendererObj.FONT_HEIGHT + 2, 0xFF00FF00);
    }

    @Override
    public String getTag() {
        return "M" + movementFlags + " C" + combatFlags;
    }

    @Override
    public void onEnable() {
        if (!subscribed) {
            subscribed = true;
            PacketBus.subscribe(LISTENER, PacketBus.Direction.INBOUND, 0, listener);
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
