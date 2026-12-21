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
import java.util.regex.Pattern;

public class AiConfig {
    public static final Path CONFIG_PATH = ClankyPaths.of("clanky_ai_config.json");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    /** Campos que escribe el bot mientras juega: viven en clanky_state.json (BotState), no en esta config. */
    static final java.util.Set<String> STATE_FIELDS = java.util.Set.of("hasHome", "homeX", "homeY", "homeZ");
    private static final Gson SAVE_GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping()
            .addSerializationExclusionStrategy(new com.google.gson.ExclusionStrategy() {
                @Override
                public boolean shouldSkipField(com.google.gson.FieldAttributes f) {
                    return f.getDeclaringClass() == AiConfig.class && STATE_FIELDS.contains(f.getName());
                }

                @Override
                public boolean shouldSkipClass(Class<?> clazz) {
                    return false;
                }
            })
            .create();
    private static final Pattern HOUSE_WORD_PATTERN = Pattern.compile(
            "\\b(casa|casita|hogar|refugio|vivienda|house|home|shelter|base\\s+(?:propia|fija|segura)|mi\\s+base|tu\\s+base)\\b");
    private static final Pattern HOUSE_NEGATION_PATTERN = Pattern.compile(
            "\\b(?:sin|no|olvida|evita|without)\\s+(?:construir\\s+|construyas\\s+|armar\\s+|hacer\\s+|hagas\\s+|tener\\s+|una\\s+|la\\s+|mi\\s+|tu\\s+)?(?:casa|casita|hogar|refugio|vivienda|house|home|shelter|base)\\b");

    public static final String DEFAULT_MAIN_GOAL =
            "SOBREVIVIR: no morir y experimentar el juego con libertad en este mundo con mods, interpretando el entorno y decidiendo que hacer.";
    public static final String DEFAULT_SHORT_TERM_GOAL =
            "Asegurar comida, herramientas basicas de madera/piedra y reconocer recursos, bloques y fauna del entorno cercano sin arriesgar la vida.";
    public static final String DEFAULT_MEDIUM_TERM_GOAL =
            "Conseguir o construir tu propia casa segura lejos de construcciones ajenas, mejorar equipo/hierro y explorar estructuras, cultivos y mecanicas de los mods del servidor.";
    public static final String DEFAULT_LONG_TERM_PLAN =
            "1) Herramientas piedra + comida segura -> 2) Casa con techo, cama y horno -> 3) Hierro, escudo y armadura completa -> 4) Diamante y encantamientos -> 5) Estructuras y progresion de mods.";

