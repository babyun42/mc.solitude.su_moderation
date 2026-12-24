package su.solitude.moderation;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.resources.Identifier;

/** A single rounded lens. Only the render thread touches the snapshot or the GPU. */
public final class GlassSurface implements GuiElementRenderState {
    private static final Identifier SHADER = Identifier.fromNamespaceAndPath("solitude_moderation", "core/glass");
    private static final RenderPipeline PIPELINE = RenderPipeline.builder(RenderPipelines.GUI_TEXTURED_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("solitude_moderation", "pipeline/glass"))
            .withVertexShader(SHADER).withFragmentShader(SHADER)
            .withVertexBinding(0, VertexFormat.builder(0)
                    .addAttribute("Position", GpuFormat.RGB32_FLOAT).addAttribute("Color", GpuFormat.RGBA8_UNORM)
                    .addAttribute("UV0", GpuFormat.RG32_FLOAT).addAttribute("UV1", GpuFormat.RG16_SINT)
                    .addAttribute("UV2", GpuFormat.RG16_SINT).addAttribute("UV3", GpuFormat.RG32_FLOAT)
                    .addAttribute("LineWidth", GpuFormat.R32_FLOAT).build())
            .build();
    private static final int PAD = 8;
    private static TextureTarget snapshot;
    private static TextureSetup texture;
    private static volatile boolean unavailable;
    private static int idle;

    static void register() { RenderPipelines.registerOptional(PIPELINE); }
    static boolean available() { return !unavailable; }

    public static void beginFrame() {
        texture = null;
        if (snapshot != null && ++idle > 120) release();
    }

    public static void release() {
        if (snapshot != null) snapshot.destroyBuffers();
        snapshot = null;
        texture = null;
    }

    private static void prepare() {
        if (texture != null || unavailable) return;
        try {
            if (RenderSystem.getCompiledPipelineNullable(PIPELINE) == null) throw new IllegalStateException("Glass shader unavailable");
            var source = Minecraft.getInstance().gameRenderer.mainRenderTarget();
            var format = source.getColorTexture().getFormat();
            if (snapshot == null || snapshot.width != source.width || snapshot.height != source.height
                    || snapshot.getColorTexture().getFormat() != format) {
                release();
                snapshot = new TextureTarget("Solitude glass", source.width, source.height, format, null);
            }
            snapshot.copyColorFrom(source);
            texture = TextureSetup.singleTexture(snapshot.getColorTextureView(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
            idle = 0;
        } catch (RuntimeException error) {
            unavailable = true;
            release();
            SolitudeModeration.LOGGER.warn("Glass renderer unavailable, using classic controls", error);
        }
    }

    enum Finish { GLASS, ACCENT, FIELD, TRACK, THUMB, ALERT, TOOLTIP, INK }
    final float x, y, w, h, radius;
    final float hover;
    private final int color;
    private final UiTheme theme;
    private final Finish finish;
    private final ScreenRectangle clip, bounds;
    private GlassSurface neighbor;
    private float tension;
    private float bridgeOffset;

    GlassSurface(GuiGraphicsExtractor graphics, UiTheme theme, float left, float top, float width, float height,
                 float radius, int rgb, float alpha, Finish finish, float hover) {
        this.theme = theme;
        w = width * .5f;
        h = height * .5f;
        x = left + w;
        y = top + h;
        this.radius = Math.min(Math.min(w, h), radius);
        this.hover = hover;
        this.finish = finish;
        color = Math.round(255 * Math.clamp(alpha, 0, 1)) << 24 | rgb & 0xFFFFFF;
        clip = graphics.scissorStack.peek();
        var rect = new ScreenRectangle((int)Math.floor(left) - PAD, (int)Math.floor(top) - PAD,
                (int)Math.ceil(width) + 2 * PAD + 1, (int)Math.ceil(height) + 2 * PAD + 1);
        bounds = clip == null ? rect : rect.intersection(clip);
        graphics.guiRenderState.addGuiElement(this);
    }

    float gap(GlassSurface b) {
        float dx = Math.abs(x - b.x) - w - b.w, dy = Math.abs(y - b.y) - h - b.h;
        return (float)Math.hypot(Math.max(0, dx), Math.max(0, dy)) + Math.min(Math.max(dx, dy), 0);
    }

    float distanceTo(float px, float py) {
        float dx = Math.abs(x - px) - w + radius, dy = Math.abs(y - py) - h + radius;
        return Math.max(0, (float)Math.hypot(Math.max(0, dx), Math.max(0, dy)) - radius);
    }

    // Both halves use the same displacement along the overlapping edges. The
    // perpendicular coordinate stays halfway across the gap, even near a corner.
    void join(GlassSurface b, float amount, int mouseX, int mouseY) {
        float distance = gap(b);
        if (!theme.motion() || theme.attraction() == 0 || distance >= 15 || distance <= -6 || amount <= 0) return;
        float k = Math.min(21, 18 * theme.attraction() / 100f * amount * Math.clamp((15 - distance) / 8, 0, 1));
        if (k < .1f) return;
        neighbor = b;
        b.neighbor = this;
        tension = k;
        b.tension = -k;
        if (mouseX < 0 || mouseY < 0) return;
        float left = Math.max(x-w, b.x-b.w), right = Math.min(x+w, b.x+b.w);
        float top = Math.max(y-h, b.y-b.h), bottom = Math.min(y+h, b.y+b.h);
        boolean alongX = right-left >= bottom-top;
        float low = alongX ? left : top, high = alongX ? right : bottom;
        if (low < high) {
            float cursor = Math.clamp(alongX ? mouseX : mouseY, low, high);
            bridgeOffset = b.bridgeOffset = cursor - (low+high)*.5f;
        }
    }

    @Override public RenderPipeline pipeline() {
        prepare();
        return unavailable ? RenderPipelines.GUI : PIPELINE;
    }

    @Override public TextureSetup textureSetup() {
        prepare();
        return unavailable ? TextureSetup.noTexture() : texture;
    }

    @Override public ScreenRectangle scissorArea() { return clip; }
    @Override public ScreenRectangle bounds() { return bounds; }

    @Override public void buildVertices(VertexConsumer out) {
        if (unavailable) {
            int flat = (color & 0xFF000000) | 0x243650;
            out.addVertex(x-w,y-h,0).setColor(flat);
            out.addVertex(x-w,y+h,0).setColor(flat);
            out.addVertex(x+w,y+h,0).setColor(flat);
            out.addVertex(x+w,y-h,0).setColor(flat);
            return;
        }
        vertex(out, -1, -1);
        vertex(out, -1, 1);
        vertex(out, 1, 1);
        vertex(out, 1, -1);
    }

    private void vertex(VertexConsumer out, int sx, int sy) {
        float u = sx * (w + PAD), v = sy * (h + PAD);
        GlassSurface b = neighbor == null ? this : neighbor;
        // Two exactly representable 24-bit integers. See glass.vsh for the matching layout.
        int optics = theme.blur() | theme.refraction() << 8 | theme.density() << 16;
        int shape = finish.ordinal() | Math.round(hover * 31) << 3 | (128 + Math.round(tension * 6)) << 8 | Math.round(b.radius * 8) << 16;
        out.addVertex(x + u, y + v, radius).setColor(color).setUv(u, v)
                .setUv1(Math.round((b.x - x) * 16), Math.round((b.y - y) * 16))
                .setUv2(Math.round(b.w * 16), Math.round(b.h * 16)).setUv3(optics, shape)
                .setLineWidth(bridgeOffset);
    }
}
