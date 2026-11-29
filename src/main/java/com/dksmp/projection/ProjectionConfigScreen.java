package com.dksmp.projection;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.text.Text;

import java.util.function.IntConsumer;

/** Экран настроек, открывается из Mod Menu (кнопка настроек у мода). */
public class ProjectionConfigScreen extends Screen {

    private final Screen parent;

    public ProjectionConfigScreen(Screen parent) {
        super(Text.literal("Projection Sorcery"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int x = this.width / 2 - 100;
        int y = this.height / 6;

        this.addDrawableChild(new ConfigSlider(x, y, 200, "Макс. скорость (блоков/с)",
                10, 100, ProjectionConfig.maxSpeed, v -> ProjectionConfig.maxSpeed = v));
        this.addDrawableChild(new ConfigSlider(x, y + 28, 200, "Кадров-афтеримиджей",
                4, 24, ProjectionConfig.frameCount, v -> ProjectionConfig.frameCount = v));
        this.addDrawableChild(new ConfigSlider(x, y + 56, 200, "Скорость скилла 2 (блоков/с)",
                5, 50, ProjectionConfig.skill2Speed, v -> ProjectionConfig.skill2Speed = v));
        this.addDrawableChild(new ConfigSlider(x, y + 84, 200, "Скорость полёта (блоков/с)",
                5, 60, ProjectionConfig.flightSpeed, v -> ProjectionConfig.flightSpeed = v));
        this.addDrawableChild(new ConfigSlider(x, y + 112, 200, "Пауза между ударами (тики)",
                2, 20, ProjectionConfig.hitInterval, v -> ProjectionConfig.hitInterval = v));

        this.addDrawableChild(ButtonWidget.builder(energyLabel(), button -> {
                    ProjectionConfig.showEnergy = !ProjectionConfig.showEnergy;
                    button.setMessage(energyLabel());
                })
                .dimensions(x, y + 140, 200, 20)
                .build());

        this.addDrawableChild(ButtonWidget.builder(Text.literal("Готово"), button -> this.close())
                .dimensions(x, this.height - 40, 200, 20)
                .build());
    }

    private static Text energyLabel() {
        return Text.literal("Полоска проклятой энергии: " + (ProjectionConfig.showEnergy ? "ВКЛ" : "ВЫКЛ"));
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(this.textRenderer, this.title, this.width / 2, 20, 0xFFFFFF);
    }

    @Override
    public void close() {
        ProjectionConfig.save();
        this.client.setScreen(this.parent);
    }

    /** Ползунок с целыми значениями. */
    private static class ConfigSlider extends SliderWidget {
        private final String label;
        private final int min;
        private final int max;
        private final IntConsumer setter;

        ConfigSlider(int x, int y, int width, String label, int min, int max, int current, IntConsumer setter) {
            super(x, y, width, 20, Text.empty(), (current - min) / (double) (max - min));
            this.label = label;
            this.min = min;
            this.max = max;
            this.setter = setter;
            this.updateMessage();
        }

        private int intValue() {
            return this.min + (int) Math.round(this.value * (this.max - this.min));
        }

        @Override
        protected void updateMessage() {
            this.setMessage(Text.literal(this.label + ": " + this.intValue()));
        }

        @Override
        protected void applyValue() {
            this.setter.accept(this.intValue());
        }
    }
}
