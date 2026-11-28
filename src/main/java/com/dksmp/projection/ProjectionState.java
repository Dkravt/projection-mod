package com.dksmp.projection;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.network.packet.Packet;
import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

public final class ProjectionState {

    // ================= НАСТРОЙКИ (меняй тут) =================
    // Остальное (скорости, кадры, пауза между ударами) меняется в Mod Menu, см. ProjectionConfig
    /** Обычная скорость бега, с которой начинается разгон (блоков в секунду). */
    public static final double BASE_SPEED = 5.0;
    /** За сколько секунд скорость разгоняется до максимума. */
    public static final double RAMP_SECONDS = 3.0;
    /** С какой реальной скорости (блоков в секунду) начинают появляться кадры-афтеримиджи. */
    public static final double FRAME_MIN_SPEED = 8.0;
    /** Сколько "кадров" действий даёт скилл 2. */
    public static final int SKILL2_FRAMES = 24;
    /** Сколько секунд длится заряд, если включить скилл 1 в прыжке. */
    public static final int CHARGE_SECONDS = 5;
    /** Во сколько раз быстрее разгон во время заряда. */
    public static final double CHARGE_ACCEL_MULT = 3.0;
    /** С какой скорости (блоков в секунду) можно бегать по воде (скиллы 1 и 2). */
    public static final double WATER_WALK_SPEED = 30.0;
    /** При какой скорости скилла 1 (блоков в секунду) играет звук ggr. */
    public static final double MAX_SPEED_SOUND_AT = 100.0;
    /** Максимум проклятой энергии. */
    public static final double MAX_ENERGY = 100.0;
    /** Стоимость скиллов (единиц энергии за одно использование). */
    public static final double COST_SKILL1 = 10.0;
    public static final double COST_SKILL2 = 30.0;
    public static final double COST_SKILL3 = 20.0;
    /** Восстановление: 1 единица в секунду. */
    public static final double REGEN_PER_TICK = 1.0 / 20.0;
    /** За каждый удар по живому существу. */
    public static final double HIT_GAIN = 10.0;
    /** Цвет обводки вокруг тебя во время скилла 2 (RGB). */
    public static final int OUTLINE_COLOR = 0x4DA6FF;
    // =========================================================

    /** Один кадр-афтеримидж: где ты был и в какую сторону бежал. */
    public static final class Frame {
        public final Vec3d pos;
        public final float rotation; // поворот рамки вокруг вертикальной оси, в градусах (скилл 1)
        public final float bodyYaw;  // куда смотрело тело (призрак)
        public final float phase;    // фаза шага для позы призрака
        public final float pitch;    // наклон взгляда (для позы плавания)
        public final boolean swim;   // true = поза плавания (проклятый полёт)
        public final boolean ghost;  // true = синий призрачный силуэт, false = рамка (скилл 1)
        public int age = 0;

        /** Кадр-рамка скилла 1. */
        public Frame(Vec3d pos, float rotation) {
            this(pos, rotation, 0f, 0f, 0f, false, false);
        }

        /** Призрак скилла 2 (стоя). */
        public Frame(Vec3d pos, float rotation, float bodyYaw, float phase) {
            this(pos, rotation, bodyYaw, phase, 0f, false, true);
        }

        /** Призрак проклятого полёта (поза плавания). */
        public Frame(Vec3d pos, float yaw, float pitch, float phase, boolean swim) {
            this(pos, yaw, yaw, phase, pitch, swim, true);
        }

        private Frame(Vec3d pos, float rotation, float bodyYaw, float phase, float pitch,
                      boolean swim, boolean ghost) {
            this.pos = pos;
            this.rotation = rotation;
            this.bodyYaw = bodyYaw;
            this.phase = phase;
            this.pitch = pitch;
            this.swim = swim;
            this.ghost = ghost;
        }
    }

