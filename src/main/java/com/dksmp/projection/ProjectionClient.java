package com.dksmp.projection;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.network.packet.Packet;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.lwjgl.glfw.GLFW;

import java.util.Iterator;
import java.util.Locale;
import java.util.Random;

public class ProjectionClient implements ClientModInitializer {

    private static KeyBinding skill1Key;
    private static KeyBinding skill2Key;
    private static KeyBinding skill3Key;
    private static final Random RNG = new Random();

    @Override
    public void onInitializeClient() {
        ProjectionConfig.load();

        // Z: скилл 1, X: скилл 2, C: скилл 3 (меняются в настройках управления, категория Projection Sorcery)
        skill1Key = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.projection.skill1", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_Z, "category.projection"));
        skill2Key = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.projection.skill2", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_X, "category.projection"));
        skill3Key = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.projection.skill3", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_C, "category.projection"));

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

        // Проклятая энергия восстанавливается сама: 1 единица в секунду
        ProjectionState.energy = Math.min(ProjectionState.MAX_ENERGY,
                ProjectionState.energy + ProjectionState.REGEN_PER_TICK);
        if (ProjectionState.noEnergyTicks > 0) ProjectionState.noEnergyTicks--;

        while (skill1Key.wasPressed()) {
            toggleSkill1(client, player);
        }
        while (skill2Key.wasPressed()) {
            if (ProjectionState.skill2Active) {
                stopSkill2(client);
            } else if (!ProjectionState.flightActive && ProjectionState.tryPay(ProjectionState.COST_SKILL2)) {
                startSkill2();
            }
        }
        while (skill3Key.wasPressed()) {
            toggleFlight(player);
        }

        if (ProjectionState.chargeTicks > 0) ProjectionState.chargeTicks--;
        if (ProjectionState.flashTicks > 0) ProjectionState.flashTicks--;

        // Хождение по воде: когда скорость скилла от 30 блоков в секунду
        if (!ProjectionState.flightActive) {
            double effective = ProjectionState.skill2Active
                    ? (ProjectionState.skill2Frozen ? 0.0 : ProjectionConfig.skill2Speed)
                    : (ProjectionState.active ? ProjectionState.speed : 0.0);
            if (effective >= ProjectionState.WATER_WALK_SPEED) {
                waterWalk(player, client.world);
            }
        }

        if (ProjectionState.flightActive) {
            driveFlight(client, player);
        } else if (ProjectionState.skill2Active) {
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

    // ===================== СКИЛЛ 1 =====================

    private static void toggleSkill1(MinecraftClient client, ClientPlayerEntity player) {
        if (ProjectionState.skill2Active) return; // во время скилла 2 скилл 1 не включается

        if (ProjectionState.active) {
            ProjectionState.active = false;
            ProjectionState.speed = 0.0;
            ProjectionState.chargeTicks = 0;
            return;
        }
        if (!ProjectionState.tryPay(ProjectionState.COST_SKILL1)) return;

        ProjectionState.active = true;
        if (ProjectionState.flightActive) {
            // В проклятом полёте: прирост скорости, ветер впереди и разбитое стекло
            ProjectionState.speed = ProjectionConfig.flightSpeed;
            glassBurst(client, player);
        } else if (!player.isOnGround()) {
            // Включили в прыжке: заряд и разгон на 5 секунд, небольшой свет вокруг тебя
            ProjectionState.chargeTicks = ProjectionState.CHARGE_SECONDS * 20;
            ProjectionState.flashTicks = 8;
            ProjectionState.speed = ProjectionConfig.maxSpeed * 0.5;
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

        checkMaxSpeedSound();

        if (moving && ProjectionState.speed > ProjectionState.BASE_SPEED * 1.1) {
            applyGroundVelocity(player, forward, sideways, ProjectionState.speed);
        }
    }

    /** Разогнался до 100 блоков в секунду: играет звук ggr (один раз за разгон). */
    private static void checkMaxSpeedSound() {
        boolean atTop = ProjectionState.speed >= ProjectionState.MAX_SPEED_SOUND_AT;
        if (atTop && !ProjectionState.maxSpeedReached
                && ProjectionState.tickCounter - ProjectionState.lastMaxSoundTick >= 120) {
            ProjectionSounds.play(MinecraftClient.getInstance(), ProjectionSounds.MAX_SPEED);
            ProjectionState.lastMaxSoundTick = ProjectionState.tickCounter;
        }
        ProjectionState.maxSpeedReached = atTop;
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

    // ===================== СКИЛЛ 3: ПРОКЛЯТЫЙ ПОЛЁТ =====================

    private static void toggleFlight(ClientPlayerEntity player) {
        if (ProjectionState.flightActive) {
            stopFlight(player);
            return;
        }
        if (ProjectionState.skill2Active) return; // во время скилла 2 полёт не включается
        if (!ProjectionState.tryPay(ProjectionState.COST_SKILL3)) return;

        ProjectionState.active = false; // скилл 1 включается уже в полёте
        ProjectionState.speed = 0.0;
        ProjectionState.chargeTicks = 0;
        ProjectionState.flightActive = true;
        ProjectionState.flightFrames = 0;
        player.setNoGravity(true);
    }

    private static void stopFlight(ClientPlayerEntity player) {
        ProjectionState.flightActive = false;
        ProjectionState.active = false;
        ProjectionState.speed = 0.0;
        player.setNoGravity(false);
    }

    /** Лететь туда, куда смотришь: вперёд, назад, в стороны, пробел вверх, присесть вниз. */
    private static void driveFlight(MinecraftClient client, ClientPlayerEntity player) {
        if (player.hasVehicle() || player.isFallFlying()) {
            stopFlight(player);
            return;
        }
        player.setNoGravity(true);
        player.fallDistance = 0f;

        float forward = player.input.movementForward;
        float sideways = player.input.movementSideways;
        boolean up = player.input.jumping;
        boolean down = player.input.sneaking;
        boolean moving = Math.abs(forward) > 0.01f || Math.abs(sideways) > 0.01f || up || down;

        double speed = ProjectionConfig.flightSpeed;

        // Скилл 1 в полёте: разгон до максимальной скорости
        if (ProjectionState.active) {
            double max = Math.max(ProjectionConfig.maxSpeed, ProjectionConfig.flightSpeed);
            double accel = max / (ProjectionState.RAMP_SECONDS * 20.0);
            if (moving) {
                ProjectionState.speed = Math.min(max,
                        Math.max(ProjectionState.speed, ProjectionConfig.flightSpeed) + accel);
            } else {
                ProjectionState.speed = Math.max(ProjectionConfig.flightSpeed, ProjectionState.speed - accel * 3.0);
            }
            speed = ProjectionState.speed;
            checkMaxSpeedSound();
            if (moving && speed >= ProjectionState.WATER_WALK_SPEED) {
                spawnWind(client, player, speed);
            }
        }

        if (!moving) {
            player.setVelocity(Vec3d.ZERO);
            return;
        }

        Vec3d look = player.getRotationVec(1.0f);
        double yaw = Math.toRadians(player.getYaw());
        Vec3d left = new Vec3d(Math.cos(yaw), 0.0, Math.sin(yaw));
        Vec3d dir = look.multiply(forward).add(left.multiply(sideways))
                .add(0.0, (up ? 1.0 : 0.0) - (down ? 1.0 : 0.0), 0.0);
        if (dir.lengthSquared() < 1.0E-6) {
            player.setVelocity(Vec3d.ZERO);
            return;
        }
        player.setVelocity(dir.normalize().multiply(speed / 20.0));
    }

    /** Ветер впереди: облака и осколки стекла летят навстречу. */
    private static void spawnWind(MinecraftClient client, ClientPlayerEntity player, double speed) {
        ClientWorld world = client.world;
        Vec3d look = player.getRotationVec(1.0f).normalize();
        Vec3d right = look.crossProduct(new Vec3d(0.0, 1.0, 0.0));
        if (right.lengthSquared() < 1.0E-4) right = new Vec3d(1.0, 0.0, 0.0);
        right = right.normalize();
        Vec3d up = right.crossProduct(look).normalize();
        Vec3d center = player.getEyePos().add(look.multiply(3.0));
        Vec3d back = look.multiply(-Math.min(2.5, speed / 20.0 * 0.6));

        int clouds = (int) Math.min(10, 3 + speed / 15.0);
        for (int i = 0; i < clouds; i++) {
            double angle = RNG.nextDouble() * Math.PI * 2.0;
            double radius = 0.7 + RNG.nextDouble() * 1.6;
            Vec3d p = center.add(right.multiply(Math.cos(angle) * radius)).add(up.multiply(Math.sin(angle) * radius));
            world.addParticle(ParticleTypes.CLOUD, p.x, p.y, p.z, back.x, back.y, back.z);
        }

        BlockStateParticleEffect glass = new BlockStateParticleEffect(ParticleTypes.BLOCK, Blocks.GLASS.getDefaultState());
        for (int i = 0; i < 2; i++) {
            double angle = RNG.nextDouble() * Math.PI * 2.0;
            double radius = 0.4 + RNG.nextDouble() * 1.2;
            Vec3d p = center.add(right.multiply(Math.cos(angle) * radius)).add(up.multiply(Math.sin(angle) * radius));
            world.addParticle(glass, p.x, p.y, p.z, back.x * 0.5, back.y * 0.5, back.z * 0.5);
        }
    }

    /** Момент, когда пробиваешь стеклянную стену: кольцо осколков и звук разбитого стекла. */
    private static void glassBurst(MinecraftClient client, ClientPlayerEntity player) {
        ClientWorld world = client.world;
        Vec3d look = player.getRotationVec(1.0f).normalize();
        Vec3d right = look.crossProduct(new Vec3d(0.0, 1.0, 0.0));
        if (right.lengthSquared() < 1.0E-4) right = new Vec3d(1.0, 0.0, 0.0);
        right = right.normalize();
        Vec3d up = right.crossProduct(look).normalize();
        Vec3d center = player.getEyePos().add(look.multiply(2.5));

        BlockStateParticleEffect glass = new BlockStateParticleEffect(ParticleTypes.BLOCK, Blocks.GLASS.getDefaultState());
        for (int i = 0; i < 70; i++) {
            double angle = RNG.nextDouble() * Math.PI * 2.0;
            double radius = 0.3 + RNG.nextDouble() * 2.2;
            Vec3d out = right.multiply(Math.cos(angle)).add(up.multiply(Math.sin(angle)));
            Vec3d p = center.add(out.multiply(radius));
            Vec3d v = out.multiply(0.25 + RNG.nextDouble() * 0.35).add(look.multiply(0.15 + RNG.nextDouble() * 0.3));
            world.addParticle(glass, p.x, p.y, p.z, v.x, v.y, v.z);
        }
        for (int i = 0; i < 24; i++) {
            double angle = RNG.nextDouble() * Math.PI * 2.0;
            Vec3d out = right.multiply(Math.cos(angle)).add(up.multiply(Math.sin(angle)));
            Vec3d p = center.add(out.multiply(1.0));
            Vec3d v = out.multiply(0.5).add(look.multiply(0.2));
            world.addParticle(ParticleTypes.CLOUD, p.x, p.y, p.z, v.x, v.y, v.z);
        }
        client.getSoundManager().play(PositionedSoundInstance.master(SoundEvents.BLOCK_GLASS_BREAK, 1.0f));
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
        double instant = (ProjectionState.flightActive ? moved3d : moved) * 20.0;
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

        // Кадры-афтеримиджи: скилл 1 на земле (рамки) или проклятый полёт (призраки в позе плавания)
        ProjectionState.tickCounter++;
        boolean recording = false;
        if (ProjectionState.flightActive) {
            if (moved3d > 0.05) {
                recording = true;
                ProjectionState.flightFrames++;
                ProjectionState.frames.addLast(new ProjectionState.Frame(
                        pos, player.getYaw(), player.getPitch(), ProjectionState.flightFrames, true));
            }
        } else if (ProjectionState.active && instant >= ProjectionState.FRAME_MIN_SPEED && moved > 1.0E-3) {
            recording = true;
            float rotation = (float) Math.toDegrees(Math.atan2(mx, mz));
            ProjectionState.frames.addLast(new ProjectionState.Frame(pos, rotation));
        }
        if (recording) {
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

        if (ProjectionConfig.showEnergy) {
            drawEnergy(ctx, client, w, h);
        }

        if (ProjectionState.skill2Active) {
            drawSkill2Hud(ctx, client, w, h);
        } else if (ProjectionState.active) {
            drawSpeedometer(ctx, client, w, h);
        } else if (ProjectionState.flightActive) {
            ctx.drawCenteredTextWithShadow(client.textRenderer, Text.literal("Проклятый полёт"),
                    w / 2, h - 108, 0xFFCFA8FF);
        }

        if (ProjectionState.noEnergyTicks > 0) {
            ctx.drawCenteredTextWithShadow(client.textRenderer, Text.literal("Мало проклятой энергии"),
                    w / 2, h - 122, 0xFFFF6B6B);
        }
    }

    /** Полоска проклятой энергии над хотбаром. */
    private static void drawEnergy(DrawContext ctx, MinecraftClient client, int w, int h) {
        int barW = 100;
        int barH = 5;
        int x = w / 2 - barW / 2;
        int y = h - 62;

        ctx.fill(x - 1, y - 1, x + barW + 1, y + barH + 1, 0xAA000000);
        int filled = (int) (barW * (ProjectionState.energy / ProjectionState.MAX_ENERGY));
        ctx.fill(x, y, x + filled, y + barH, 0xFFB45CFF);

        String text = String.format(Locale.ROOT, "Проклятая энергия: %d", (int) ProjectionState.energy);
        ctx.drawCenteredTextWithShadow(client.textRenderer, Text.literal(text), w / 2, y - 11, 0xFFE0C8FF);
    }

    private static void drawSpeedometer(DrawContext ctx, MinecraftClient client, int w, int h) {
        double max = Math.max(ProjectionConfig.maxSpeed, ProjectionState.flightActive ? ProjectionConfig.flightSpeed : 0);
        double shown = Math.min(ProjectionState.measured, max * 1.2);

        int barW = 120;
        int barH = 6;
        int x = w / 2 - barW / 2;
        int y = h - 94;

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
        int y = h - 94;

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
