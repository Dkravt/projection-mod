package com.dksmp.projection;

import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

import java.util.List;

/**
 * Рисует в мире: кадры-афтеримиджи (вертикальные рамки с чёрным контуром, светлой заливкой
 * и силуэтом человека) и небольшой свет вокруг тебя во время заряда.
 */
public final class FramesRenderer {

    private static final Identifier WHITE = Identifier.of("projection", "textures/white.png");
    private static final Identifier GLOW = Identifier.of("projection", "textures/glow.png");

    private static final float HALF_WIDTH = 0.5f;
    private static final float HEIGHT = 2.0f;
    private static final float BORDER = 0.035f;

    public static void register() {
        WorldRenderEvents.AFTER_ENTITIES.register(FramesRenderer::render);
    }

    private static void render(WorldRenderContext context) {
        boolean hasFrames = !ProjectionState.frames.isEmpty() || !ProjectionState.skill2Frames.isEmpty();
        boolean glow = ProjectionState.chargeTicks > 0;
        if (!hasFrames && !glow) return;

        VertexConsumerProvider consumers = context.consumers();
        MatrixStack matrices = context.matrixStack();
        if (consumers == null || matrices == null) return;

        Vec3d cam = context.camera().getPos();

        if (hasFrames) {
            RenderLayer layer = RenderLayer.getEntityTranslucent(WHITE);
            VertexConsumer buffer = consumers.getBuffer(layer);
            int life = Math.max(1, ProjectionConfig.frameCount);

            // Угасающие кадры (скилл 1 и кадры скилла 2 после выпуска)
            for (ProjectionState.Frame frame : ProjectionState.frames) {
                float fade = 1f - frame.age / (float) life;
                if (fade > 0f) {
                    drawFrame(buffer, matrices, cam, frame, fade);
                }
            }

            // Кадры скилла 2: не угасают, показываем последние frameCount штук
            List<ProjectionState.Frame> s2 = ProjectionState.skill2Frames;
            int skip = Math.max(0, s2.size() - ProjectionConfig.frameCount);
            for (int i = skip; i < s2.size(); i++) {
                drawFrame(buffer, matrices, cam, s2.get(i), 1f);
            }

            if (consumers instanceof VertexConsumerProvider.Immediate immediate) {
                immediate.draw(layer);
            }
        }

        if (glow) {
            drawGlow(context, consumers, matrices, cam);
        }
    }

    private static void drawFrame(VertexConsumer buffer, MatrixStack matrices, Vec3d cam,
                                  ProjectionState.Frame frame, float fade) {
        matrices.push();
        matrices.translate(frame.pos.x - cam.x, frame.pos.y - cam.y, frame.pos.z - cam.z);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(frame.rotation));
        Matrix4f m = matrices.peek().getPositionMatrix();

        // светлая полупрозрачная заливка кадра
        quad(buffer, m, -HALF_WIDTH, 0f, HALF_WIDTH, HEIGHT, 200, 215, 255, a(0.22f * fade));
        // чёрный контур
        int line = a(0.9f * fade);
        quad(buffer, m, -HALF_WIDTH, HEIGHT - BORDER, HALF_WIDTH, HEIGHT, 0, 0, 0, line);
        quad(buffer, m, -HALF_WIDTH, 0f, HALF_WIDTH, BORDER, 0, 0, 0, line);
        quad(buffer, m, -HALF_WIDTH, BORDER, -HALF_WIDTH + BORDER, HEIGHT - BORDER, 0, 0, 0, line);
        quad(buffer, m, HALF_WIDTH - BORDER, BORDER, HALF_WIDTH, HEIGHT - BORDER, 0, 0, 0, line);
        // силуэт: голова, туловище, ноги
        int body = a(0.55f * fade);
        quad(buffer, m, -0.14f, 1.50f, 0.14f, 1.80f, 12, 12, 28, body);
        quad(buffer, m, -0.22f, 0.78f, 0.22f, 1.48f, 12, 12, 28, body);
        quad(buffer, m, -0.20f, 0.05f, -0.02f, 0.76f, 12, 12, 28, body);
        quad(buffer, m, 0.02f, 0.05f, 0.20f, 0.76f, 12, 12, 28, body);

        matrices.pop();
    }

    /** Небольшой мягкий свет вокруг тебя (виден от третьего лица). */
    private static void drawGlow(WorldRenderContext context, VertexConsumerProvider consumers,
                                 MatrixStack matrices, Vec3d cam) {
        MinecraftClient client = MinecraftClient.getInstance();
        ClientPlayerEntity player = client.player;
        if (player == null || client.options.getPerspective().isFirstPerson()) return;

        float delta = client.getRenderTickCounter().getTickDelta(false);
        Vec3d pos = player.getLerpedPos(delta);

        RenderLayer layer = RenderLayer.getEntityTranslucent(GLOW);
        VertexConsumer buffer = consumers.getBuffer(layer);

        matrices.push();
        matrices.translate(pos.x - cam.x, pos.y + 1.0 - cam.y, pos.z - cam.z);
        matrices.multiply(context.camera().getRotation());
        Matrix4f m = matrices.peek().getPositionMatrix();

        float pulse = 0.85f + 0.15f * (float) Math.sin((player.age + delta) * 0.5f);
        float size = 1.4f * pulse;
        int alpha = a(Math.min(1f, ProjectionState.chargeTicks / 20f) * 0.75f);

        vertex(buffer, m, -size, size, 0f, 0f, 255, 255, 255, alpha);
        vertex(buffer, m, -size, -size, 0f, 1f, 255, 255, 255, alpha);
        vertex(buffer, m, size, -size, 1f, 1f, 255, 255, 255, alpha);
        vertex(buffer, m, size, size, 1f, 0f, 255, 255, 255, alpha);
        matrices.pop();

        if (consumers instanceof VertexConsumerProvider.Immediate immediate) {
            immediate.draw(layer);
        }
    }

    private static int a(float alpha) {
        return (int) (Math.max(0f, Math.min(1f, alpha)) * 255f);
    }

    /** Цветной прямоугольник в плоскости XY (z = 0). */
    private static void quad(VertexConsumer b, Matrix4f m, float x1, float y1, float x2, float y2,
                             int r, int g, int bl, int alpha) {
        vertex(b, m, x1, y2, 0f, 0f, r, g, bl, alpha);
        vertex(b, m, x1, y1, 0f, 1f, r, g, bl, alpha);
        vertex(b, m, x2, y1, 1f, 1f, r, g, bl, alpha);
        vertex(b, m, x2, y2, 1f, 0f, r, g, bl, alpha);
    }

    private static void vertex(VertexConsumer b, Matrix4f m, float x, float y, float u, float v,
                               int r, int g, int bl, int alpha) {
        b.vertex(m, x, y, 0f)
                .color(r, g, bl, alpha)
                .texture(u, v)
                .overlay(OverlayTexture.DEFAULT_UV)
                .light(LightmapTextureManager.MAX_LIGHT_COORDINATE)
                .normal(0f, 0f, 1f);
    }

    private FramesRenderer() {}
}
