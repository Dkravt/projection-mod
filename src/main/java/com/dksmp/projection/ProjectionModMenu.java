package com.dksmp.projection;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/** Подключение к Mod Menu: кнопка настроек у мода. */
public class ProjectionModMenu implements ModMenuApi {

    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return ProjectionConfigScreen::new;
    }
}
