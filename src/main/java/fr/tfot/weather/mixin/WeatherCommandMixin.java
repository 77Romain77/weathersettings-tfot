package fr.tfot.weather.mixin;

import fr.tfot.weather.WeatherMod;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.commands.WeatherCommand;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(WeatherCommand.class)
public abstract class WeatherCommandMixin {
    // Work on the actual vanilla handlers, including namespaced and nested execute commands.
    // The dispatcher still validates permissions and parses the optional duration normally.
    @ModifyVariable(method = {"setClear", "setRain", "setThunder"}, at = @At("HEAD"),
            argsOnly = true, ordinal = 0, require = 3)
    private static CommandSourceStack tfot$weatherCommandSource(CommandSourceStack source) {
        ServerLevel target = WeatherMod.weatherCommandTarget(source.getLevel());
        return target != null && target != source.getLevel() ? source.withLevel(target) : source;
    }

    @Inject(method = {"setClear", "setRain", "setThunder"}, at = @At("HEAD"), cancellable = true, require = 3)
    private static void tfot$preventForcedClearChanges(CommandSourceStack source, int duration,
                                                       CallbackInfoReturnable<Integer> cir) {
        if (WeatherMod.weatherCommandTarget(source.getLevel()) != null) return;
        // Never allow a forced-clear world's possibly shared LevelData to mutate source weather.
        // Also fail safely if the configured source world is unavailable.
        source.sendFailure(Component.literal("Weather cannot be changed from this dimension. Use the weather source or a synchronized dimension."));
        cir.setReturnValue(0);
    }
}
