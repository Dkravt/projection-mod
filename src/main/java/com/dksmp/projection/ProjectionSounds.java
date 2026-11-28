package com.dksmp.projection;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundEvent;
import net.minecraft.util.Identifier;

/** Свои звуки мода (файлы лежат в assets/projection/sounds, описаны в sounds.json). */
public final class ProjectionSounds {

    /** Появление афтеримиджей (скилл 1 и скилл 2): naoya-projection. */
    public static final SoundEvent AFTERIMAGE = SoundEvent.of(Identifier.of("projection", "afterimage"));
    /** Скилл 1 разогнался до 100 блоков в секунду: ggr. */
    public static final SoundEvent MAX_SPEED = SoundEvent.of(Identifier.of("projection", "maxspeed"));

    public static void play(MinecraftClient client, SoundEvent sound) {
        client.getSoundManager().play(PositionedSoundInstance.master(sound, 1.0f));
    }

    private ProjectionSounds() {}
}
