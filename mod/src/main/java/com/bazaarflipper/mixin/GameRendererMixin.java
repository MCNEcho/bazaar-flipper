package com.bazaarflipper.mixin;

import com.bazaarflipper.client.NoRenderController;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Suppresses 3D level extraction and GPU world rendering while Low-Power No-Render AFK mode is active,
 * while keeping GameRenderer.extract's GUI/HUD pipeline intact so the dark status overlay and automated
 * Bazaar container screens continue operating normally. Uses MixinExtras @WrapWithCondition with
 * require = 0 so other rendering mods (e.g. Sodium/Iris) compose cleanly without startup conflicts.
 */
@Mixin(GameRenderer.class)
public class GameRendererMixin {
    @Unique
    private static volatile boolean bazaarFlipper$extractLogged = false;
    @Unique
    private static volatile boolean bazaarFlipper$renderLogged = false;

    @WrapWithCondition(
        method = "extract(Lnet/minecraft/client/DeltaTracker;Z)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;extract(Lnet/minecraft/client/DeltaTracker;Lnet/minecraft/client/Camera;F)V"
        ),
        require = 0
    )
    private boolean bazaarFlipper$shouldExtractLevel(
        LevelExtractor instance,
        DeltaTracker deltaTracker,
        Camera camera,
        float partialTick
    ) {
        if (!bazaarFlipper$extractLogged) {
            bazaarFlipper$extractLogged = true;
            NoRenderController.INSTANCE.recordMixinHook("GameRenderer.extract");
        }
        return !NoRenderController.INSTANCE.isRenderingSuppressed();
    }

    @Inject(method = "renderLevel()V", at = @At("HEAD"), cancellable = true, require = 0)
    private void bazaarFlipper$cancelRenderLevel(CallbackInfo ci) {
        if (!bazaarFlipper$renderLogged) {
            bazaarFlipper$renderLogged = true;
            NoRenderController.INSTANCE.recordMixinHook("GameRenderer.renderLevel");
        }
        if (NoRenderController.INSTANCE.isRenderingSuppressed()) {
            ci.cancel();
        }
    }
}
