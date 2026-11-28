package com.dksmp.projection;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.Entity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.network.packet.Packet;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

import java.util.Iterator;
import java.util.Locale;

public class ProjectionClient implements ClientModInitializer {

    private static KeyBinding skill1Key;
    private static KeyBinding skill2Key;

    @Override
    public void onInitializeClient() {
        ProjectionConfig.load();

        // Z: скилл 1, X: скилл 2 (меняются в настройках управления, категория Projection Sorcery)
        skill1Key = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.projection.skill1", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_Z, "category.projection"));
        skill2Key = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.projection.skill2", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_X, "category.projection"));

        // Скорость выставляем В НАЧАЛЕ тика, до движения игрока, а кадры и счётчики считаем в конце
        ClientTickEvents.START_CLIENT_TICK.register(ProjectionClient::onStartTick);
        ClientTickEvents.END_CLIENT_TICK.register(ProjectionClient::onEndTick);
        HudRenderCallback.EVENT.register((drawContext, tickCounter) -> onHud(drawContext));
        FramesRenderer.register();
    }

    // ===================== НАЧАЛО ТИКА =====================

    private static void onStartTick(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null || client.world == null) {
            ProjectionState.reset();
            return;
        }

        while (skill1Key.wasPressed()) {
            toggleSkill1(player);
        }
        while (skill2Key.wasPressed()) {
            if (ProjectionState.skill2Active) {
                stopSkill2(client);
            } else {
                startSkill2();
            }
        }

        if (ProjectionState.chargeTicks > 0) ProjectionState.chargeTicks--;
        if (ProjectionState.flashTicks > 0) ProjectionState.flashTicks--;

        // Хождение по воде: когда скорость скилла от 30 блоков в секунду
        double effective = ProjectionState.skill2Active
                ? (ProjectionState.skill2Frozen ? 0.0 : ProjectionConfig.skill2Speed)
                : (ProjectionState.active ? ProjectionState.speed : 0.0);
        if (effective >= ProjectionState.WATER_WALK_SPEED) {
            waterWalk(player, client.world);
        }

