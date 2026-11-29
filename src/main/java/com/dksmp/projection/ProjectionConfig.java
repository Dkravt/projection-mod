package com.dksmp.projection;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Простые настройки мода. Файл: папка config/projection.json */
public final class ProjectionConfig {

    /** Максимальная скорость скилла 1 в блоках в секунду (10..100). */
    public static int maxSpeed = 100;
    /** Сколько кадров-афтеримиджей показывать за тобой (4..24). Меньше = меньше нагрузка на слабый ПК. */
    public static int frameCount = 24;
    /** Скорость движения во время скилла 2 (5..50 блоков в секунду). */
    public static int skill2Speed = 20;
    /** Скорость проклятого полёта (блоков в секунду, 5..60). */
    public static int flightSpeed = 25;
    /** Показывать ли полоску проклятой энергии над хотбаром (сама энергия работает в любом случае). */
    public static boolean showEnergy = true;
    /** Пауза между запомненными ударами при выпуске (тики, 2..20). 10 тиков = неуязвимость цели после удара. */
    public static int hitInterval = 10;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static class Data {
        int maxSpeed = 100;
        int frameCount = 24;
        int skill2Speed = 20;
        int flightSpeed = 25;
        boolean showEnergy = true;
        int hitInterval = 10;
    }

    private static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("projection.json");
    }

    public static void load() {
        Path p = path();
        if (!Files.exists(p)) {
            save();
            return;
        }
        try {
            Data d = GSON.fromJson(Files.readString(p), Data.class);
            if (d != null) {
                maxSpeed = clamp(d.maxSpeed, 10, 100);
                frameCount = clamp(d.frameCount, 4, 24);
                skill2Speed = clamp(d.skill2Speed, 5, 50);
                flightSpeed = clamp(d.flightSpeed, 5, 60);
                showEnergy = d.showEnergy;
                hitInterval = clamp(d.hitInterval, 2, 20);
            }
        } catch (Exception e) {
            // Битый файл настроек: остаёмся на значениях по умолчанию
        }
    }

    public static void save() {
        Data d = new Data();
        d.maxSpeed = maxSpeed;
        d.frameCount = frameCount;
        d.skill2Speed = skill2Speed;
        d.flightSpeed = flightSpeed;
        d.showEnergy = showEnergy;
        d.hitInterval = hitInterval;
        try {
            Files.writeString(path(), GSON.toJson(d));
        } catch (IOException e) {
            // Не получилось сохранить: не страшно
        }
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private ProjectionConfig() {}
}
