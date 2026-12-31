package dev.chesscraft.net;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.chesscraft.ChessCraft;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/** Только чтение открытого Published-Data API chess.com: без пароля, cookie и токенов. */
public final class ChessCom {
    public static final String API = "https://api.chess.com/pub/";
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build();

    public static CompletableFuture<JsonObject> get(String url) {
        String who = ChessCraft.CONFIG.username.isEmpty() ? "anonymous" : ChessCraft.CONFIG.username;
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20))
                .header("User-Agent", "ChessCraft-MinecraftMod/1.0 (username: " + who + ")")
                .header("Accept", "application/json").GET().build();
        return HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenApply(r -> {
            int code = r.statusCode();
            if (code == 404 || code == 410) throw new IllegalStateException("на chess.com такого нет");
            if (code == 429) throw new IllegalStateException("слишком много запросов, подожди минуту");
            if (code != 200) throw new IllegalStateException("chess.com ответил " + code);
            return JsonParser.parseString(r.body()).getAsJsonObject();
        });
    }

    public static CompletableFuture<JsonObject> player(String user, String suffix) {
        return get(API + "player/" + user.toLowerCase(Locale.ROOT) + suffix);
    }

    public static String str(JsonObject o, String key) {
        JsonElement e = o == null ? null : o.get(key);
        return e == null || !e.isJsonPrimitive() ? "" : e.getAsString();
    }

    public static JsonObject obj(JsonObject o, String key) {
        JsonElement e = o == null ? null : o.get(key);
        return e == null || !e.isJsonObject() ? null : e.getAsJsonObject();
    }

    public static String message(Throwable t) {
        while (t.getCause() != null && t instanceof java.util.concurrent.CompletionException) t = t.getCause();
        return t instanceof IllegalStateException ? t.getMessage() : "нет связи с chess.com";
    }
}
