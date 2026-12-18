package fr.tfot.weather.mixin;

import fr.tfot.weather.WeatherMod;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
public abstract class ServerLevelWeatherMixin {
    @Inject(method = "advanceWeatherCycle", at = @At("HEAD"), cancellable = true)
    private void tfot$managedDimensions(CallbackInfo ci) {
        // Only the source and unmanaged dimensions run the vanilla weather cycle.
        // Prevents contradictory packets and independent weather changes for destinations.
        if (WeatherMod.suppressDimensionCycle((ServerLevel) (Object) this)) ci.cancel();
    }
}