    // --- общее ---
    public static Vec3d lastPos = null;
    /** Счётчик тиков (для пауз между звуками). */
    public static int tickCounter = 0;
    public static int lastSoundTick = -1000;
    /** Идёт ли сейчас шлейф кадров скилла 1 (звук играет только в начале шлейфа). */
    public static boolean trailPlaying = false;
    /** Реально измеренная скорость по земле (блоков в секунду), для спидометра. */
    public static double measured = 0.0;
    /** Угасающие кадры (скилл 1, а также кадры скилла 2 после выпуска). */
    public static final ArrayDeque<Frame> frames = new ArrayDeque<>();

    // --- проклятая энергия ---
    public static double energy = MAX_ENERGY;
    /** Сколько тиков показывать надпись "мало энергии". */
    public static int noEnergyTicks = 0;

    // --- скилл 3: проклятый полёт ---
    public static boolean flightActive = false;
    public static int flightFrames = 0;

    // --- скилл 1 ---
    public static boolean active = false;
    public static double speed = 0.0;
    /** Достигнута ли скорость для звука ggr (чтобы звук играл один раз за разгон). */
    public static boolean maxSpeedReached = false;
    public static int lastMaxSoundTick = -1000;
    /** Сколько тиков ещё идёт заряд (скилл 1 включён в прыжке). */
    public static int chargeTicks = 0;
    /** Сколько тиков ещё длится вспышка света при заряде. */
    public static int flashTicks = 0;

    // --- скилл 2 ---
    public static boolean skill2Active = false;
    public static boolean skill2Frozen = false;
    public static int skill2Used = 0;
    public static Vec3d frozenPos = null;
    public static float skill2Fade = 0f;
    public static float lastRotation = 0f;
    /** Кадры скилла 2: не угасают, пока скилл не выключен. */
    public static final List<Frame> skill2Frames = new ArrayList<>();
    /** Задержанные пакеты движения. */
    public static final List<Packet<?>> queue = new ArrayList<>();
    /** Запомненные удары (id целей). */
    public static final List<Integer> attackQueue = new ArrayList<>();
    /** Удары, которые сейчас по очереди отправляются на сервер. */
    public static final List<Integer> pendingHits = new ArrayList<>();
    public static int hitCooldown = 0;
    /** true, пока мы сами отправляем запомненный удар (чтобы mixin его пропустил). */
    public static boolean releasing = false;

    public static void reset() {
        energy = MAX_ENERGY;
        noEnergyTicks = 0;
        flightActive = false;
        flightFrames = 0;
        lastPos = null;
        measured = 0.0;
        frames.clear();
        tickCounter = 0;
        lastSoundTick = -1000;
        trailPlaying = false;
        active = false;
        speed = 0.0;
        chargeTicks = 0;
        flashTicks = 0;
        maxSpeedReached = false;
        lastMaxSoundTick = -1000;
        skill2Active = false;
        skill2Frozen = false;
        skill2Used = 0;
        frozenPos = null;
        skill2Fade = 0f;
        skill2Frames.clear();
        queue.clear();
        attackQueue.clear();
        pendingHits.clear();
        hitCooldown = 0;
        releasing = false;
    }

    /** Списывает энергию за скилл. Если энергии не хватает, скилл не работает. */
    public static boolean tryPay(double cost) {
        if (energy + 1.0E-6 >= cost) {
            energy -= cost;
            return true;
        }
        noEnergyTicks = 40;
        return false;
    }

    /** Удар по живому существу возвращает энергию (только удар с полным откатом, чтобы нельзя было накликать). */
    public static void onHitLanded(PlayerEntity player, Entity target) {
        if (!(target instanceof LivingEntity)) return;
        if (releasing || player.getAttackCooldownProgress(0.5f) >= 0.9f) {
            energy = Math.min(MAX_ENERGY, energy + HIT_GAIN);
        }
    }

    /** Попытка удара во время скилла 2: запоминаем и тратим один кадр. */
    public static void onAttackAttempt(Entity target) {
        if (skill2Frozen || skill2Used >= SKILL2_FRAMES) return;
        attackQueue.add(target.getId());
        skill2Used++;
    }

    /** Нужна ли этой сущности обводка: только тебе, и только во время скилла 2. */
    public static boolean shouldOutline(Entity entity) {
        MinecraftClient client = MinecraftClient.getInstance();
        return client.player != null && entity == client.player && skill2Active;
    }

    private ProjectionState() {}
}
