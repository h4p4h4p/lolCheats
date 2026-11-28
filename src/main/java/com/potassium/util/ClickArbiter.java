package com.potassium.util;

import net.minecraft.client.Minecraft;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

import java.lang.reflect.Field;

/**
 * The right-click side of {@link ClickState}.
 *
 * <p>Two modules that both emit their own right click used to fire in the same tick: FastPlace
 * and Scaffold, or RightClicker and Scaffold, each believed the tick was free because nothing
 * recorded <em>who</em> used it. The second click was then either swallowed by the server's
 * use-item cooldown or, worse, placed a block somewhere the first module had not aimed at.</p>
 *
 * <p>Now one claim owns the tick's use. The lower priority number wins, so Scaffold's placement
 * always gets the tick it solved for, and a module that loses the claim simply skips its click
 * instead of duplicating it. The vanilla cooldown pin lives here too, so "the player's own held
 * right click must not place beside ours" is one rule in one place rather than Scaffold's
 * private field.</p>
 */
public final class ClickArbiter {

    /** Bridging is the click that must not be lost: it places where the player is walking. */
    public static final int PRIORITY_SCAFFOLD = 0;
    public static final int PRIORITY_FAST_PLACE = 1;
    public static final int PRIORITY_RIGHT_CLICKER = 2;
    /** Item use that is not a click emitter, such as LeftClicker's block hit. */
    public static final int PRIORITY_ITEM_USE = 3;

    private static int tick = -1;
    private static String owner;
    private static int ownerPriority = Integer.MAX_VALUE;
    private static Field rightClickDelayField;

    private ClickArbiter() {
    }

    /**
     * Claims this tick's use click for {@code source}.
     *
     * @return true when the caller may click; false when another module already owns the tick
     *         or an attack is going out on it
     */
    public static boolean tryUse(String source, int priority, int tick) {
        if (!ClickState.canUse(tick)) return false;
        if (tick != ClickArbiter.tick) {
            ClickArbiter.tick = tick;
            owner = null;
            ownerPriority = Integer.MAX_VALUE;
        }
        if (owner != null && ownerPriority <= priority) return false;
        owner = source;
        ownerPriority = priority;
        ClickState.markUse(tick);
        return true;
    }

    /** True when some module already owns this tick's use click. */
    public static boolean claimed(int tick) {
        return tick == ClickArbiter.tick && owner != null;
    }

    /** The module that owns this tick's use click, or null. */
    public static String owner() {
        return tick == ClickArbiter.tick ? owner : null;
    }

    /**
     * Pins vanilla's right-click cooldown above zero, so its own held-use path never runs a
     * second placement beside the module's click. The value is rewritten every tick because
     * the client decrements it.
     */
    public static void pinVanillaDelay(int delay) {
        if (rightClickDelayField == null) {
            try {
                rightClickDelayField = ReflectionHelper.findField(Minecraft.class,
                        "rightClickDelayTimer", "field_71467_ac");
                rightClickDelayField.setAccessible(true);
            } catch (Exception ignored) {
                return;
            }
        }
        try {
            rightClickDelayField.setInt(Minecraft.getMinecraft(), delay);
        } catch (Exception ignored) {
        }
    }
}
