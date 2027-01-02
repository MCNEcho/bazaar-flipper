package com.bazaarflipper.mixin;

import com.bazaarflipper.client.NoRenderController;
import net.minecraft.client.Camera;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.ParticlesRenderState;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Suppresses new particle/emitter enqueueing and particle render extraction while Low-Power
 * No-Render AFK mode is active. Intentionally leaves ParticleEngine.tick() running so any
 * pre-existing queues drain cleanly with zero memory leak over long AFK sessions.
 */
@Mixin(ParticleEngine.class)
public class ParticleEngineMixin {
    @Unique
    private static volatile boolean bazaarFlipper$addLogged = false;
    @Unique
    private static volatile boolean bazaarFlipper$extractLogged = false;

    @Inject(method = "add(Lnet/minecraft/client/particle/Particle;)V", at = @At("HEAD"), cancellable = true, require = 0)
    private void bazaarFlipper$cancelParticleAdd(Particle particle, CallbackInfo ci) {
        if (!bazaarFlipper$addLogged) {
            bazaarFlipper$addLogged = true;
            NoRenderController.INSTANCE.recordMixinHook("ParticleEngine.add");
        }
        if (NoRenderController.INSTANCE.isRenderingSuppressed()) {
            ci.cancel();
        }
    }

    @Inject(
        method = "createTrackingEmitter(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/particles/ParticleOptions;)V",
        at = @At("HEAD"),
        cancellable = true,
        require = 0
    )
    private void bazaarFlipper$cancelTrackingEmitter(Entity entity, ParticleOptions options, CallbackInfo ci) {
        if (NoRenderController.INSTANCE.isRenderingSuppressed()) {
            ci.cancel();
        }
    }

    @Inject(
        method = "createTrackingEmitter(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/particles/ParticleOptions;I)V",
        at = @At("HEAD"),
        cancellable = true,
        require = 0
    )
    private void bazaarFlipper$cancelTimedTrackingEmitter(Entity entity, ParticleOptions options, int lifetime, CallbackInfo ci) {
        if (NoRenderController.INSTANCE.isRenderingSuppressed()) {
            ci.cancel();
        }
    }

    @Inject(
        method = "extract(Lnet/minecraft/client/renderer/state/level/ParticlesRenderState;Lnet/minecraft/client/renderer/culling/Frustum;Lnet/minecraft/client/Camera;F)V",
        at = @At("HEAD"),
        cancellable = true,
        require = 0
    )
    private void bazaarFlipper$cancelParticleExtract(
        ParticlesRenderState state,
        Frustum frustum,
        Camera camera,
        float partialTick,
        CallbackInfo ci
    ) {
        if (!bazaarFlipper$extractLogged) {
            bazaarFlipper$extractLogged = true;
            NoRenderController.INSTANCE.recordMixinHook("ParticleEngine.extract");
        }
        if (NoRenderController.INSTANCE.isRenderingSuppressed()) {
            ci.cancel();
        }
    }
}
