package com.bazaarflipper.mixin;

import com.bazaarflipper.client.NoRenderController;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Prevents vanilla Options.save() calls (e.g. F11 fullscreen, F3+P, narrator key, or shutdown)
 * from ever writing temporary Low-Power No-Render values (10 FPS, 2-chunk render distance) into
 * options.txt by swapping the original user options back in around the disk write.
 */
@Mixin(Options.class)
public class OptionsMixin {
    @Inject(method = "save()V", at = @At("HEAD"), require = 0)
    private void bazaarFlipper$beforeOptionsSave(CallbackInfo ci) {
        NoRenderController.INSTANCE.onBeforeOptionsSave((Options) (Object) this);
    }

    @Inject(method = "save()V", at = @At("RETURN"), require = 0)
    private void bazaarFlipper$afterOptionsSave(CallbackInfo ci) {
        NoRenderController.INSTANCE.onAfterOptionsSave((Options) (Object) this);
    }
}