        if (ProjectionState.skill2Active) {
            driveSkill2(player);
        } else if (ProjectionState.active) {
            driveSkill1(player);
        }
    }

    /** Ставит тебя на поверхность воды, чтобы можно было бежать по ней. */
    private static void waterWalk(ClientPlayerEntity player, ClientWorld world) {
        if (player.isSneaking() || player.hasVehicle() || player.isFallFlying()) return; // присел: можно нырнуть
        Vec3d vel = player.getVelocity();
        if (vel.y > 0.2) return; // идёт прыжок вверх

        BlockPos feet = BlockPos.ofFloored(player.getX(), player.getY(), player.getZ());
        for (int dy = 0; dy >= -1; dy--) {
            BlockPos p = feet.add(0, dy, 0);
            FluidState fluid = world.getFluidState(p);
            if (!fluid.isIn(FluidTags.WATER)) continue;
            if (!world.getFluidState(p.up()).isEmpty()) return; // над этой водой ещё вода: слишком глубоко

            double surface = p.getY() + fluid.getHeight(world, p);
            double y = player.getY();
            if (y <= surface + 0.2 && y >= surface - 0.9) {
                player.setPosition(player.getX(), surface, player.getZ());
                player.setVelocity(vel.x, Math.max(0.0, vel.y), vel.z);
                player.setOnGround(true);
            }
            return;
        }
    }

    private static void toggleSkill1(ClientPlayerEntity player) {
        if (ProjectionState.skill2Active) return; // во время скилла 2 скилл 1 не включается
        ProjectionState.active = !ProjectionState.active;
        if (ProjectionState.active) {
            // Включили в прыжке: заряд и разгон на 5 секунд, небольшой свет вокруг тебя
            if (!player.isOnGround()) {
                ProjectionState.chargeTicks = ProjectionState.CHARGE_SECONDS * 20;
                ProjectionState.flashTicks = 8;
                ProjectionState.speed = ProjectionConfig.maxSpeed * 0.5;
            }
        } else {
            ProjectionState.speed = 0.0;
            ProjectionState.chargeTicks = 0;
        }
    }

    private static boolean cannotDrive(ClientPlayerEntity player, boolean waterOk) {
        // В воде (если не бежим по ней), на элитрах, в транспорте и пригнувшись скиллы не мешают
        return player.isFallFlying() || player.hasVehicle() || player.isSneaking()
                || (!waterOk && player.isTouchingWater()) || player.isInLava();
    }

    private static void driveSkill1(ClientPlayerEntity player) {
        if (cannotDrive(player, ProjectionState.speed >= ProjectionState.WATER_WALK_SPEED)) {
            ProjectionState.speed = 0.0;
            return;
        }

        float forward = player.input.movementForward;
        float sideways = player.input.movementSideways;
        boolean moving = Math.abs(forward) > 0.01f || Math.abs(sideways) > 0.01f;

        double max = ProjectionConfig.maxSpeed;
        double accel = max / (ProjectionState.RAMP_SECONDS * 20.0); // блоков/с за один тик
        if (ProjectionState.chargeTicks > 0) {
            accel *= ProjectionState.CHARGE_ACCEL_MULT;
        }

        if (moving) {
            ProjectionState.speed = Math.min(max,
                    Math.max(ProjectionState.speed, ProjectionState.BASE_SPEED) + accel);
        } else {
            ProjectionState.speed = Math.max(0.0, ProjectionState.speed - accel * 3.0);
        }

        // Разогнался до 100 блоков в секунду: играет звук ggr (один раз за разгон)
        boolean atTop = ProjectionState.speed >= ProjectionState.MAX_SPEED_SOUND_AT;
        if (atTop && !ProjectionState.maxSpeedReached
                && ProjectionState.tickCounter - ProjectionState.lastMaxSoundTick >= 120) {
            ProjectionSounds.play(MinecraftClient.getInstance(), ProjectionSounds.MAX_SPEED);
            ProjectionState.lastMaxSoundTick = ProjectionState.tickCounter;
        }
        ProjectionState.maxSpeedReached = atTop;

        if (moving && ProjectionState.speed > ProjectionState.BASE_SPEED * 1.1) {
            applyGroundVelocity(player, forward, sideways, ProjectionState.speed);
        }
    }

    private static void driveSkill2(ClientPlayerEntity player) {
        if (ProjectionState.skill2Frozen
                || cannotDrive(player, ProjectionConfig.skill2Speed >= ProjectionState.WATER_WALK_SPEED)) return;

        float forward = player.input.movementForward;
        float sideways = player.input.movementSideways;
        boolean moving = Math.abs(forward) > 0.01f || Math.abs(sideways) > 0.01f;
        if (!moving) return;

        double target = ProjectionConfig.skill2Speed;
        if (target > ProjectionState.BASE_SPEED * 1.1) {
            applyGroundVelocity(player, forward, sideways, target);
        }
    }

    /** Задаём скорость по земле (блоков/с) в сторону, куда ведёшь персонажа; вертикаль оставляем игре. */
    private static void applyGroundVelocity(ClientPlayerEntity player, float forward, float sideways, double speed) {
        double yaw = Math.toRadians(player.getYaw());
        double dx = sideways * Math.cos(yaw) - forward * Math.sin(yaw);
        double dz = forward * Math.cos(yaw) + sideways * Math.sin(yaw);
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1.0E-4) return;
        dx /= len;
        dz /= len;
        double perTick = speed / 20.0;
        Vec3d vel = player.getVelocity();
        player.setVelocity(dx * perTick, vel.y, dz * perTick);
    }

    // ===================== СКИЛЛ 2: СТАРТ И ВЫПУСК =====================

    private static void startSkill2() {
        ProjectionState.active = false;
        ProjectionState.speed = 0.0;
        ProjectionState.chargeTicks = 0;

        ProjectionState.skill2Active = true;
        ProjectionState.skill2Frozen = false;
        ProjectionState.skill2Used = 0;
        ProjectionState.frozenPos = null;
        ProjectionState.skill2Frames.clear();
        ProjectionState.queue.clear();
        ProjectionState.attackQueue.clear();
    }

    private static void stopSkill2(MinecraftClient client) {
        // Сначала выключаем режим, потом по порядку отправляем всё накопленное движение
        ProjectionState.skill2Active = false;
        ProjectionState.skill2Frozen = false;
        ProjectionState.frozenPos = null;

        ClientPlayNetworkHandler handler = client.getNetworkHandler();
        if (handler != null) {
            for (Packet<?> packet : ProjectionState.queue) {
                handler.sendPacket(packet);
            }
        }
        ProjectionState.queue.clear();

        // Кадры теперь угасают
        for (ProjectionState.Frame f : ProjectionState.skill2Frames) {
            f.age = 0;
            ProjectionState.frames.addLast(f);
        }
        ProjectionState.skill2Frames.clear();

        // Запомненные удары начинают приходить по цели по очереди
        ProjectionState.pendingHits.addAll(ProjectionState.attackQueue);
        ProjectionState.attackQueue.clear();
        ProjectionState.hitCooldown = 0;
    }

    // ===================== КОНЕЦ ТИКА =====================

    private static void onEndTick(MinecraftClient client) {
        ClientPlayerEntity player = client.player;
        if (player == null || client.world == null) return;

        // Реальное перемещение за этот тик
        Vec3d pos = player.getPos();
        double moved = 0.0;     // по земле
        double moved3d = 0.0;   // во все стороны
        double mx = 0.0;
        double mz = 0.0;
        if (ProjectionState.lastPos != null) {
            mx = pos.x - ProjectionState.lastPos.x;
            mz = pos.z - ProjectionState.lastPos.z;
            moved = Math.sqrt(mx * mx + mz * mz);
            moved3d = pos.distanceTo(ProjectionState.lastPos);
        }
        ProjectionState.lastPos = pos;
        double instant = moved * 20.0;
        ProjectionState.measured = ProjectionState.measured * 0.6 + instant * 0.4;

        // Скилл 1: упёрся в стену, реальная скорость сильно ниже заданной, сбрасываем разгон
        if (ProjectionState.active && ProjectionState.speed > ProjectionState.BASE_SPEED
                && instant < ProjectionState.speed * 0.4) {
            ProjectionState.speed = Math.max(ProjectionState.BASE_SPEED, instant * 1.2);
        }

        // Угасающие кадры стареют
        Iterator<ProjectionState.Frame> it = ProjectionState.frames.iterator();
        while (it.hasNext()) {
            ProjectionState.Frame f = it.next();
            f.age++;
            if (f.age > ProjectionConfig.frameCount) {
                it.remove();
            }
        }

        // Скилл 1: новый кадр каждый тик, пока бежим достаточно быстро
        ProjectionState.tickCounter++;
        boolean recording = ProjectionState.active && instant >= ProjectionState.FRAME_MIN_SPEED && moved > 1.0E-3;
        if (recording) {
            float rotation = (float) Math.toDegrees(Math.atan2(mx, mz));
            ProjectionState.frames.addLast(new ProjectionState.Frame(pos, rotation));
            while (ProjectionState.frames.size() > ProjectionConfig.frameCount) {
                ProjectionState.frames.removeFirst();
            }
            // Звук появления афтеримиджей: один раз в начале шлейфа
            if (!ProjectionState.trailPlaying && ProjectionState.tickCounter - ProjectionState.lastSoundTick >= 20) {
                ProjectionSounds.play(client, ProjectionSounds.AFTERIMAGE);
                ProjectionState.lastSoundTick = ProjectionState.tickCounter;
            }
        }
        ProjectionState.trailPlaying = recording;

        // Скилл 2
        if (ProjectionState.skill2Active) {
            tickSkill2(player, pos, moved3d, mx, mz);
        }
        ProjectionState.skill2Fade = ProjectionState.skill2Active
                ? Math.min(1f, ProjectionState.skill2Fade + 0.12f)
                : Math.max(0f, ProjectionState.skill2Fade - 0.12f);

        // Запомненные удары по очереди уходят на сервер
        tickHits(client, player);
    }

    private static void tickSkill2(ClientPlayerEntity player, Vec3d pos, double moved3d, double mx, double mz) {
        // Замер: стоим на месте, пока не нажмёшь скилл ещё раз
        if (ProjectionState.skill2Frozen) {
            if (ProjectionState.frozenPos != null) {
                player.setPosition(ProjectionState.frozenPos);
            }
            player.setVelocity(Vec3d.ZERO);
            return;
        }

        // Двигаешься: тратим один кадр и оставляем кадр-афтеримидж
        if (moved3d > 0.03 && ProjectionState.skill2Used < ProjectionState.SKILL2_FRAMES) {
            if (mx * mx + mz * mz > 1.0E-6) {
                ProjectionState.lastRotation = (float) Math.toDegrees(Math.atan2(mx, mz));
            }
            // Звук появления афтеримиджей: когда появился самый первый призрак
            if (ProjectionState.skill2Frames.isEmpty()) {
                ProjectionSounds.play(MinecraftClient.getInstance(), ProjectionSounds.AFTERIMAGE);
            }
            ProjectionState.skill2Used++;
            ProjectionState.skill2Frames.add(new ProjectionState.Frame(
                    pos, ProjectionState.lastRotation, player.bodyYaw, ProjectionState.skill2Used));
        }

        // Кадры закончились: замираем (удары тоже тратят кадры)
        if (ProjectionState.skill2Used >= ProjectionState.SKILL2_FRAMES) {
            ProjectionState.skill2Frozen = true;
            ProjectionState.frozenPos = pos;
        }
    }

    private static void tickHits(MinecraftClient client, ClientPlayerEntity player) {
        if (ProjectionState.pendingHits.isEmpty()) return;
        if (ProjectionState.hitCooldown > 0) {
            ProjectionState.hitCooldown--;
            return;
        }

        int id = ProjectionState.pendingHits.remove(0);
        LivingEntity target = resolveTarget(client, player, id);
        if (target == null || client.interactionManager == null) return;

        // Настоящий удар: идёт через обычную игру, сервер считает урон сам
        ProjectionState.releasing = true;
        try {
            client.interactionManager.attackEntity(player, target);
            player.swingHand(Hand.MAIN_HAND);
        } finally {
            ProjectionState.releasing = false;
        }
        ProjectionState.hitCooldown = ProjectionConfig.hitInterval;
    }

    /** Цель удара: тот, по кому били, если он в досягаемости; иначе ближайший живой рядом (даже за спиной). */
    private static LivingEntity resolveTarget(MinecraftClient client, ClientPlayerEntity player, int id) {
        Entity e = client.world.getEntityById(id);
        if (e instanceof LivingEntity le && le != player && le.isAlive() && player.distanceTo(le) <= 4.0f) {
            return le;
        }
        LivingEntity best = null;
        double bestDist = 4.0 * 4.0;
        for (Entity o : client.world.getEntities()) {
            if (o == player || o instanceof ArmorStandEntity) continue;
            if (!(o instanceof LivingEntity living) || !living.isAlive()) continue;
            double d = living.squaredDistanceTo(player);
            if (d < bestDist) {
                bestDist = d;
                best = living;
            }
        }
        return best;
    }

    // ===================== ЭКРАН =====================

    private static void onHud(DrawContext ctx) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null) return;

        int w = ctx.getScaledWindowWidth();
        int h = ctx.getScaledWindowHeight();

        // Серый мир во время скилла 2 (полупрозрачный серый слой)
        if (ProjectionState.skill2Fade > 0f) {
            int a = (int) (ProjectionState.skill2Fade * 0.30f * 255f);
            ctx.fill(0, 0, w, h, (a << 24) | 0x8C93A0);
        }

        // Вспышка света при заряде (скилл 1 в прыжке)
        if (ProjectionState.flashTicks > 0) {
            int a = (int) (0.30f * ProjectionState.flashTicks / 8f * 255f);
            ctx.fill(0, 0, w, h, (a << 24) | 0xBFD9FF);
        }

        if (ProjectionState.skill2Active) {
            drawSkill2Hud(ctx, client, w, h);
        } else if (ProjectionState.active) {
            drawSpeedometer(ctx, client, w, h);
        }
    }

    private static void drawSpeedometer(DrawContext ctx, MinecraftClient client, int w, int h) {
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

    private static void drawSkill2Hud(DrawContext ctx, MinecraftClient client, int w, int h) {
        int total = ProjectionState.SKILL2_FRAMES;
        int left = Math.max(0, total - ProjectionState.skill2Used);

        int barW = 120;
        int barH = 6;
        int x = w / 2 - barW / 2;
        int y = h - 80;

        ctx.fill(x - 1, y - 1, x + barW + 1, y + barH + 1, 0xAA000000);
        ctx.fill(x, y, x + barW * left / total, y + barH, 0xFF4DA6FF);

        String text = "Кадры: " + left + " / " + total + "   Ударов: " + ProjectionState.attackQueue.size();
        ctx.drawCenteredTextWithShadow(client.textRenderer, Text.literal(text), w / 2, y - 12, 0xFFFFFF);

        if (ProjectionState.skill2Frozen) {
            ctx.drawCenteredTextWithShadow(client.textRenderer,
                    Text.literal("Кадры закончились: нажми скилл ещё раз"), w / 2, y - 24, 0xFF9AD0FF);
        }
    }
}