    public String endpoint = "http://127.0.0.1:8081/v1/chat/completions";
    public String model = "Qwen3-14B-Q4_K_M.gguf";
    public String persona = "realista";
    public String customSystemPrompt = "";
    public String triggerWord = "clanky";
    public String listenMode = "all"; // trigger | all | off
    // Jugadores que pueden controlar al bot con atajos de chat (stop, vida, objetivos, casa...). Vacio = nadie.
    public List<String> chatControllers = new ArrayList<>();
    public boolean autoReact = true;
    public int autoCooldownSeconds = 10;
    public boolean sendToServerChat = true;
    public int chatCooldownSeconds = 5;
    // Saludo automatico cuando entra un jugador al servidor (vacio = desactivado)
    public String joinGreeting = "Shallom";
    public int joinGreetingDelaySeconds = 10;
    public boolean autonomousLife = true;
    /** Destino del viaje: el campamento. */
    public int targetX = 0;
    public int targetZ = 3000;
    /** A cuantos bloques del destino se considera que llego. */
    public int arrivalRadius = 24;
    public String mainGoal = DEFAULT_MAIN_GOAL;
    public String shortTermGoal = DEFAULT_SHORT_TERM_GOAL;
    public String mediumTermGoal = DEFAULT_MEDIUM_TERM_GOAL;
    public String longTermPlan = DEFAULT_LONG_TERM_PLAN;
    public int lifeCycleSeconds = 15;
    public int walkingCycleSeconds = 30;
    public int autonomousChatCooldownSeconds = 180;
    public int maxHomeRadius = 120;
    public boolean hasHome = false;
    public int homeX = 0;
    public int homeY = 64;
    public int homeZ = 0;
    public double temperature = 0.65;
    public int maxTokens = 260;
    public int timeoutSeconds = 20;
    public boolean enableThinking = false;
    public int reasoningBudget = 0;
    /** top_p / top_k por pedido. 0 o menos = no se mandan y vale lo del script de llama-server. */
    public double topP = 0.0;
    /**
     * Juntar al amanecer la cama que puso el bot. Apagado por defecto: si la junta, pierde el punto de
     * respawn hasta la noche siguiente (muere de dia -> reaparece en el spawn del mundo).
     */
    public boolean pickUpOwnBed = false;
    /** Imprime en consola el prompt completo y la respuesta cruda del LLM en cada llamada (pesado: ~15 KB por llamada). */
    public boolean logFullPrompts = false;
    public int topK = 0;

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
            ClankyLog.err("[BaritoneAI] Hot-reload ignorado por JSON incompleto/invalido: " + e.getMessage());
            return null;
        }
    }

    public static AiConfig loadFrom(Path path, boolean saveIfNeeded) {
        AiConfig cfg = new AiConfig();
        boolean existed = Files.exists(path);
        if (existed) {
            try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
                AiConfig loaded = GSON.fromJson(reader, AiConfig.class);
                if (loaded != null) {
                    cfg = loaded;
                }
            } catch (Exception e) {
                ClankyLog.err("[BaritoneAI] Error leyendo config, usando valores por defecto: " + e.getMessage());
            }
        }
        cfg.sanitize();
        if (saveIfNeeded || !existed) {
            cfg.saveTo(path);
        }
        return cfg;
    }

    public void save() {
        saveTo(CONFIG_PATH);
    }

    /** JSON de la config sin los campos de estado (la casa va en clanky_state.json). */
    String toConfigJson() {
        return SAVE_GSON.toJson(this);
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
        if (autoCooldownSeconds < 10) autoCooldownSeconds = 10;
        if (chatCooldownSeconds < 1) chatCooldownSeconds = 1;
        if (joinGreeting == null) joinGreeting = "Shallom";
        joinGreeting = joinGreeting.trim();
        if (joinGreetingDelaySeconds < 0) joinGreetingDelaySeconds = 0;
        if (joinGreetingDelaySeconds > 300) joinGreetingDelaySeconds = 300;
        if (mainGoal == null || mainGoal.isBlank()) {
            mainGoal = DEFAULT_MAIN_GOAL;
        } else {
            mainGoal = mainGoal.trim();
        }
        if (shortTermGoal == null) {
            shortTermGoal = DEFAULT_SHORT_TERM_GOAL;
        } else {
            shortTermGoal = shortTermGoal.trim();
        }
        if (mediumTermGoal == null) {
            mediumTermGoal = DEFAULT_MEDIUM_TERM_GOAL;
        } else {
            mediumTermGoal = mediumTermGoal.trim();
        }
        if (longTermPlan == null || longTermPlan.isBlank()) {
            longTermPlan = DEFAULT_LONG_TERM_PLAN;
        } else {
            longTermPlan = longTermPlan.trim();
        }
        arrivalRadius = Math.max(4, Math.min(200, arrivalRadius));
        if (lifeCycleSeconds < 5) lifeCycleSeconds = 5;
        if (lifeCycleSeconds > 600) lifeCycleSeconds = 600;
        if (walkingCycleSeconds < 10) walkingCycleSeconds = 10;
        if (walkingCycleSeconds > 300) walkingCycleSeconds = 300;
        if (autonomousChatCooldownSeconds < 30) autonomousChatCooldownSeconds = 30;
        if (autonomousChatCooldownSeconds > 1800) autonomousChatCooldownSeconds = 1800;
        if (maxHomeRadius < 30) maxHomeRadius = 30;
        if (maxHomeRadius > 500) maxHomeRadius = 500;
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
            if (allowed != null && allowed.trim().equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    public boolean wantsHouseGoal() {
        if (hasHome) return false;
        String shortLower = (shortTermGoal == null ? "" : shortTermGoal).toLowerCase(Locale.ROOT);
        String medLower = (mediumTermGoal == null ? "" : mediumTermGoal).toLowerCase(Locale.ROOT);
        String mainLower = (mainGoal == null ? "" : mainGoal).toLowerCase(Locale.ROOT);
        if (HOUSE_NEGATION_PATTERN.matcher(shortLower).find()
                || HOUSE_NEGATION_PATTERN.matcher(medLower).find()
                || HOUSE_NEGATION_PATTERN.matcher(mainLower).find()) {
            return false;
        }
        String combined = mainLower + " " + shortLower + " " + medLower;
        if (HOUSE_WORD_PATTERN.matcher(combined).find()) {
            return true;
        }
        boolean noSpecificGoals = (shortTermGoal == null || shortTermGoal.isBlank())
                && (mediumTermGoal == null || mediumTermGoal.isBlank());
        return noSpecificGoals;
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
