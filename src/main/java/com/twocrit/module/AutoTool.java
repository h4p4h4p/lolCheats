package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.InventoryStateTracker;
import com.twocrit.util.SlotSpoofer;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.EnumCreatureAttribute;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.attributes.AttributeModifier;
import net.minecraft.item.ItemAxe;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.network.play.client.C09PacketHeldItemChange;
import net.minecraft.util.MovingObjectPosition;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * Switches to the best hotbar item for what is happening: a weapon for an entity, a tool for
 * the block under the crosshair.
 *
 * <p>The server is told about every switch with a C09, because the server judges attacks and
 * block breaking with the slot it believes the player holds. The original slot comes back after
 * the configured delay, and the module stops restoring if another module or the player has
 * already moved the slot.</p>
 *
 * <p>KillAura and LeftClicker call {@link #prepareForAttack(EntityLivingBase)} immediately
 * before the attack packet is built; ordinary vanilla clicks are covered by the client tick.
 * Scaffold's silent block slot owns the server slot while it is active, so this module stands
 * down then rather than fighting it.</p>
 */
public class AutoTool extends Module {

    private static AutoTool instance;

    private final BooleanSetting weaponsSetting = new BooleanSetting("Weapons", true);
    private final BooleanSetting toolsSetting = new BooleanSetting("Tools", true);
    private final SliderSetting delaySetting =
            new SliderSetting("Restore Delay (ticks)", "Restore Delay", 4.0D, 0.0D, 20.0D, 1.0D);
    private final BooleanSetting onlyKillAuraTargetSetting =
            new BooleanSetting("Only when KillAura Target", false);

    private final Minecraft mc = Minecraft.getMinecraft();

    private int restoreSlot = -1;
    private int selectedSlot = -1;
    private int restoreAtTick;

    public AutoTool() {
        super("AutoTool", Category.COMBAT);
        settings.add(weaponsSetting);
        settings.add(toolsSetting);
        settings.add(delaySetting);
        settings.add(onlyKillAuraTargetSetting);
        instance = this;
        MinecraftForge.EVENT_BUS.register(this);
    }

    /** Called from KillAura and LeftClicker before the C02 is built. */
    public static void prepareForAttack(EntityLivingBase target) {
        AutoTool module = instance;
        if (module != null && module.isEnabled()) module.prepareWeapon(target);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null || mc.playerController == null) {
            clearRestore();
            return;
        }

        tickRestore(player);
        if (!isEnabled() || mc.currentScreen != null || player.isDead
                || player.isUsingItem() || player.isRiding()) {
            return;
        }

        // Cover vanilla clicks that do not go through KillAura or LeftClicker. The next
        // attackEntity call will see the strongest weapon already selected.
        if (weaponsSetting.getValue() && mc.gameSettings.keyBindAttack.isKeyDown()
                && mc.objectMouseOver != null
                && mc.objectMouseOver.entityHit instanceof EntityLivingBase) {
            prepareWeapon((EntityLivingBase) mc.objectMouseOver.entityHit);
            return;
        }

        if (toolsSetting.getValue()) tickMiningTool(player);
    }

    private void prepareWeapon(EntityLivingBase target) {
        EntityPlayerSP player = mc.thePlayer;
        if (!weaponsSetting.getValue() || player == null || mc.theWorld == null
                || mc.playerController == null || target == null || target == player
                || !target.isEntityAlive() || mc.currentScreen != null
                || player.isUsingItem() || player.isRiding()) {
            return;
        }
        if (SlotSpoofer.active()) return;
        if (onlyKillAuraTargetSetting.getValue()) {
            KillAura aura = KillAura.instance();
            if (aura == null || !aura.isEnabled() || aura.getTarget() != target) return;
        }

        int best = bestWeaponSlot(player, target);
        if (best >= 0) select(player, best);
    }

    /** Replaces the old InvManager tool switching, with the same "better than held" rule. */
    private void tickMiningTool(EntityPlayerSP player) {
        MovingObjectPosition over = mc.objectMouseOver;
        if (!mc.gameSettings.keyBindAttack.isKeyDown() || player.isUsingItem()
                || over == null || over.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) {
            return;
        }
        if (SlotSpoofer.active()) return;

        Block block = mc.theWorld.getBlockState(over.getBlockPos()).getBlock();
        int best = bestToolSlot(player, block);
        if (best >= 0) select(player, best);
    }

    private void select(EntityPlayerSP player, int slot) {
        // Re-selecting the held item still postpones the restore, so a held attack or mining
        // key does not switch back and forth every restore delay.
        restoreAtTick = player.ticksExisted + restoreDelayTicks();
        if (player.inventory.currentItem == slot) return;
        if (restoreSlot < 0) restoreSlot = player.inventory.currentItem;
        switchSlot(player, slot);
        selectedSlot = slot;
    }

    private void tickRestore(EntityPlayerSP player) {
        if (restoreSlot < 0) return;

        // Scaffold's silent slot owns the server's held slot; sending a C09 now would end
        // the spoof and turn the next placement into a ghost block.
        if (SlotSpoofer.active()) {
            clearRestore();
            return;
        }

        // Another module took the slot (AutoGapple, a manual scroll): leave it alone.
        if (selectedSlot < 0 || player.inventory.currentItem != selectedSlot) {
            clearRestore();
            return;
        }
        if (player.ticksExisted < restoreAtTick) return;
        if (busy(player)) {
            restoreAtTick = player.ticksExisted + restoreDelayTicks();
            return;
        }

        int previous = restoreSlot;
        clearRestore();
        switchSlot(player, previous);
    }

    /** True while the current item is still in use, so the restore waits. */
    private boolean busy(EntityPlayerSP player) {
        // Switching the held slot cancels the use, and mining a block needs the tool.
        if (player.isUsingItem()) return true;
        MovingObjectPosition over = mc.objectMouseOver;
        if (mc.gameSettings.keyBindAttack.isKeyDown() && over != null
                && (over.entityHit instanceof EntityLivingBase
                || over.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK)) {
            return true;
        }
        KillAura aura = KillAura.instance();
        return aura != null && aura.isEnabled() && aura.getTarget() != null;
    }

    /** The first hotbar slot that breaks {@code block} faster than what is held now. */
    private int bestToolSlot(EntityPlayerSP player, Block block) {
        ItemStack held = player.getHeldItem();
        float bestStrength = held == null ? 1.0F : held.getStrVsBlock(block);
        int best = -1;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = player.inventory.getStackInSlot(i);
            if (stack == null) continue;
            float strength = stack.getStrVsBlock(block);
            if (strength > bestStrength) {
                bestStrength = strength;
                best = i;
            }
        }
        return best;
    }

    private int bestWeaponSlot(EntityPlayerSP player, EntityLivingBase target) {
        int best = -1;
        double bestScore = -1.0D;
        for (int i = 0; i < 9; i++) {
            ItemStack stack = player.inventory.getStackInSlot(i);
            if (!isWeapon(stack)) continue;

            double score = damageScore(stack, target);
            if (score > bestScore) {
                bestScore = score;
                best = i;
            }
        }
        return best;
    }

    private boolean isWeapon(ItemStack stack) {
        return stack != null && (stack.getItem() instanceof ItemSword
                || stack.getItem() instanceof ItemAxe);
    }

    /** Base attack damage from the item's attributes, then the relevant Sharpness family. */
    private double damageScore(ItemStack stack, EntityLivingBase target) {
        double damage = 0.0D;
        String key = SharedMonsterAttributes.attackDamage.getAttributeUnlocalizedName();
        for (AttributeModifier modifier : stack.getAttributeModifiers().get(key)) {
            damage += modifier.getAmount();
        }
        if (damage <= 0.0D && stack.getItem() instanceof ItemSword) {
            damage = ((ItemSword) stack.getItem()).getDamageVsEntity();
        }
        damage += EnchantmentHelper.getEnchantmentLevel(Enchantment.sharpness.effectId, stack) * 1.25D;

        EnumCreatureAttribute attribute = target.getCreatureAttribute();
        if (attribute == EnumCreatureAttribute.UNDEAD) {
            damage += EnchantmentHelper.getEnchantmentLevel(Enchantment.smite.effectId, stack) * 2.5D;
        } else if (attribute == EnumCreatureAttribute.ARTHROPOD) {
            damage += EnchantmentHelper.getEnchantmentLevel(
                    Enchantment.baneOfArthropods.effectId, stack) * 2.5D;
        }
        return damage;
    }

    private int restoreDelayTicks() {
        return (int) Math.round(delaySetting.getValue());
    }

    private void switchSlot(EntityPlayerSP player, int slot) {
        if (slot < 0 || slot > 8) return;
        player.inventory.currentItem = slot;
        InventoryStateTracker.noteSlot(slot);
        // Queued on the client thread, not written from the event loop: the C09 has to reach
        // the channel before the C02/C08 that follows it in the same tick.
        if (mc.getNetHandler() != null) {
            mc.getNetHandler().addToSendQueue(new C09PacketHeldItemChange(slot));
        }
    }

    private void clearRestore() {
        restoreSlot = -1;
        selectedSlot = -1;
        restoreAtTick = 0;
    }

    @Override
    public String getTag() {
        return Math.round(delaySetting.getValue()) + "t";
    }

    @Override
    public void onEnable() {
        clearRestore();
    }

    @Override
    public void onDisable() {
        EntityPlayerSP player = mc.thePlayer;
        if (player != null && restoreSlot >= 0 && selectedSlot >= 0
                && player.inventory.currentItem == selectedSlot) {
            switchSlot(player, restoreSlot);
        }
        clearRestore();
    }
}
