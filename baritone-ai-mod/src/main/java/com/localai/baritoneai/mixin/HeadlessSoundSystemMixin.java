package com.localai.baritoneai.mixin;

import net.minecraft.client.sound.SoundInstance;
import net.minecraft.client.sound.SoundSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SoundSystem.class)
public class HeadlessSoundSystemMixin {
    private static final boolean HEADLESS = Boolean.getBoolean("baritoneai.headless");

    @Inject(method = "play(Lnet/minecraft/client/sound/SoundInstance;)V", at = @At("HEAD"), cancellable = true)
    private void baritoneai$skipSoundPlay(SoundInstance sound, CallbackInfo ci) {
        if (HEADLESS) {
            ci.cancel();
        }
    }
}
