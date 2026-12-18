package com.twocrit.module;

import com.twocrit.gui.Theme;
import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.PacketBus;
import com.twocrit.util.RenderUtil;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.network.FMLNetworkEvent;
import org.lwjgl.opengl.GL11;

import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A live graph of the packets the client sends and receives.
 *
 * <p>Packets are counted by {@link PacketBus} listeners on the Netty thread with atomic
 * counters, so counting never touches client state from that thread. Once per client tick the
 * counters are drained into a history buffer and the graph redraws from it. The panel is a
 * normal draggable and scalable HUD element.</p>
 *
 * <p>The LAG badge appears when the server has sent nothing for a second and a half while the
 * connection is live. Keep-alives and world updates arrive more often than that on a healthy
 * connection, so a longer silence means packets are late or lost.</p>
 */
public class PacketGraph extends Module {

    private static final String SOURCE = "PacketGraph";

    /** Ten seconds at twenty ticks per second, the largest History window. */
    private static final int HISTORY_TICKS = 200;
    private static final int TICKS_PER_SECOND = 20;
    private static final int LAG_TICKS = 30;
    private static final int PANEL_WIDTH = 132;
    private static final int GRAPH_HEIGHT = 34;
    private static final int PADDING = 4;
    private static final int GAP = 3;
    private static final int INCOMING_COLOR = 0xFF3FD8E8;
    private static final int PANEL_COLOR = 0xE6111318;
    private static final int GRAPH_COLOR = 0x33000000;
    private static final int LAG_BADGE_COLOR = 0xE6D93636;

    private final BooleanSetting incomingSetting = new BooleanSetting("Incoming", true);
    private final BooleanSetting outgoingSetting = new BooleanSetting("Outgoing", true);
    private final BooleanSetting lagIndicatorSetting =
            new BooleanSetting("Lag Indicator", true);
    private final SliderSetting historySetting =
            new SliderSetting("History (s)", "History", 2.5D, 1.0D, 10.0D, 0.5D);

    private final Series inbound = new Series();
    private final Series outbound = new Series();

    /** True while the module is on; read on the Netty thread to guard the counters. */
    private volatile boolean active;
    /** Set by connection events, which can run off the client thread, and handled on tick. */
    private volatile boolean resetRequested;
    private int silentTicks;
    private double scaleMax = 1.0D;

    public PacketGraph() {
        super(SOURCE, Category.VISUALS);
        settings.add(incomingSetting);
        settings.add(outgoingSetting);
        settings.add(lagIndicatorSetting);
        settings.add(historySetting);
        MinecraftForge.EVENT_BUS.register(this);
        // Lowest priority so a packet another listener cancels is not counted.
        PacketBus.subscribe(SOURCE + ".in", PacketBus.Direction.INBOUND, -100, event -> {
            if (active && !event.isCancelled()) inbound.increment();
        });
        PacketBus.subscribe(SOURCE + ".out", PacketBus.Direction.OUTBOUND, -100, event -> {
            if (active && !event.isCancelled()) outbound.increment();
        });
    }

    @Override
    public void onEnable() {
        resetStats();
    }

    @Override
    public void onDisable() {
        resetStats();
    }

    /** Clears the counters and the graph. Runs on the client thread only. */
    private void resetStats() {
        resetRequested = false;
        active = false;
        inbound.reset();
        outbound.reset();
        silentTicks = 0;
        scaleMax = 1.0D;
        active = isEnabled();
    }

    @SubscribeEvent
    public void onConnect(FMLNetworkEvent.ClientConnectedToServerEvent event) {
        active = false;
        resetRequested = true;
    }

    @SubscribeEvent
    public void onDisconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        active = false;
        resetRequested = true;
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (resetRequested) resetStats();
        if (!isEnabled()) return;

