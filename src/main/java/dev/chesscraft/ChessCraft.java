package dev.chesscraft;

import dev.chesscraft.ui.MenuScreen;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.GameMenuScreen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.sound.SoundEvent;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

public final class ChessCraft implements ClientModInitializer {
    public static Config CONFIG = new Config();

    @Override
    public void onInitializeClient() {
        CONFIG = Config.load();
        // кнопка в главном меню и в меню паузы (Esc)
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (screen instanceof TitleScreen || screen instanceof GameMenuScreen) {
                Screens.getButtons(screen).add(ButtonWidget.builder(Text.literal("♞ Шахматы"),
                        b -> client.setScreen(new MenuScreen(screen))).dimensions(4, 4, 78, 20).build());
            }
        });
    }

    public static void sound(String id, float pitch) {
        if (CONFIG.sounds) MinecraftClient.getInstance().getSoundManager()
                .play(PositionedSoundInstance.ui(SoundEvent.of(Identifier.ofVanilla(id)), pitch));
    }
}
