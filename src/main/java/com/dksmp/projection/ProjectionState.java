package com.dksmp.projection;

import net.minecraft.util.math.Vec3d;

import java.util.ArrayDeque;

public final class ProjectionState {

    // ================= НАСТРОЙКИ (меняй тут) =================
    // Максимальная скорость и количество кадров меняются в Mod Menu (см. ProjectionConfig)
    /** Обычная скорость бега, с которой начинается разгон (блоков в секунду). */
    public static final double BASE_SPEED = 5.0;
    /** За сколько секунд скорость разгоняется до максимума. */
    public static final double RAMP_SECONDS = 3.0;
    /** С какой реальной скорости (блоков в секунду) начинают появляться кадры-афтеримиджи. */
    public static final double FRAME_MIN_SPEED = 8.0;
    // =========================================================

    /** Один кадр-афтеримидж: где ты был и в какую сторону бежал. */
    public static final class Frame {
        public final Vec3d pos;
        public final float rotation; // поворот рамки вокруг вертикальной оси, в градусах
        public int age = 0;

        public Frame(Vec3d pos, float rotation) {
            this.pos = pos;
            this.rotation = rotation;
        }
    }

    /** Скилл 1 включён. */
    public static boolean active = false;
    /** Скорость скилла (блоков в секунду). */
    public static double speed = 0.0;
    /** Реально измеренная скорость по земле (блоков в секунду), для спидометра. */
    public static double measured = 0.0;
    public static Vec3d lastPos = null;
    public static final ArrayDeque<Frame> frames = new ArrayDeque<>();

    public static void reset() {
        active = false;
        speed = 0.0;
        measured = 0.0;
        lastPos = null;
        frames.clear();
    }

    private ProjectionState() {}
}
