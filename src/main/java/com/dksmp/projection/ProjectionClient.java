package com.dksmp.projection;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

import java.util.Iterator;
import java.util.Locale;

public class ProjectionClient implements ClientModInitializer {

    private static KeyBinding skill1Key;

    @Override
    public void onInitializeClient() {
        ProjectionConfig.load();

        // Z: скилл 1 (меняется в настройках управления, категория Projection Sorcery)
        skill1Key = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.projection.skill1", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_Z, "category.projection"));

        // Скорость выставляем В НАЧАЛЕ тика, до движения игрока, а кадры и спидометр считаем в конце
        ClientTickEvents.START_CLIENT_TICK.register(ProjectionClient::onStartTick);
        ClientTickEvents.END_CLIENT_TICK.register(ProjectionClient::onEndTick);
        HudRenderCallback.EVENT.register((drawContext, tickCounter) -> onHud(drawContext));
        FramesRenderer.register();
    }

    // ===================== ЛОГИКА =====================

    private static void onStartTick(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null || client.world == null) {
            ProjectionState.reset();
            return;
        }

        while (skill1Key.wasPressed()) {
            ProjectionState.active = !ProjectionState.active;
            if (!ProjectionState.active) {
                ProjectionState.speed = 0.0;
            }
        }
        if (!ProjectionState.active) return;

        // В воде, на элитрах, в транспорте и пригнувшись скилл не мешает
        if (player.isFallFlying() || player.hasVehicle() || player.isSneaking()
                || player.isTouchingWater() || player.isInLava()) {
            ProjectionState.speed = 0.0;
            return;
        }

        float forward = player.input.movementForward;
        float sideways = player.input.movementSideways;
        boolean moving = Math.abs(forward) > 0.01f || Math.abs(sideways) > 0.01f;

        double max = ProjectionConfig.maxSpeed;
        double accel = max / (ProjectionState.RAMP_SECONDS * 20.0); // блоков/с за один тик

        if (moving) {
            ProjectionState.speed = Math.min(max,
                    Math.max(ProjectionState.speed, ProjectionState.BASE_SPEED) + accel);
        } else {
            ProjectionState.speed = Math.max(0.0, ProjectionState.speed - accel * 3.0);
        }

        // Выше обычного бега: сами задаём скорость по земле, вертикаль (прыжок, падение) оставляем игре
        if (moving && ProjectionState.speed > ProjectionState.BASE_SPEED * 1.1) {
            double yaw = Math.toRadians(player.getYaw());
            double dx = sideways * Math.cos(yaw) - forward * Math.sin(yaw);
            double dz = forward * Math.cos(yaw) + sideways * Math.sin(yaw);
            double len = Math.sqrt(dx * dx + dz * dz);
            if (len > 1.0E-4) {
                dx /= len;
                dz /= len;
                double perTick = ProjectionState.speed / 20.0;
                Vec3d vel = player.getVelocity();
                player.setVelocity(dx * perTick, vel.y, dz * perTick);
            }
        }
    }

    private static void onEndTick(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null || client.world == null) return;

        // Реальная скорость по земле (для спидометра)
        Vec3d pos = player.getPos();
        double moved = 0.0;
        double mx = 0.0;
        double mz = 0.0;
        if (ProjectionState.lastPos != null) {
            mx = pos.x - ProjectionState.lastPos.x;
            mz = pos.z - ProjectionState.lastPos.z;
            moved = Math.sqrt(mx * mx + mz * mz);
        }
        ProjectionState.lastPos = pos;
        double instant = moved * 20.0;
        ProjectionState.measured = ProjectionState.measured * 0.6 + instant * 0.4;

        // Упёрся в стену: реальная скорость сильно ниже заданной, сбрасываем разгон
        if (ProjectionState.active && ProjectionState.speed > ProjectionState.BASE_SPEED
                && instant < ProjectionState.speed * 0.4) {
            ProjectionState.speed = Math.max(ProjectionState.BASE_SPEED, instant * 1.2);
        }

        // Состарим старые кадры
        Iterator<ProjectionState.Frame> it = ProjectionState.frames.iterator();
        while (it.hasNext()) {
            ProjectionState.Frame f = it.next();
            f.age++;
            if (f.age > ProjectionConfig.frameCount) {
                it.remove();
            }
        }

        // Новый кадр каждый тик, пока бежим достаточно быстро
        if (ProjectionState.active && instant >= ProjectionState.FRAME_MIN_SPEED && moved > 1.0E-3) {
            float rotation = (float) Math.toDegrees(Math.atan2(mx, mz));
            ProjectionState.frames.addLast(new ProjectionState.Frame(pos, rotation));
            while (ProjectionState.frames.size() > ProjectionConfig.frameCount) {
                ProjectionState.frames.removeFirst();
            }
        }
    }

    // ===================== СПИДОМЕТР =====================

    private static void onHud(DrawContext ctx) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || !ProjectionState.active) return;

        int w = ctx.getScaledWindowWidth();
        int h = ctx.getScaledWindowHeight();

        double max = ProjectionConfig.maxSpeed;
        double shown = Math.min(ProjectionState.measured, max * 1.2);

        int barW = 120;
        int barH = 6;
        int x = w / 2 - barW / 2;
        int y = h - 80;

        ctx.fill(x - 1, y - 1, x + barW + 1, y + barH + 1, 0xAA000000);
        int filled = (int) (barW * Math.min(1.0, shown / max));
        ctx.fill(x, y, x + filled, y + barH, 0xFF66B3FF);

        String text = String.format(Locale.ROOT, "%.1f блоков/с", shown);
        ctx.drawCenteredTextWithShadow(client.textRenderer, Text.literal(text), w / 2, y - 12, 0xFFFFFF);
    }
}
