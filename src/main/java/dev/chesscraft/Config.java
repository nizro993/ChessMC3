package dev.chesscraft;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

/** Настройки в config/chesscraft.json. Паролей и токенов здесь нет — только ник. */
public final class Config {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public String username = "";
    public boolean verified, sounds = true, coords = true, dots = true;
    public int pieces, board, level = 2, time, color;

    private static Path file() { return FabricLoader.getInstance().getConfigDir().resolve("chesscraft.json"); }

    public static Path engineDir() { return FabricLoader.getInstance().getConfigDir().resolve("chesscraft"); }

    public static Config load() {
        try {
            Files.createDirectories(engineDir());
            if (Files.exists(file())) {
                Config c = GSON.fromJson(Files.readString(file(), StandardCharsets.UTF_8), Config.class);
                if (c != null) return c;
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("[ChessCraft] настройки не прочитаны: " + e);
        }
        return new Config();
    }

    public void save() {
        try {
            Files.writeString(file(), GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (IOException e) {
            System.err.println("[ChessCraft] настройки не сохранены: " + e);
        }
    }

    /** Файл Stockfish, который пользователь сам положил в config/chesscraft/. */
    public static Path stockfish() {
        try (Stream<Path> files = Files.list(engineDir())) {
            Path found = files.filter(p -> {
                String n = p.getFileName().toString().toLowerCase(java.util.Locale.ROOT);
                return Files.isRegularFile(p) && n.startsWith("stockfish")
                        && !n.endsWith(".zip") && !n.endsWith(".tar") && !n.endsWith(".gz");
            }).findFirst().orElse(null);
            if (found != null) found.toFile().setExecutable(true);
            return found;
        } catch (IOException e) {
            return null;
        }
    }
}
