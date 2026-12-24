package su.solitude.moderation;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.resources.Identifier;

/** Flat fills and rotating shapes share one untextured quad pipeline. */
final class MaterialSurface implements GuiElementRenderState {
    private static final Identifier SHADER = Identifier.fromNamespaceAndPath("solitude_moderation", "core/material");
    private static final RenderPipeline PIPELINE = RenderPipeline.builder(RenderPipelines.GUI_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("solitude_moderation", "pipeline/material"))
            .withVertexShader(SHADER).withFragmentShader(SHADER)
            .withVertexBinding(0, VertexFormat.builder(0)
                    .addAttribute("Position", GpuFormat.RGB32_FLOAT).addAttribute("Color", GpuFormat.RGBA8_UNORM)
                    .addAttribute("UV0", GpuFormat.RG32_FLOAT).addAttribute("UV3", GpuFormat.RG32_FLOAT).build())
            .build();
    private static volatile boolean unavailable;
    static void register() { RenderPipelines.registerOptional(PIPELINE); }
    static boolean available() { return !unavailable; }

    private final ScreenRectangle clip, bounds;
    private final float x, y, w, h, topRadius, parameter, angle;
    private final int color;

    static void box(GuiGraphicsExtractor g, float x, float y, float w, float h, float radius, int color) {
        box(g,x,y,w,h,radius,radius,color);
    }

    static void box(GuiGraphicsExtractor g, float x, float y, float w, float h, float top, float bottom, int color) {
        if (w <= 0 || h <= 0 || color >>> 24 == 0) return;
        float max = Math.min(w,h)*.5f;
        new MaterialSurface(g,x,y,w,h,Math.min(top,max),Math.min(bottom,max),0,color);
    }

    static void shape(GuiGraphicsExtractor g, float cx, float cy, float size, float morph, float angle, int color) {
        new MaterialSurface(g,cx-size*.5f,cy-size*.5f,size,size,-1,morph,angle,color);
    }

    private MaterialSurface(GuiGraphicsExtractor g, float left, float top, float width, float height,
                            float topRadius, float parameter, float angle, int color) {
        w = width*.5f;
        h = height*.5f;
        x = left+w;
        y = top+h;
        this.topRadius = topRadius;
        this.parameter = parameter;
        this.angle = angle;
        this.color = color;
        clip = g.scissorStack.peek();
        var rect = new ScreenRectangle((int)Math.floor(left)-1,(int)Math.floor(top)-1,
                (int)Math.ceil(width)+3,(int)Math.ceil(height)+3);
        bounds = clip == null ? rect : rect.intersection(clip);
        if (bounds != null) g.guiRenderState.addGuiElement(this);
    }

    @Override public RenderPipeline pipeline() {
        if (!unavailable && RenderSystem.getCompiledPipelineNullable(PIPELINE) == null) {
            unavailable = true;
            SolitudeModeration.LOGGER.warn("Material renderer unavailable, using classic controls");
        }
        return unavailable ? RenderPipelines.GUI : PIPELINE;
    }
    @Override public TextureSetup textureSetup() { return TextureSetup.noTexture(); }
    @Override public ScreenRectangle scissorArea() { return clip; }
    @Override public ScreenRectangle bounds() { return bounds; }
    @Override public void buildVertices(VertexConsumer out) {
        vertex(out,-1,-1);
        vertex(out,-1,1);
        vertex(out,1,1);
        vertex(out,1,-1);
    }
    private void vertex(VertexConsumer out, int sx, int sy) {
        if (unavailable) {
            out.addVertex(x+sx*w,y+sy*h,0).setColor(color);
            return;
        }
        float u = sx*(w+1), v = sy*(h+1);
        out.addVertex(x+u,y+v,topRadius).setColor(color).setUv(u,v).setUv3(parameter,angle);
    }
}
