package su.solitude.moderation;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

final class SurfacePlatform {
    static RenderPipeline pipeline(Identifier shader, boolean glass) {
        var format = VertexFormat.builder(0).addAttribute("Position", GpuFormat.RGB32_FLOAT)
                .addAttribute("Color", GpuFormat.RGBA8_UNORM).addAttribute("UV0", GpuFormat.RG32_FLOAT);
        if (glass) format.addAttribute("UV1", GpuFormat.RG16_SINT).addAttribute("UV2", GpuFormat.RG16_SINT);
        format.addAttribute("UV3", GpuFormat.RG32_FLOAT);
        if (glass) format.addAttribute("LineWidth", GpuFormat.R32_FLOAT);
        return RenderPipeline.builder(glass ? RenderPipelines.GUI_TEXTURED_SNIPPET : RenderPipelines.GUI_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath("solitude_moderation", glass ? "pipeline/glass" : "pipeline/material"))
                .withVertexShader(shader).withFragmentShader(shader).withVertexBinding(0, format.build()).build();
    }

    static void register(RenderPipeline pipeline) { RenderPipelines.registerOptional(pipeline); }
    static boolean valid(RenderPipeline pipeline) { return RenderSystem.getCompiledPipelineNullable(pipeline) != null; }
    static TextureTarget create(RenderTarget source) {
        return new TextureTarget("Solitude glass", source.width, source.height, source.getColorTexture().getFormat(), null);
    }
    static void copy(TextureTarget target, RenderTarget source) { target.copyColorFrom(source); }

    static void glass(VertexConsumer out, float x, float y, float radius, int color, float u, float v,
                      float dx, float dy, float w, float h, int optics, int shape, float offset) {
        out.addVertex(x, y, radius).setColor(color).setUv(u, v)
                .setUv1(Math.round(dx * 16), Math.round(dy * 16)).setUv2(Math.round(w * 16), Math.round(h * 16))
                .setUv3(optics, shape).setLineWidth(offset);
    }

    static void material(VertexConsumer out, float parameter, float angle) { out.setUv3(parameter, angle); }
}
