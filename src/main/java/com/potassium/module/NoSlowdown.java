package com.potassium.module;

import com.potassium.settings.BooleanSetting;
import com.potassium.settings.ModeSetting;
import com.potassium.settings.Setting;
import com.potassium.settings.SliderSetting;
import com.potassium.util.MovementInputStack;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBow;
import net.minecraft.item.ItemBucketMilk;
import net.minecraft.item.ItemFood;
import net.minecraft.item.ItemPotion;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.network.play.client.C07PacketPlayerDigging;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
import net.minecraft.network.play.client.C09PacketHeldItemChange;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MovementInput;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * LiquidBounce 0.43.0 NoSlow, adapted to 1.8.9.
 *
 * <p>The item-use slowdown is cancelled at the input stage: vanilla multiplies the sampled input
 * by 0.2 for a sword block, food, potion or bow, so the wrapper scales the input back up. Each
 * item tree carries LB's Forward/Sideways multipliers. The blocking and consume packet modes
 * release and restore the use item around the movement packet. Soul sand and slowness are motion
 * corrections because 1.8.9 applies those inside the movement code.</p>
 */
public class NoSlowdown extends Module {

    public static final String BLOCK_NONE = "None";
    public static final String BLOCK_REUSE = "Reuse";
    public static final String BLOCK_SWITCH = "Switch";
    public static final String BLOCK_INTERACT = "Interact";
    public static final String BLOCK_BLINK = "Blink";

    public static final String CONSUME_NONE = "None";
    public static final String CONSUME_JUMP = "Jump";
    public static final String CONSUME_RELEASE = "Release";

    private static final float VANILLA_ITEM_SLOWDOWN = 0.2F;
    private static final float VANILLA_SNEAK_SLOWDOWN = 0.3F;
    private static final float VANILLA_SOUL_SAND = 0.4F;

    // Blocking
    private final BooleanSetting blockingSetting = new BooleanSetting("Blocking", "Blocking.Enabled", true);
    private final SliderSetting blockingForwardSetting =
            new SliderSetting("Blocking Forward", "Blocking.Forward", 1.0D, 0.0D, 1.0D, 0.05D);
    private final SliderSetting blockingSidewaysSetting =
            new SliderSetting("Blocking Sideways", "Blocking.Sideways", 1.0D, 0.0D, 1.0D, 0.05D);
    private final BooleanSetting onlySlowOnServerSideSetting =
            new BooleanSetting("Only Slow On Server Side", "Blocking.OnlySlowOnServerSide", false);
    private final ModeSetting blockingModeSetting = new ModeSetting("Blocking Mode", "Blocking.Mode",
            new String[]{BLOCK_NONE, BLOCK_REUSE, BLOCK_SWITCH, BLOCK_INTERACT, BLOCK_BLINK}, 0);

    // Consume
    private final BooleanSetting consumeSetting = new BooleanSetting("Consume", "Consume.Enabled", true);
    private final SliderSetting consumeForwardSetting =
            new SliderSetting("Consume Forward", "Consume.Forward", 1.0D, 0.0D, 1.0D, 0.05D);
    private final SliderSetting consumeSidewaysSetting =
            new SliderSetting("Consume Sideways", "Consume.Sideways", 1.0D, 0.0D, 1.0D, 0.05D);
    private final ModeSetting consumeModeSetting = new ModeSetting("Consume Mode", "Consume.Mode",
            new String[]{CONSUME_NONE, CONSUME_JUMP, CONSUME_RELEASE}, 0);

    // Bow
    private final BooleanSetting bowSetting = new BooleanSetting("Bow", "Bow.Enabled", true);
    private final SliderSetting bowForwardSetting =
            new SliderSetting("Bow Forward", "Bow.Forward", 1.0D, 0.0D, 1.0D, 0.05D);
    private final SliderSetting bowSidewaysSetting =
            new SliderSetting("Bow Sideways", "Bow.Sideways", 1.0D, 0.0D, 1.0D, 0.05D);
    private final ModeSetting bowModeSetting = new ModeSetting("Bow Mode", "Bow.Mode",
            new String[]{"None"}, 0);

