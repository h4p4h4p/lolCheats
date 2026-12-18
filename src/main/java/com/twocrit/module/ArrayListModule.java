package com.twocrit.module;

import com.twocrit.TwoCrit;
import com.twocrit.gui.Theme;
import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.util.DumbNames;
import com.twocrit.util.NameFormat;
import com.twocrit.util.RenderUtil;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * The enabled-module list. The module owns the rows, the filters and the fade; the
 * {@code ArrayListHudElement} owns where the list sits on screen and how large it is drawn,
 * exactly like the TargetInfo panel.
 */
public class ArrayListModule extends Module {

    private static final int LINE_GAP = 1;
    /** Short enough that a toggle still feels instant, long enough to read as motion. */
    private static final float FADE_SECONDS = 0.18F;
    /** How far a row travels while fading in or out, in scaled pixels. */
    private static final float SLIDE_PIXELS = 4.0F;

    private final BooleanSetting hideTagsSetting = new BooleanSetting("Hide Tags", false);
    private static final String SEP_SPACE = "Space";
    private static final String SEP_DASH = "Dash";
    private static final String SEP_SLASH = "Slash";
    private static final String SEP_DOUBLE_SLASH = "Double Slash";
    private static final String SEP_PIPE = "Pipe";
    private static final String SEP_BRACKET = "Bracket";

    private final ModeSetting separatorSetting = new ModeSetting("Separator",
            new String[]{SEP_SPACE, SEP_DASH, SEP_SLASH, SEP_DOUBLE_SLASH, SEP_PIPE,
                    SEP_BRACKET}, 0);
    private final BooleanSetting hideVisualsModulesSetting =
            new BooleanSetting("Hide Visuals Modules", false);
    private final BooleanSetting hidePlayerModulesSetting =
            new BooleanSetting("Hide Player Modules", false);
    private final BooleanSetting dumbNamesSetting =
            new BooleanSetting("Dumb Names", "DumbNames", false);

    /** Rows and their measured width, rebuilt once a tick instead of once per read. */
    private List<Row> cachedRows;

    /**
     * Per-module fade, 0 to 1. Entries outlive the enabled list so a module that just went off
     * can fade out; the rows pass drops them once they reach zero.
     */
    private final Map<Module, Float> progress = new IdentityHashMap<Module, Float>();
    private long lastFrameNanos;

