package com.twocrit;

import com.twocrit.alt.AltMenuHook;
import com.twocrit.alt.AltStore;
import com.twocrit.command.CommandManager;
import com.twocrit.config.ConfigManager;
import com.twocrit.gui.ClickGUI;
import com.twocrit.hud.HudEditOverlay;
import com.twocrit.hud.HudManager;
import com.twocrit.module.HUD;
import com.twocrit.module.Module;
import com.twocrit.module.ModuleManager;
import com.twocrit.util.FallDistanceTracker;
import com.twocrit.util.Friends;
import com.twocrit.util.PacketHoldCoordinator;
import com.twocrit.util.InventoryStateTracker;
import com.twocrit.util.MovementInputStack;
import com.twocrit.util.MotionArbiter;
import com.twocrit.util.PacketBus;
import com.twocrit.util.RotationManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.lwjgl.input.Keyboard;

@Mod(modid = TwoCrit.MODID, name = TwoCrit.NAME, version = TwoCrit.VERSION)
public class TwoCrit {

    public static final String MODID = "twocrit";
    public static final String NAME = "TwoCrit";
    public static final String VERSION = "0.4-beta";

    public static TwoCrit INSTANCE;

    public ModuleManager moduleManager;
    public ConfigManager configManager;
    public ClickGUI clickGui;
    public CommandManager commandManager;
    public HudManager hudManager;
    public HudEditOverlay hudEditOverlay;

    public final KeyBinding clickGuiKey = new KeyBinding("ClickGUI", Keyboard.KEY_K, "TwoCrit");

    private final Minecraft mc = Minecraft.getMinecraft();

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        INSTANCE = this;
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        net.minecraftforge.fml.client.registry.ClientRegistry.registerKeyBinding(clickGuiKey);
        MinecraftForge.EVENT_BUS.register(this);
        MovementInputStack.init();
        MotionArbiter.init();
        PacketBus.init();
        PacketHoldCoordinator.init();
        RotationManager.init();
        InventoryStateTracker.init();
        FallDistanceTracker.init();
        moduleManager = new ModuleManager();
        clickGui = new ClickGUI();
        commandManager = new CommandManager();
        hudManager = new HudManager();
        hudEditOverlay = new HudEditOverlay(hudManager);
        configManager = new ConfigManager();
        configManager.load(moduleManager, hudManager);
        Friends.load();
        AltStore.load();
        new AltMenuHook();
    }

    public static void scheduleSave() {
        if (INSTANCE != null) INSTANCE.saveConfig();
    }

    public void saveConfig() {
        if (configManager != null && moduleManager != null) {
            configManager.save(moduleManager, hudManager);
        }
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (clickGuiKey.isPressed()) {
            if (mc.currentScreen != null && mc.currentScreen instanceof ClickGUI) {
                mc.displayGuiScreen(null);
            } else if (mc.currentScreen == null) {
                mc.displayGuiScreen(clickGui);
            }
        }
        updateModuleKeys();
        applyAccent();
    }

    /** The HUD colour widget is the accent source; rainbow mode keeps overriding it. */
    private void applyAccent() {
        if (CommandManager.rainbow) return;
        Module hudModule = moduleManager.getModule("HUD");
        if (hudModule instanceof HUD) ((HUD) hudModule).applyAccent();
    }

    private void updateModuleKeys() {
        boolean guiOpen = mc.currentScreen != null;
        for (Module module : moduleManager.getModules()) {
            int key = module.getKey();
            boolean down = key > 0 && key < 256 && Keyboard.isKeyDown(key);
            boolean wasDown = module.isBindDown();
            module.setBindDown(down);

            if (module.isHoldBind()) {
                // Hold binds follow the key exactly, including when the GUI has focus.
                boolean shouldEnable = !guiOpen && down;
                if (module.isEnabled() != shouldEnable) module.setEnabled(shouldEnable);
                continue;
            }

            if (!guiOpen && down && !wasDown) {
                module.toggle();
            }
        }
    }

    /**
     * Draws the HUD on the post pass of the text layer. A handler on the base event is also
     * called for its Pre event, which drew the whole HUD twice a frame: every background
     * plate was laid down twice and anything that fades was blended twice.
     */
    @SubscribeEvent
    public void onRender(RenderGameOverlayEvent.Post event) {
        if (event.type != RenderGameOverlayEvent.ElementType.TEXT) return;

        Module hudModule = moduleManager.getModule("HUD");
        if (hudModule == null || !hudModule.isEnabled()) return;
        // Any screen covers the game, and the F3 debug overlay uses the same screen space as
        // the HUD, so the rows must not draw over either. The chat is the one exception in
        // practice: HudEditOverlay redraws every row there for on-canvas editing.
        if (mc.currentScreen != null || mc.gameSettings.showDebugInfo) return;
        hudManager.render();
    }
}