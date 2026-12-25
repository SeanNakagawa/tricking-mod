package com.backflip.mixin;

import com.backflip.TrickCamera;
import com.backflip.TrickLook;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// First person only: turns the camera around the middle of your body during a trick.
@Mixin(Camera.class)
public abstract class CameraMixin {
	private static final double BODY_CENTER = 0.703; // where the animations pivot, in blocks

	@Shadow
	private Entity entity;
	@Shadow
	private Vec3 position;
	@Shadow
	private boolean detached;
	@Shadow
	private float xRot;
	@Shadow
	private float yRot;
	@Shadow
	private int matrixPropertiesDirty;
	@Shadow
	@Final
	private Quaternionf rotation;
	@Shadow
	@Final
	private Vector3f forwards;
	@Shadow
	@Final
	private Vector3f up;
	@Shadow
	@Final
	private Vector3f left;

	@Shadow
	protected abstract void setPosition(Vec3 position);

	@Shadow
	protected abstract void setRotation(float yRot, float xRot);

	// Third person: orbit around the player without turning them.
	@Redirect(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getViewYRot(F)F"))
	private float backflip$orbit(Entity viewed, float partial) {
		return viewed.getViewYRot(partial) + (backflip$orbits(viewed) ? TrickLook.yaw(partial) : 0);
	}

	@Redirect(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getViewXRot(F)F"))
	private float backflip$tilt(Entity viewed, float partial) {
		return viewed.getViewXRot(partial) + (backflip$orbits(viewed) ? TrickLook.pitch() : 0);
	}

	private static boolean backflip$orbits(Entity viewed) {
		return viewed instanceof LocalPlayer && !Minecraft.getInstance().options.getCameraType().isFirstPerson();
	}

	@Inject(method = "alignWithEntity", at = @At("RETURN"))
	private void backflip$spin(float partial, CallbackInfo info) {
		if (detached || !(entity instanceof LocalPlayer player) || player.isPassenger() || player.isSleeping()) {
			return;
		}
		Quaternionf body = TrickCamera.view(yRot, partial);
		if (body == null) {
			if (TrickLook.yaw(partial) != 0 || TrickLook.pitch() != 0) {
				setRotation(yRot + TrickLook.yaw(partial), xRot + TrickLook.pitch());
			}
			return;
		}

		// Swing the eyes around the body's middle, stopping short of any wall or floor.
		Vec3 feet = player.getPosition(partial);
		double eyes = position.y - feet.y - BODY_CENTER;
		Vec3 middle = feet.add(0, BODY_CENTER, 0);
		Vector3f reach = body.transform(new Vector3f(0, (float) eyes, 0));
		Vec3 target = middle.add(reach.x, reach.y + TrickCamera.lift(), reach.z);
		Vec3 path = target.subtract(middle);
		double length = path.length();
		if (length > 0.01) {
			double room = 0.2;
			HitResult hit = player.level().clip(new ClipContext(middle, target.add(path.scale(room / length)),
					ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player));
			if (hit.getType() != HitResult.Type.MISS) {
				double free = Math.max(0, hit.getLocation().distanceTo(middle) - room);
				target = middle.add(path.scale(Math.min(length, free) / length));
			}
		}
		setPosition(target);

		rotation.set(body).rotateY((float) Math.toRadians(-TrickLook.yaw(partial)))
				.rotateX((float) Math.toRadians(-xRot - TrickLook.pitch()));
		rotation.transform(forwards.set(0, 0, -1));
		rotation.transform(up.set(0, 1, 0));
		rotation.transform(left.set(-1, 0, 0));
		// The game picks which chunks to draw from these angles, so they have to follow along.
		xRot = (float) -Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, forwards.y))));
		yRot = (float) Math.toDegrees(Math.atan2(-forwards.x, forwards.z));
		matrixPropertiesDirty |= 3;
	}
}
