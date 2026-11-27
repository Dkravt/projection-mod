package com.dksmp.projection;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Простые настройки мода. Файл: папка config/projection.json */
public final class ProjectionConfig {

    /** Максимальная скорость в блоках в секунду (10..50). */
    public static int maxSpeed = 50;
    /** Сколько кадров-афтеримиджей показывать за тобой (4..24). Меньше = меньше нагрузка на слабый ПК. */
    public static int frameCount = 24;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static class Data {
        int maxSpeed = 50;
        int frameCount = 24;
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
                maxSpeed = clamp(d.maxSpeed, 10, 50);
                frameCount = clamp(d.frameCount, 4, 24);
            }
        } catch (Exception e) {
            // Битый файл настроек: остаёмся на значениях по умолчанию
        }
    }

    public static void save() {
        Data d = new Data();
        d.maxSpeed = maxSpeed;
        d.frameCount = frameCount;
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
