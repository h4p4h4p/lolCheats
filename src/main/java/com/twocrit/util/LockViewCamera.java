package com.twocrit.util;

import net.minecraft.client.Minecraft;
import net.minecraft.util.MouseHelper;
import net.minecraft.util.Timer;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

/**
 * The Lock View camera: one mouse helper replaces vanilla's while a module holds the view.
 *
 * <p>Vanilla samples the mouse and applies the delta in {@link MouseHelper#mouseXYChange()},
 * once per rendered frame, before the world is drawn. A module that sets the player's rotation
 * at the end of the frame is therefore one frame late. Holding the camera here applies the aim
 * at the same point the mouse is sampled, so the frame about to be rendered, the entity
 * renderer and the look angle all see the same value. The physical mouse delta is dropped for
 * the frames the hold owns, so moving the mouse cannot pull the view off the target.</p>
 *
 * <p>Only one module holds the camera at a time; the most recent hold wins, and a release only
 * takes effect for the module that owns it. The replacement is undone only while it is still
 * the installed helper, so a helper another module layered on top keeps working.</p>
 */
public final class LockViewCamera {

    /** Applies one frame's rotation, in the place where vanilla applies the mouse delta. */
    public interface Aim {
        /** @return true when this frame's camera was set and the mouse delta must be dropped */
        boolean apply(float partialTicks);
    }

    private static final Minecraft mc = Minecraft.getMinecraft();

    private static Aim active;
    private static MouseHelper saved;
    private static Helper helper;
    private static Timer clientTimer;

    private LockViewCamera() {
    }

    /** Takes the camera for {@code aim}; every frame it is asked for the rotation to show. */
    public static void hold(Aim aim) {
        if (aim == null) return;
        active = aim;
        MouseHelper current = mc.mouseHelper;
        if (current == null) return;
        if (helper == null) {
            saved = current;
            helper = new Helper(current);
        }
        // Reinstall only over the helper this hold replaced. If another module has wrapped
        // ours, it is still in that chain and must not be pulled out from under it.
        if (mc.mouseHelper == saved) {
            mc.mouseHelper = helper;
        }
    }

    /** Releases the camera if {@code aim} still owns it. */
    public static void release(Aim aim) {
        if (aim == null || active != aim) return;
        active = null;
        if (helper == null) return;
        if (mc.mouseHelper == helper) {
            mc.mouseHelper = saved;
        }
        helper = null;
        saved = null;
    }

    /** Minecraft.timer is private; accept both the MCP and SRG field names. */
    private static float renderPartialTicks() {
        if (clientTimer == null) {
            clientTimer = ReflectionHelper.getPrivateValue(Minecraft.class, mc,
                    "timer", "field_71428_T");
        }
        return clientTimer == null ? 1.0F : clientTimer.renderPartialTicks;
    }

    private static final class Helper extends MouseHelper {

        private final MouseHelper delegate;

        private Helper(MouseHelper delegate) {
            this.delegate = delegate;
        }

        @Override
        public void mouseXYChange() {
            delegate.mouseXYChange();
            deltaX = delegate.deltaX;
            deltaY = delegate.deltaY;
            Aim aim = active;
            if (aim == null || !aim.apply(renderPartialTicks())) return;
            // The camera was moved directly; applying the physical delta as well would pull
            // the view back off the target.
            deltaX = 0;
            deltaY = 0;
        }

        @Override
        public void grabMouseCursor() {
            delegate.grabMouseCursor();
            deltaX = 0;
            deltaY = 0;
        }

        @Override
        public void ungrabMouseCursor() {
            delegate.ungrabMouseCursor();
        }
    }
}
