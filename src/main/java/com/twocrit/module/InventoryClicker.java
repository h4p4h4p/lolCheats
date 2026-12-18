package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.RangeSetting;
import com.twocrit.settings.SliderSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiChest;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.gui.inventory.GuiInventory;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.ContainerChest;
import net.minecraft.inventory.Slot;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.Display;

/**
 * Repeats a left click on the slot under the cursor while the player holds the left mouse
 * button in an inventory or a chest menu.
 *
 * <p>Vanilla treats a held button in a container as one click, so buying many items means
 * clicking again and again. This module sends one window click per tick at the chosen CPS.
 * A Bedwars shop is a chest GUI, so the click lands on the shop item; the player inventory is
 * supported too. Clicks are skipped while a stack sits on the cursor, because a window click
 * would place that stack instead of buying. Quick Move, or a held Shift key, sends shift
 * clicks so a shop can sell a whole stack at once.</p>
 */
public class InventoryClicker extends Module {

    /** A client tick is 50 ms, so 20 CPS is exactly one click per tick. */
    private static final double CPS_PER_TICK = 20.0D;

    private final SliderSetting delaySetting =
            new SliderSetting("Delay (ms)", "Delay", 100, 0, 1000, 10);
    private final RangeSetting cpsSetting = new RangeSetting("CPS", 10, 12, 1, 20, 1);
    private final BooleanSetting quickMoveSetting =
            new BooleanSetting("Quick Move", false);

    private final Minecraft mc = Minecraft.getMinecraft();
    private boolean wasDown;
    private long pressTime;
    private int pressTick = -1;
    private double clickBudget = 1.0D;

    public InventoryClicker() {
        super("InventoryClicker", Category.PLAYER);
        settings.add(delaySetting);
        settings.add(cpsSetting);
        settings.add(quickMoveSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;
        if (mc.thePlayer == null || mc.theWorld == null || mc.playerController == null
                || !(mc.currentScreen instanceof GuiContainer) || !Display.isActive()) {
            reset();
            return;
        }

        GuiContainer gui = (GuiContainer) mc.currentScreen;
        int[] origin = guiOrigin(gui);
        if (origin == null) {
            reset();
            return;
        }

        boolean down = Mouse.isButtonDown(0);
        long now = System.currentTimeMillis();
        if (down && !wasDown) {
            pressTime = now;
            pressTick = mc.thePlayer.ticksExisted;
            clickBudget = 1.0D;
        }
        wasDown = down;

        if (!down) {
            clickBudget = 1.0D;
            pressTime = 0L;
            pressTick = -1;
            return;
        }

        // The bank only reaches one click. A GUI accepts one click per tick, and a larger
        // bank would fire a burst after a gate held the click.
        clickBudget = Math.min(1.0D, clickBudget + cpsSetting.random() / CPS_PER_TICK);
        if (now - pressTime < (long) delaySetting.getValue()) return;
        if (clickBudget < 1.0D) return;
        // The physical press is handled by vanilla in this same tick. A second click here
        // would buy twice on the first press when the delay is zero.
        if (mc.thePlayer.ticksExisted == pressTick) return;
        if (mc.thePlayer.openContainer != gui.inventorySlots) return;
        if (mc.thePlayer.isDead || mc.thePlayer.inventory.getItemStack() != null) return;

        int mouseX = Mouse.getX() * gui.width / mc.displayWidth;
        int mouseY = gui.height - Mouse.getY() * gui.height / mc.displayHeight - 1;
        Slot slot = slotAt(gui, origin[0], origin[1], mouseX, mouseY);
        // An empty slot has nothing to buy or move; sending the click would only add packets.
        if (slot == null || slot.getStack() == null) return;

        boolean quickMove = quickMoveSetting.getValue() || GuiScreen.isShiftKeyDown();
        mc.playerController.windowClick(gui.inventorySlots.windowId, slot.slotNumber, 0,
                quickMove ? 1 : 0, mc.thePlayer);
        clickBudget -= 1.0D;
    }

    /**
     * Top-left corner of the GUI. Only chest menus and the player inventory are handled: a
     * chest's height follows its row count, and the player inventory is the fixed 176x166
     * screen. Other containers have their own sizes, so a guessed corner would click the
     * wrong slot.
     */
    private int[] guiOrigin(GuiContainer gui) {
        int width = 176;
        int height;
        if (gui instanceof GuiChest) {
            Container container = gui.inventorySlots;
            if (!(container instanceof ContainerChest)) return null;
            int rows = ((ContainerChest) container).getLowerChestInventory()
                    .getSizeInventory() / 9;
            if (rows <= 0) return null;
            // GuiChest uses 222 for six rows and removes 18 for each missing row.
            height = 222 - 108 + rows * 18;
        } else if (gui instanceof GuiInventory) {
            height = 166;
        } else {
            return null;
        }
        return new int[]{(gui.width - width) / 2, (gui.height - height) / 2};
    }

    /** The hovered slot, with the same one-pixel tolerance as GuiContainer. */
    private static Slot slotAt(GuiContainer gui, int guiLeft, int guiTop,
                               int mouseX, int mouseY) {
        for (Slot slot : gui.inventorySlots.inventorySlots) {
            int x = guiLeft + slot.xDisplayPosition;
            int y = guiTop + slot.yDisplayPosition;
            if (mouseX >= x - 1 && mouseX < x + 17
                    && mouseY >= y - 1 && mouseY < y + 17) {
                return slot;
            }
        }
        return null;
    }

    private void reset() {
        wasDown = false;
        pressTime = 0L;
        pressTick = -1;
        clickBudget = 1.0D;
    }

    @Override
    public String getTag() {
        long low = Math.round(cpsSetting.getLow());
        long high = Math.round(cpsSetting.getHigh());
        return low == high ? low + " CPS" : low + "-" + high + " CPS";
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
