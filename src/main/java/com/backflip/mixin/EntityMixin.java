package com.backflip.mixin;

import com.backflip.TrickLook;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// Mid trick, the mouse turns the camera and not the player.
@Mixin(Entity.class)
public class EntityMixin {
	@Inject(method = "turn", at = @At("HEAD"), cancellable = true)
	private void backflip$turnCamera(double yaw, double pitch, CallbackInfo info) {
		if (TrickLook.active && (Object) this instanceof LocalPlayer player) {
			TrickLook.turn(player, (float) yaw * 0.15F, (float) pitch * 0.15F);
			info.cancel();
		}
	}
}