    // Movement corrections
    private final BooleanSetting sneakingSetting =
            new BooleanSetting("Sneaking", "Sneaking.Enabled", true);
    private final SliderSetting sneakMultiplierSetting =
            new SliderSetting("MinMultiplier", "Sneaking.MinMultiplier", 1.0D, 0.3D, 1.0D, 0.05D);
    private final BooleanSetting soulsandSetting =
            new BooleanSetting("Soulsand", "Soulsand.Enabled", true);
    private final SliderSetting soulsandMultiplierSetting =
            new SliderSetting("Soulsand Multiplier", "Soulsand.Multiplier", 1.0D, 0.4D, 2.0D, 0.05D);
    private final BooleanSetting slownessSetting =
            new BooleanSetting("Slowness", "Slowness.Enabled", true);
    private final SliderSetting slownessMultiplierSetting =
            new SliderSetting("PerLevelMultiplier", "Slowness.PerLevelMultiplier", 0.0D, 0.0D, 0.15D, 0.005D);

    private final Minecraft mc = Minecraft.getMinecraft();

    private boolean releasedUseItem;
    private boolean switchedSlot;
    private boolean pendingInteract;
    private int originalSlot;

    public NoSlowdown() {
        super("NoSlowdown", Category.MOVEMENT);
        settings.add(blockingSetting);
        settings.add(blockingForwardSetting);
        settings.add(blockingSidewaysSetting);
        settings.add(onlySlowOnServerSideSetting);
        settings.add(blockingModeSetting);
        settings.add(consumeSetting);
        settings.add(consumeForwardSetting);
        settings.add(consumeSidewaysSetting);
        settings.add(consumeModeSetting);
        settings.add(bowSetting);
        settings.add(bowForwardSetting);
        settings.add(bowSidewaysSetting);
        settings.add(bowModeSetting);
        settings.add(sneakingSetting);
        settings.add(sneakMultiplierSetting);
        settings.add(soulsandSetting);
        settings.add(soulsandMultiplierSetting);
        settings.add(slownessSetting);
        settings.add(slownessMultiplierSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == blockingSetting) return true;
        if (setting == blockingForwardSetting || setting == blockingSidewaysSetting
                || setting == onlySlowOnServerSideSetting || setting == blockingModeSetting) {
            return blockingSetting.getValue();
        }
        if (setting == consumeSetting) return true;
        if (setting == consumeForwardSetting || setting == consumeSidewaysSetting
                || setting == consumeModeSetting) {
            return consumeSetting.getValue();
        }
        if (setting == bowSetting) return true;
        if (setting == bowForwardSetting || setting == bowSidewaysSetting || setting == bowModeSetting) {
            return bowSetting.getValue();
        }
        if (setting == sneakingSetting) return true;
        if (setting == sneakMultiplierSetting) return sneakingSetting.getValue();
        if (setting == soulsandSetting) return true;
        if (setting == soulsandMultiplierSetting) return soulsandSetting.getValue();
        if (setting == slownessSetting) return true;
        if (setting == slownessMultiplierSetting) return slownessSetting.getValue();
        return super.isSettingVisible(setting);
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        EntityPlayer player = event.player;
        if (player == null || player != mc.thePlayer) return;

        if (event.phase == TickEvent.Phase.START) {
            releasedUseItem = false;
            switchedSlot = false;
            pendingInteract = false;
            if (!isEnabled() || !(player instanceof EntityPlayerSP)) return;

            EntityPlayerSP sp = (EntityPlayerSP) player;
            if (needsInputWrapper()) {
                MovementInputStack.install("NoSlowdown", MovementInputStack.PRIORITY_NO_SLOW,
                        inner -> new NoSlowdownInput(inner, this));
            }

            if (shouldToggleBlock(sp)) {
                preBlockAction(sp);
            }
            if (CONSUME_RELEASE.equals(consumeModeSetting.getValue())
                    && consumeSetting.getValue() && isConsuming(sp) && isMoving(sp)) {
                sendReleaseUseItem();
            }
            return;
        }

        MovementInputStack.uninstall("NoSlowdown");
        if (!isEnabled()) return;

        applySoulSand((EntityPlayerSP) player);
        applySlowness((EntityPlayerSP) player);
    }

