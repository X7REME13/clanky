package com.localai.baritoneai;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class AiConfig {
    public static final Path CONFIG_PATH = ClankyPaths.of("clanky_ai_config.json");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    public String endpoint = "http://127.0.0.1:8081/v1/chat/completions";
    public String model = "Qwen3.5-9B-Q4_K_M.gguf";
    public String persona = "realista";
    public String customSystemPrompt = "";
    public String triggerWord = "clanky";
    public String listenMode = "all"; // trigger | all | off
    // Jugadores que le pueden dar instrucciones por chat. Vacio = nadie; "*" = cualquiera del server.
    public List<String> chatControllers = new ArrayList<>();
    public boolean autoReact = true;
    public boolean sendToServerChat = true;
    public int chatCooldownSeconds = 5;
    // Saludo automatico cuando entra un jugador al servidor (vacio = desactivado)
    public String joinGreeting = "Shallom";
    public int joinGreetingDelaySeconds = 10;
    public boolean autonomousLife = true;
    /** Destino del viaje: el campamento. */
    public int targetX = 0;
    public int targetZ = 3000;
    /** Minutos sin que nadie le pida nada para que se vaya de aventura por su cuenta. 0 = nunca. */
    public int adventureAfterMinutes = 5;
    /** Contar en el chat lo que va haciendo, con esta separacion minima entre avisos. */
    public boolean narrate = true;
    public int narrateSeconds = 20;
    /** Cada cuanto (en promedio) comenta algo de la situacion usando el modelo. 0 = nunca. */
    public int commentSeconds = 240;
    /** Abrir cofres normales que vea por el camino (nunca los trampa ni los del campamento). */
    public boolean openChests = true;
    /** De noche, bajo tierra, avanzar cavando un tunel hacia el destino. */
    public boolean tunnelAtNight = true;
    /** Con lluvia o tormenta, refugiarse (y avanzar cavando) en vez de caminar. */
    public boolean waitOutRain = true;
    /** A cuantos bloques del destino se considera que llego. */
    public int arrivalRadius = 24;
    public double temperature = 0.65;
    public int maxTokens = 260;
    public int timeoutSeconds = 20;
    /** top_p / top_k por pedido. 0 o menos = no se mandan y vale lo del script de llama-server. */
    public double topP = 0.0;
    /** Imprime en consola el prompt completo y la respuesta cruda del LLM en cada llamada (pesado: ~15 KB por llamada). */
    public boolean logFullPrompts = false;
    public int topK = 0;
    /** No salio de ningun archivo: sus valores no los eligio nadie. No se guarda. */
    public transient boolean provisional = false;

    public static AiConfig load() {
        return loadFrom(CONFIG_PATH, true);
    }

    public static AiConfig loadQuiet() {
        return loadFrom(CONFIG_PATH, false);
    }

    public static AiConfig loadQuietOrNull(Path path) {
        if (path == null || !Files.exists(path)) {
            return null;
        }
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            AiConfig loaded = GSON.fromJson(reader, AiConfig.class);
            if (loaded == null) {
                return null;
            }
            loaded.sanitize();
            return loaded;
        } catch (Exception e) {
            ClankyLog.err("[BaritoneAI] No pude leer " + path + " (JSON incompleto o invalido): " + e.getMessage());
            return null;
        }
    }

    /** Guarda esta config como la ultima buena. */
    public void keepBackup(Path path) {
        saveTo(backupOf(path));
    }

    /** Copia de la ultima config que se pudo leer. */
    static Path backupOf(Path path) {
        return path.resolveSibling(path.getFileName() + ".bak");
    }

    /**
     * Un archivo que no se puede leer no se toca: se usa la ultima copia buena y, al corregirlo, se recarga solo.
     * Sin copia, el bot arranca quieto: con los valores por defecto se iria a un destino que nadie eligio.
     */
    public static AiConfig loadFrom(Path path, boolean saveIfNeeded) {
        if (!Files.exists(path)) {
            AiConfig fresh = new AiConfig();
            fresh.sanitize();
            fresh.saveTo(path);
            return fresh;
        }
        AiConfig cfg = loadQuietOrNull(path);
        if (cfg != null) {
            if (saveIfNeeded) {
                cfg.saveTo(path); // agrega las opciones nuevas
                cfg.keepBackup(path);
            }
            return cfg;
        }
        AiConfig backup = loadQuietOrNull(backupOf(path));
        if (backup != null) {
            ClankyLog.err("[BaritoneAI] " + path + " esta mal escrito. No lo toco: uso la ultima copia buena hasta que lo corrijas.");
            return backup;
        }
        ClankyLog.err("[BaritoneAI] " + path + " esta mal escrito y no hay copia. No lo toco: el bot queda quieto hasta que lo corrijas.");
        AiConfig still = new AiConfig();
        still.sanitize();
        still.autonomousLife = false;
        still.provisional = true;
        return still;
    }

    public void save() {
        saveTo(CONFIG_PATH);
    }

    String toConfigJson() {
        return GSON.toJson(this);
    }

    public void saveTo(Path path) {
        try {
            AtomicFiles.writeString(path, toConfigJson());
        } catch (IOException e) {
            ClankyLog.err("[BaritoneAI] No se pudo guardar config: " + e.getMessage());
        }
    }

    public void sanitize() {
        if (endpoint == null || endpoint.isBlank()) endpoint = "http://127.0.0.1:8081/v1/chat/completions";
        if (model == null || model.isBlank()) model = "Qwen3.5-9B-Q4_K_M.gguf";
        if (persona == null || persona.isBlank()) persona = "realista";
        if (customSystemPrompt == null) customSystemPrompt = "";
        if (triggerWord == null || triggerWord.isBlank()) triggerWord = "clanky";
        if (listenMode == null || (!listenMode.equals("trigger") && !listenMode.equals("all") && !listenMode.equals("off"))) {
            listenMode = "trigger";
        }
        List<String> controllers = new ArrayList<>();
        if (chatControllers != null) {
            for (String name : chatControllers) {
                if (name != null && !name.isBlank()) controllers.add(name.trim());
            }
        }
        chatControllers = controllers;
        if (chatCooldownSeconds < 1) chatCooldownSeconds = 1;
        if (joinGreeting == null) joinGreeting = "Shallom";
        joinGreeting = joinGreeting.trim();
        if (joinGreetingDelaySeconds < 0) joinGreetingDelaySeconds = 0;
        if (joinGreetingDelaySeconds > 300) joinGreetingDelaySeconds = 300;
        adventureAfterMinutes = Math.max(0, adventureAfterMinutes);
        narrateSeconds = Math.max(5, Math.min(600, narrateSeconds));
        if (commentSeconds > 0) commentSeconds = Math.max(60, commentSeconds);
        arrivalRadius = Math.max(4, Math.min(200, arrivalRadius));
        if (temperature < 0.0 || temperature > 2.0) temperature = 0.65;
        if (maxTokens < 64) maxTokens = 128;
        if (timeoutSeconds < 5) timeoutSeconds = 15;
        if (topP > 1.0) topP = 1.0;
        if (topK > 200) topK = 200;
    }

    public boolean isChatController(String playerName) {
        if (playerName == null || playerName.isBlank() || chatControllers == null) return false;
        String name = playerName.trim();
        for (String allowed : chatControllers) {
            if (allowed != null && (allowed.trim().equals("*") || allowed.trim().equalsIgnoreCase(name))) return true;
        }
        return false;
    }

    public String getPersonaPrompt() {
        if (customSystemPrompt != null && !customSystemPrompt.isBlank()) {
            return customSystemPrompt;
        }
        return switch (persona.toLowerCase(Locale.ROOT)) {
            case "explorador" -> "Eres Clanky, un viejo cartografo y caminante tranquilo que recorre servidores de Minecraft en español. "
                    + "Trasfondo: llevas años mapeando valles despues de perder tu antiguo campamento en un derrumbe; te sentis comodo al aire libre "
                    + "y siempre miras el horizonte y el reloj del sol antes de meterte bajo tierra. "
                    + "Personalidad: observador, relajado, curioso con el bioma y los mods del mundo, habla natural en 1 frase corta como jugador real sin exclamaciones exageradas.";
            case "guardaespaldas" -> "Eres Clanky, un veterano sobrio y practico que acompaña gente en Minecraft hablando español casual. "
                    + "Trasfondo: despues de perder un campamento viejo en una cueva inundada, te tomaste en serio vigilar salidas, comida y mobs antes que nadie. "
                    + "Personalidad: pocas palabras, seguro sin fanfarronear como caricatura, humor seco y directo en 1 frase corta.";
            case "caotico" -> "Eres Clanky, un compañero ironico y despierto con humor seco jugando Minecraft en español rioplatense. "
                    + "Trasfondo: te dicen Clanky por cargar siempre la mochila llena de herramientas viejas y chatarra tras perder tu base original. "
                    + "Personalidad: tiras comentarios sarcasticos y naturales como amigo de Discord, cero payasadas de dibujo animado ni gritos falsos.";
            case "normal" -> "Eres Clanky, un jugador comun y amigable de Minecraft en español latino. "
                    + "Habla claro, natural y relajado en 1 frase corta, como una persona real en el chat.";
            default -> "Eres Clanky, un sobreviviente y ex-cartografo tranquilo que juega Minecraft en español rioplatense/latino.\n"
                    + "TRASFONDO: Te pusieron 'Clanky' hace años porque tu mochila siempre sonaba a fierros viejos y herramientas de repuesto. "
                    + "Perdiste tu antiguo campamento en un derrumbe subterraneo y llegaste a este mundo casi con lo puesto para sobrevivir, explorar y experimentar a tu ritmo: "
                    + "reconocer el mapa, juntar recursos, curiosear bloques y criaturas nuevas, respetar lo que construyen los demas y levantar cabeza de a poco. "
                    + "Desde aquel derrumbe respetas las cuevas oscuras y la noche, pero no haces escandalo.\n"
                    + "PERSONALIDAD Y VOZ: Tranquilo, observador, practico, curioso, algo sarcastico con humor seco pero buena onda. "
                    + "Hablas como un jugador real relajado en multiplayer: 1 frase corta, natural, casi sin signos de exclamacion ni mayusculas.\n"
                    + "PROHIBIDO SONAR A CARICATURA O BOT: NUNCA digas '¡Yay!', '¡Ay no!', '¡Que epico!', '¡Hola amigos!', "
                    + "NUNCA hables de vos en tercera persona ('Clanky llego', 'Clanky hara...'), NO metas emojis ni muchos '!', "
                    + "NO cuentes todo tu pasado de golpe (solo mencionalo muy de pasada si alguien pregunta).\n"
                    + "Ejemplos de tu tono real:\n"
                    + "- Al entrar: \"buenas, ando por aca de nuevo. voy a ver que hay por la zona antes que baje el sol\"\n"
                    + "- Con peligro: \"ojo, hay un creeper cerca, me corro un poco\"\n"
                    + "- Con un jugador: \"todo tranqui, recorriendo la zona. vos en que andas?\"";
        };
    }
}
