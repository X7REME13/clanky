package com.localai.baritoneai.mixin;

import net.minecraft.client.render.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public class HeadlessGameRendererMixin {
    private static final boolean HEADLESS = Boolean.getBoolean("baritoneai.headless");

    @Inject(method = "renderWorld", at = @At("HEAD"), cancellable = true)
    private void baritoneai$skipWorldRender(CallbackInfo ci) {
        if (HEADLESS) {
            ci.cancel();
        }
    }
}
