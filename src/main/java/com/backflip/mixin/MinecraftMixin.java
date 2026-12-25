package com.backflip.mixin;

import com.backflip.BackflipClient;
import com.backflip.TrickLook;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// Mid trick, left and right click belong to your legs. No breaking, hitting or placing.
@Mixin(Minecraft.class)
public class MinecraftMixin {
	@Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
	private void backflip$leftClick(CallbackInfoReturnable<Boolean> info) {
		if (TrickLook.active) {
			BackflipClient.leftClicked = true;
			info.setReturnValue(false);
		}
	}

	@Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
	private void backflip$rightClick(CallbackInfo info) {
		if (TrickLook.active) {
			BackflipClient.rightClicked = true;
			info.cancel();
		}
	}

	@ModifyVariable(method = "continueAttack", at = @At("HEAD"), argsOnly = true)
	private boolean backflip$stopMining(boolean mining) {
		return mining && !TrickLook.active;
	}
}
