package com.backflip.mixin;

import com.backflip.BackflipClient;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

// Ignores movement keys while you're committed to a trick.
@Mixin(LivingEntity.class)
public class TravelMixin {
	@ModifyVariable(method = "travel", at = @At("HEAD"), argsOnly = true)
	private Vec3 backflip$block(Vec3 input) {
		return BackflipClient.movementLocked && (Object) this instanceof LocalPlayer ? Vec3.ZERO : input;
	}
}