    public ArrayListModule() {
        super("Array List", Category.VISUALS);
        settings.add(hideTagsSetting);
        settings.add(separatorSetting);
        settings.add(hideVisualsModulesSetting);
        settings.add(hidePlayerModulesSetting);
        settings.add(dumbNamesSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        cachedRows = null;
    }

    /** Drawn width of the widest row, including rows that are still fading out. */
    public int getListWidth() {
        int width = 0;
        for (Row row : rows()) width = Math.max(width, row.width);
        return width;
    }

    /** Drawn height of the whole list, including rows that are still fading out. */
    public int getListHeight() {
        return rows().size() * (RenderUtil.getGuiTextHeightInt() + LINE_GAP);
    }

    /** Draws the list with its right edge on {@code left + width} and its top on {@code top}. */
    public void renderList(int left, int top) {
        if (!isEnabled()) return;
        List<Row> rows = rows();
        if (rows.isEmpty()) return;
        updateAnimations();

        int width = getListWidth();
        int lineHeight = RenderUtil.getGuiTextHeightInt() + LINE_GAP;
        float y = top;
        for (Row row : rows) {
            float visible = progressOf(row.module);
            if (visible > 0.001F) {
                // Rows are right-aligned; a new one slides in from the right edge.
                float slide = (1.0F - visible) * SLIDE_PIXELS;
                float rowX = left + width - row.width + slide;
                RenderUtil.drawGuiStringShadow(row.name, rowX, y,
                        RenderUtil.withAlpha(Theme.ACCENT, visible));
                if (row.suffixWidth > 0) {
                    RenderUtil.drawGuiStringShadow(row.suffix, rowX + row.nameWidth, y,
                            RenderUtil.withAlpha(Theme.TEXT_GRAY, visible));
                }
            }
            y += lineHeight;
        }
    }

    /** Moves every row toward its target opacity once per frame, not once per tick. */
    private void updateAnimations() {
        long now = System.nanoTime();
        float delta = lastFrameNanos == 0L ? 1.0F / 60.0F
                : Math.min(0.1F, (now - lastFrameNanos) / 1.0E9F);
        lastFrameNanos = now;
        float step = delta / FADE_SECONDS;

        for (Row row : rows()) {
            float current = progressOf(row.module);
            float target = row.shown ? 1.0F : 0.0F;
            if (current < target) current = Math.min(target, current + step);
            else if (current > target) current = Math.max(target, current - step);

            if (current <= 0.0F && !row.shown) progress.remove(row.module);
            else progress.put(row.module, current);
        }
    }

    private float progressOf(Module module) {
        Float value = progress.get(module);
        return value == null ? 0.0F : value;
    }

    private List<Row> rows() {
        if (cachedRows != null) return cachedRows;
        if (TwoCrit.INSTANCE == null || TwoCrit.INSTANCE.moduleManager == null) {
            return Collections.emptyList();
        }
        boolean hideTags = hideTagsSetting.getValue();
        boolean hideVisuals = hideVisualsModulesSetting.getValue();
        boolean hidePlayer = hidePlayerModulesSetting.getValue();
        boolean dumbNames = dumbNamesSetting.getValue();
        List<Row> rows = new ArrayList<Row>();
        for (Module module : TwoCrit.INSTANCE.moduleManager.getModules()) {
            if (hideVisuals && module.getCategory() == Category.VISUALS) continue;
            if (hidePlayer && module.getCategory() == Category.PLAYER) continue;
            boolean shown = module.isEnabled();
            // A row that is fading out is kept until its progress reaches zero.
            if (!shown && !progress.containsKey(module)) continue;
            String tag = hideTags ? null : module.getTag();
            String name = dumbNames ? DumbNames.of(module.getName())
                    : NameFormat.moduleSpaced(module);
            rows.add(new Row(module, name, tagText(separatorText(), tag), shown));
        }
        // Widest first, and equal widths keep registration order (stable sort).
        rows.sort((a, b) -> Integer.compare(b.width, a.width));
        List<Row> built = Collections.unmodifiableList(rows);
        cachedRows = built;
        return built;
    }

    /** The separator picker's text, before the tag. Space adds nothing of its own. */
    private String separatorText() {
        String mode = separatorSetting.getValue();
        if (SEP_DASH.equals(mode)) return " -";
        if (SEP_SLASH.equals(mode)) return " /";
        if (SEP_DOUBLE_SLASH.equals(mode)) return " //";
        if (SEP_PIPE.equals(mode)) return " |";
        if (SEP_BRACKET.equals(mode)) return " [";
        return "";
    }

    /**
     * The text between the module name and its tag. One space always sits between the separator
     * and the tag, so the presets read "Aura Tag", "Aura - Tag", "Aura // Tag" and so on. A
     * trailing opening bracket is closed after the tag instead.
     */
    private static String tagText(String separator, String tag) {
        if (tag == null || tag.isEmpty()) return "";
        char close = closingBracket(separator);
        if (close != 0) {
            return tag.charAt(tag.length() - 1) == close
                    ? separator + tag : separator + tag + close;
        }
        return separator + " " + tag;
    }

    private static char closingBracket(String separator) {
        if (separator.isEmpty()) return 0;
        switch (separator.charAt(separator.length() - 1)) {
            case '[':
                return ']';
            case '(':
                return ')';
            case '{':
                return '}';
            case '<':
                return '>';
            default:
                return 0;
        }
    }

    private static final class Row {
        private final Module module;
        private final String name;
        private final String suffix;
        private final boolean shown;
        // Measured when the tick cache is built, so a frame never scans a row's text again.
        private final int nameWidth;
        private final int suffixWidth;
        private final int width;

        private Row(Module module, String name, String suffix, boolean shown) {
            this.module = module;
            this.name = name;
            this.suffix = suffix;
            this.shown = shown;
            this.nameWidth = RenderUtil.getGuiTextWidthInt(name);
            this.suffixWidth = RenderUtil.getGuiTextWidthInt(suffix);
            this.width = nameWidth + suffixWidth;
        }
    }

    @Override
    public void onEnable() {
    }

    @Override
    public void onDisable() {
        cachedRows = null;
        progress.clear();
        lastFrameNanos = 0L;
    }
}
