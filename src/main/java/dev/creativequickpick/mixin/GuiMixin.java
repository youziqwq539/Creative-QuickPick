package dev.creativequickpick.mixin;

import dev.creativequickpick.CreativeQuickPick;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(Gui.class)
abstract class GuiMixin {
    // Replace the argument before the vanilla screen installs its inventory listener.
    @ModifyVariable(method = "setScreen", at = @At("HEAD"), argsOnly = true)
    private Screen quickpick$replaceInventory(Screen screen) {
        return CreativeQuickPick.replaceInventory(screen);
    }
}
