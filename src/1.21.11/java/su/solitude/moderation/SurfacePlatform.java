package su.solitude.moderation;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

final class SurfacePlatform {
    static RenderPipeline pipeline(Identifier shader, boolean glass) {
        var format = VertexFormat.builder().add("Position", VertexFormatElement.POSITION)
                .add("Color", VertexFormatElement.COLOR).add("UV0", VertexFormatElement.UV0)
                .add("UV1", VertexFormatElement.UV1);
        if (glass) format.add("UV2", VertexFormatElement.UV2).add("Normal", VertexFormatElement.NORMAL)
                .padding(1).add("LineWidth", VertexFormatElement.LINE_WIDTH);
        return RenderPipeline.builder(glass ? RenderPipelines.GUI_TEXTURED_SNIPPET : RenderPipelines.GUI_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath("solitude_moderation", glass ? "pipeline/glass" : "pipeline/material"))
                .withVertexShader(shader).withFragmentShader(shader).withVertexFormat(format.build(), VertexFormat.Mode.QUADS).build();
    }

    static void register(RenderPipeline pipeline) { RenderPipelines.register(pipeline); }
    static boolean valid(RenderPipeline pipeline) { return RenderSystem.getDevice().precompilePipeline(pipeline).isValid(); }
    static TextureTarget create(RenderTarget source) {
        return new TextureTarget("Solitude glass", source.width, source.height, false);
    }
    static void copy(TextureTarget target, RenderTarget source) {
        RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(source.getColorTexture(),
                target.getColorTexture(), 0, 0, 0, 0, 0, source.width, source.height);
    }

    // 1.21.11 has no UV3. Normal carries three percentages; the unused Z packs radius and bridge offset.
    static void glass(VertexConsumer out, float x, float y, float radius, int color, float u, float v,
                      float dx, float dy, float w, float h, int optics, int shape, float offset) {
        int packed = Math.clamp(Math.round(radius * 16), 0, 1023) * 16384 + Math.clamp(Math.round(offset * 8) + 8192, 0, 16383);
        out.addVertex(x, y, packed).setColor(color).setUv(u, v)
                .setUv1(Math.round(dx * 16), Math.round(dy * 16)).setUv2(Math.round(w * 16), Math.round(h * 16))
                .setNormal(percent(optics), percent(optics >> 8), percent(optics >> 16)).setLineWidth(shape);
    }
    private static float percent(int value) { return ((value & 255) + .5f) / 127f; }
    static void material(VertexConsumer out, float parameter, float angle) {
        out.setUv1(Math.round(parameter * 256), Math.round((float)(angle % (2 * Math.PI)) * 4096));
    }
}
