package com.localai.baritoneai;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.Hand;

import java.util.Locale;

public class EmoteController {
    private String activeEmote = "none";
    private int ticksLeft = 0;
    private int totalTicks = 0;
    private float startYaw = 0.0f;

    public boolean isActive() {
        return ticksLeft > 0 && !activeEmote.equals("none");
    }

    public void trigger(String emote) {
        if (emote == null) return;
        String norm = emote.trim().toLowerCase(Locale.ROOT);
        switch (norm) {
            case "dance" -> {
                activeEmote = "dance";
                totalTicks = 50;
                ticksLeft = 50;
            }
            case "spin" -> {
                activeEmote = "spin";
                totalTicks = 24;
                ticksLeft = 24;
                MinecraftClient client = MinecraftClient.getInstance();
                if (client.player != null) {
                    startYaw = client.player.getYaw();
                }
            }
            case "wave" -> {
                activeEmote = "wave";
                totalTicks = 24;
                ticksLeft = 24;
            }
            case "panic" -> {
                activeEmote = "panic";
                totalTicks = 30;
                ticksLeft = 30;
            }
            case "jump" -> {
                activeEmote = "jump";
                totalTicks = 30;
                ticksLeft = 30;
            }
            default -> {
                activeEmote = "none";
                ticksLeft = 0;
            }
        }
    }

    public void stop(MinecraftClient client) {
        activeEmote = "none";
        ticksLeft = 0;
        releaseKeys(client);
    }

    private void releaseKeys(MinecraftClient client) {
        if (client == null || client.options == null) return;
        client.options.jumpKey.setPressed(false);
        client.options.sneakKey.setPressed(false);
        client.options.backKey.setPressed(false);
    }

    public void tick(MinecraftClient client) {
        if (ticksLeft <= 0 || activeEmote.equals("none")) return;
        ClientPlayerEntity player = client.player;
        if (player == null) {
            stop(client);
            return;
        }

        int step = totalTicks - ticksLeft;
        switch (activeEmote) {
            case "dance" -> {
                client.options.sneakKey.setPressed((step % 8) < 4);
                client.options.jumpKey.setPressed((step % 14) < 2);
                player.setYaw(player.getYaw() + 14.0f);
                if (step % 6 == 0) {
                    player.swingHand(Hand.MAIN_HAND);
                }
            }
            case "spin" -> {
                float progress = (float) (step + 1) / (float) totalTicks;
                player.setYaw(startYaw + 360.0f * progress);
                client.options.jumpKey.setPressed(step < 3);
                if (step == 0 || step == 12) {
                    player.swingHand(Hand.MAIN_HAND);
                }
            }
            case "wave" -> {
                if (step % 6 == 0) {
                    player.swingHand(Hand.MAIN_HAND);
                }
            }
            case "panic" -> {
                float offset = (step % 6 < 3) ? 28.0f : -28.0f;
                player.setYaw(player.getYaw() + offset);
                client.options.jumpKey.setPressed((step % 10) < 2);
                client.options.backKey.setPressed(step < 14);
                if (step % 5 == 0) {
                    player.swingHand(Hand.MAIN_HAND);
                }
            }
            case "jump" -> {
                client.options.jumpKey.setPressed((step % 10) < 2);
            }
            default -> {
                stop(client);
                return;
            }
        }

        ticksLeft--;
        if (ticksLeft <= 0) {
            stop(client);
        }
    }
}