        int inboundCount = inbound.drain();
        int outboundCount = outbound.drain();
        if (inboundCount > 0) {
            silentTicks = 0;
        } else if (PacketBus.isInstalled()) {
            silentTicks++;
        } else {
            silentTicks = 0;
        }
        updateScale();
    }

    /** Smooths the graph's top value so the line does not jump on every spike. */
    private void updateScale() {
        int window = windowTicks();
        int max = 1;
        if (incomingSetting.getValue()) max = Math.max(max, inbound.max(window));
        if (outgoingSetting.getValue()) max = Math.max(max, outbound.max(window));
        if (max >= scaleMax) {
            scaleMax = max;
        } else {
            scaleMax += (max - scaleMax) * 0.25D;
        }
        if (scaleMax < 1.0D) scaleMax = 1.0D;
    }

    /** Number of ticks shown across the graph, from the History setting. */
    private int windowTicks() {
        int ticks = (int) Math.round(historySetting.getValue() * TICKS_PER_SECOND);
        return Math.max(TICKS_PER_SECOND, Math.min(HISTORY_TICKS, ticks));
    }

    /** True when the server has gone quiet for longer than the lag limit. */
    public boolean isLagging() {
        return lagIndicatorSetting.getValue() && active && PacketBus.isInstalled()
                && silentTicks >= LAG_TICKS;
    }

    public int getPanelWidth() {
        return PANEL_WIDTH;
    }

    public int getPanelHeight() {
        return PADDING + RenderUtil.getGuiTextHeightInt() + GAP + GRAPH_HEIGHT + PADDING;
    }

    /** Draws the panel with its top-left corner at the given HUD position. */
    public void renderAt(int x, int y) {
        RenderUtil.drawRoundedRect(x, y, PANEL_WIDTH, getPanelHeight(), 3.0F, PANEL_COLOR);

        int textY = y + PADDING;
        int graphX = x + PADDING;
        int graphY = textY + RenderUtil.getGuiTextHeightInt() + GAP;
        int graphW = PANEL_WIDTH - PADDING * 2;
        RenderUtil.drawRect(graphX, graphY, graphW, GRAPH_HEIGHT, GRAPH_COLOR);

        boolean incomingVisible = incomingSetting.getValue();
        boolean outgoingVisible = outgoingSetting.getValue();
        if (incomingVisible) {
            String label = "IN " + inbound.rate() + "/s";
            RenderUtil.drawGuiStringShadow(label, graphX, textY, INCOMING_COLOR);
        }
        if (outgoingVisible) {
            String label = "OUT " + outbound.rate() + "/s";
            RenderUtil.drawGuiStringShadow(label,
                    graphX + graphW - RenderUtil.getGuiTextWidthInt(label), textY, Theme.ACCENT);
        }

        if (incomingVisible || outgoingVisible) drawGraph(graphX, graphY, graphW, GRAPH_HEIGHT);
        if (isLagging()) drawLagBadge(graphX, graphY, graphW, GRAPH_HEIGHT);
    }

    /** One batched line pass for both packet series. */
    private void drawGraph(int x, int y, int width, int height) {
        int window = windowTicks();
        if (window < 2) return;
        double max = Math.max(1.0D, scaleMax);

        RenderUtil.GlState state = RenderUtil.saveGlState();
        try {
            GlStateManager.enableBlend();
            GlStateManager.disableTexture2D();
            GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA,
                    GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0);
            GL11.glLineWidth(1.0F);

            Tessellator tessellator = Tessellator.getInstance();
            WorldRenderer wr = tessellator.getWorldRenderer();
            wr.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
            if (incomingSetting.getValue()) {
                addSeries(wr, inbound.history, window, x, y, width, height, max, INCOMING_COLOR);
            }
            if (outgoingSetting.getValue()) {
                addSeries(wr, outbound.history, window, x, y, width, height, max, Theme.ACCENT);
            }
            tessellator.draw();
        } finally {
            RenderUtil.restoreGlState(state);
        }
    }

    private static void addSeries(WorldRenderer wr, int[] history, int window,
                                  int x, int y, int width, int height, double max, int color) {
        float a = ((color >>> 24) & 0xFF) / 255.0F;
        float r = ((color >> 16) & 0xFF) / 255.0F;
        float g = ((color >> 8) & 0xFF) / 255.0F;
        float b = (color & 0xFF) / 255.0F;
        float baseY = y + height - 1.0F;
        float span = height - 2.0F;
        float prevX = 0.0F;
        float prevY = 0.0F;
        for (int i = 0; i < window; i++) {
            int value = history[window - 1 - i];
            float px = x + (width - 1) * (i / (float) (window - 1));
            float fraction = (float) Math.min(1.0D, value / max);
            float py = baseY - fraction * span;
            if (i > 0) {
                wr.pos(prevX, prevY, 0.0D).color(r, g, b, a).endVertex();
                wr.pos(px, py, 0.0D).color(r, g, b, a).endVertex();
            }
            prevX = px;
            prevY = py;
        }
    }

    private static void drawLagBadge(int graphX, int graphY, int graphW, int graphH) {
        String label = "LAG";
        int textWidth = RenderUtil.getGuiTextWidthInt(label);
        float textHeight = RenderUtil.getGuiTextHeight();
        float badgeWidth = textWidth + 8.0F;
        float badgeHeight = textHeight + 3.0F;
        float bx = graphX + (graphW - badgeWidth) * 0.5F;
        float by = graphY + (graphH - badgeHeight) * 0.5F;
        RenderUtil.drawRoundedRect(bx, by, badgeWidth, badgeHeight, 2.0F, LAG_BADGE_COLOR);
        RenderUtil.drawGuiStringBold(label, bx + 4.0F,
                by + (badgeHeight - textHeight) * 0.5F, 0xFFFFFFFF);
    }

    /**
     * One direction's packet counter and tick history. The counter is touched by the Netty
     * thread; the history is drained and read on the client thread only.
     */
    private static final class Series {

        final AtomicInteger counter = new AtomicInteger();
        final int[] history = new int[HISTORY_TICKS];

        void increment() {
            counter.incrementAndGet();
        }

        void reset() {
            counter.set(0);
            Arrays.fill(history, 0);
        }

        /** Moves this tick's count into the history and returns it. */
        int drain() {
            int value = counter.getAndSet(0);
            System.arraycopy(history, 0, history, 1, HISTORY_TICKS - 1);
            history[0] = value;
            return value;
        }

        /** Packets over the last second. */
        int rate() {
            int total = 0;
            for (int i = 0; i < TICKS_PER_SECOND; i++) total += history[i];
            return total;
        }

        int max(int window) {
            int max = 0;
            for (int i = 0; i < window; i++) max = Math.max(max, history[i]);
            return max;
        }
    }
}