    /**
     * PlayerTickEvent ends before EntityPlayerSP sends its C03, so the block has to be restored
     * after the client tick has sent the movement packet.
     */
    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null) {
            releasedUseItem = false;
            switchedSlot = false;
            pendingInteract = false;
            return;
        }

        if (switchedSlot) {
            switchedSlot = false;
            sendSlot(originalSlot);
            if (isUsingSword(player)) sendBlockPlacement(player);
            return;
        }
        if (pendingInteract) {
            pendingInteract = false;
            sendSlot(player.inventory.currentItem);
            if (isUsingSword(player)) sendBlockPlacement(player);
            return;
        }
        if (!releasedUseItem) return;
        releasedUseItem = false;
        if (isUsingSword(player)) sendBlockPlacement(player);
    }

    private void preBlockAction(EntityPlayerSP player) {
        String mode = blockingModeSetting.getValue();
        if (mode == null) mode = BLOCK_NONE;

        if (BLOCK_REUSE.equals(mode) || BLOCK_BLINK.equals(mode)) {
            sendReleaseUseItem();
            releasedUseItem = true;
        } else if (BLOCK_SWITCH.equals(mode)) {
            originalSlot = player.inventory.currentItem;
            sendSlot((originalSlot + 1) % 9);
            switchedSlot = true;
        } else if (BLOCK_INTERACT.equals(mode)) {
            originalSlot = player.inventory.currentItem;
            pendingInteract = true;
        }
    }

    private boolean needsInputWrapper() {
        return blockingSetting.getValue() || consumeSetting.getValue()
                || bowSetting.getValue() || sneakingSetting.getValue();
    }

    private boolean shouldToggleBlock(EntityPlayerSP player) {
        return isUsingSword(player) && player.movementInput != null && isMoving(player);
    }

    private boolean isUsingSword(EntityPlayerSP player) {
        if (!player.isUsingItem() || player.isRiding()) return false;
        ItemStack held = player.getCurrentEquippedItem();
        return held != null && held.getItem() instanceof ItemSword;
    }

    private boolean isConsuming(EntityPlayerSP player) {
        if (!player.isUsingItem() || player.isRiding()) return false;
        ItemStack held = player.getCurrentEquippedItem();
        if (held == null) return false;
        Item item = held.getItem();
        return item instanceof ItemFood || item instanceof ItemPotion || item instanceof ItemBucketMilk;
    }

    private boolean isDrawingBow(EntityPlayerSP player) {
        if (!player.isUsingItem() || player.isRiding()) return false;
        ItemStack held = player.getCurrentEquippedItem();
        return held != null && held.getItem() instanceof ItemBow;
    }

    private static boolean isMoving(EntityPlayerSP player) {
        return player.moveForward != 0.0F || player.moveStrafing != 0.0F;
    }

    private void applySoulSand(EntityPlayerSP player) {
        if (!soulsandSetting.getValue() || !player.onGround) return;
        if (!isOnSoulSand(player)) return;
        double factor = soulsandMultiplierSetting.getValue() / VANILLA_SOUL_SAND;
        player.motionX *= factor;
        player.motionZ *= factor;
    }

    private void applySlowness(EntityPlayerSP player) {
        if (!slownessSetting.getValue()) return;
        double perLevel = slownessMultiplierSetting.getValue();
        if (perLevel <= 0.0D) return;

        PotionEffect effect = player.getActivePotionEffect(Potion.moveSlowdown);
        if (effect == null) return;
        double reduction = perLevel * (effect.getAmplifier() + 1);
        if (reduction >= 0.95D) reduction = 0.95D;
        double factor = 1.0D / (1.0D - reduction);
        player.motionX *= factor;
        player.motionZ *= factor;
    }

    private boolean isOnSoulSand(EntityPlayer player) {
        double y = player.getEntityBoundingBox().minY - 0.1D;
        BlockPos below = new BlockPos(player.posX, y, player.posZ);
        Block block = mc.theWorld.getBlockState(below).getBlock();
        return block == Blocks.soul_sand;
    }

    private void sendReleaseUseItem() {
        if (mc.getNetHandler() == null) return;
        mc.getNetHandler().addToSendQueue(new C07PacketPlayerDigging(
                C07PacketPlayerDigging.Action.RELEASE_USE_ITEM, BlockPos.ORIGIN, EnumFacing.DOWN));
    }

    private void sendBlockPlacement(EntityPlayerSP player) {
        if (mc.getNetHandler() == null) return;
        ItemStack held = player.getCurrentEquippedItem();
        if (held != null) mc.getNetHandler().addToSendQueue(new C08PacketPlayerBlockPlacement(held));
    }

    private void sendSlot(int slot) {
        if (mc.getNetHandler() == null) return;
        mc.getNetHandler().addToSendQueue(new C09PacketHeldItemChange(slot));
    }

    @Override
    public String getTag() {
        return blockingModeSetting.getValue();
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
        MovementInputStack.uninstall("NoSlowdown");
        releasedUseItem = false;
        switchedSlot = false;
        pendingInteract = false;
    }

    /**
     * Cancels the vanilla 0.2 item-use multiplier by pre-scaling the sampled input, and raises
     * sneak input to the configured minimum multiplier. All values are applied only while the
     * matching 0.43.0 tree is enabled.
     */
    private static final class NoSlowdownInput extends MovementInput {

        private final MovementInput delegate;
        private final NoSlowdown module;

        private NoSlowdownInput(MovementInput delegate, NoSlowdown module) {
            this.delegate = delegate;
            this.module = module;
        }

        @Override
        public void updatePlayerMoveState() {
            delegate.updatePlayerMoveState();
            moveForward = delegate.moveForward;
            moveStrafe = delegate.moveStrafe;
            jump = delegate.jump;
            sneak = delegate.sneak;

            EntityPlayerSP player = Minecraft.getMinecraft().thePlayer;
            if (player == null || !module.isEnabled()) return;

            float forward = 1.0F;
            float strafe = 1.0F;
            boolean boostItem = false;

            if (module.isUsingSword(player) && module.blockingSetting.getValue()) {
                // Only Slow On Server Side leaves vanilla's client-side slowdown in place.
                if (!module.onlySlowOnServerSideSetting.getValue()) {
                    forward = (float) module.blockingForwardSetting.getValue();
                    strafe = (float) module.blockingSidewaysSetting.getValue();
                    boostItem = true;
                }
            } else if (module.isConsuming(player) && module.consumeSetting.getValue()) {
                forward = (float) module.consumeForwardSetting.getValue();
                strafe = (float) module.consumeSidewaysSetting.getValue();
                boostItem = true;
                if (CONSUME_JUMP.equals(module.consumeModeSetting.getValue()) && module.isMoving(player)) {
                    jump = true;
                }
            } else if (module.isDrawingBow(player) && module.bowSetting.getValue()) {
                forward = (float) module.bowForwardSetting.getValue();
                strafe = (float) module.bowSidewaysSetting.getValue();
                boostItem = true;
            }

            // The item-use multiplier is applied after this method by EntityPlayerSP. Do not
            // touch the input when no tree handles the item, or the 5x pre-scale would turn
            // every normal walk into a sprint.
            if (boostItem) {
                moveForward *= forward / VANILLA_ITEM_SLOWDOWN;
                moveStrafe *= strafe / VANILLA_ITEM_SLOWDOWN;
            }

            if (module.sneakingSetting.getValue() && delegate.sneak) {
                float sneakBoost = (float) module.sneakMultiplierSetting.getValue() / VANILLA_SNEAK_SLOWDOWN;
                moveForward *= sneakBoost;
                moveStrafe *= sneakBoost;
            }
        }
    }
}
