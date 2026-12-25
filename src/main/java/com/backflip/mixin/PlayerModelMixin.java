package com.backflip.mixin;

import java.util.ArrayList;
import java.util.List;

import com.backflip.BackflipClient;
import com.backflip.BendableCube;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

// Gives player legs a knee and arms an elbow.
@Mixin(PlayerModel.class)
public abstract class PlayerModelMixin extends HumanoidModel<AvatarRenderState> {
	@Shadow
	@Final
	public ModelPart leftPants;
	@Shadow
	@Final
	public ModelPart rightPants;
	@Shadow
	@Final
	public ModelPart leftSleeve;
	@Shadow
	@Final
	public ModelPart rightSleeve;

	@Unique
	private List<BendableCube> backflip$left;
	@Unique
	private List<BendableCube> backflip$right;
	@Unique
	private List<BendableCube> backflip$leftElbow;
	@Unique
	private List<BendableCube> backflip$rightElbow;

	private PlayerModelMixin(ModelPart root) {
		super(root);
	}

	@Inject(method = "<init>", at = @At("TAIL"))
	private void backflip$addKnees(ModelPart root, boolean slim, CallbackInfo info) {
		backflip$left = new ArrayList<>();
		backflip$right = new ArrayList<>();
		backflip$swap(leftLeg, backflip$left);
		backflip$swap(leftPants, backflip$left);
		backflip$swap(rightLeg, backflip$right);
		backflip$swap(rightPants, backflip$right);
		backflip$leftElbow = new ArrayList<>();
		backflip$rightElbow = new ArrayList<>();
		backflip$swap(leftArm, backflip$leftElbow);
		backflip$swap(leftSleeve, backflip$leftElbow);
		backflip$swap(rightArm, backflip$rightElbow);
		backflip$swap(rightSleeve, backflip$rightElbow);
	}

	@Unique
	private static void backflip$swap(ModelPart part, List<BendableCube> found) {
		ModelPartAccessor access = (ModelPartAccessor) (Object) part;
		List<ModelPart.Cube> cubes = new ArrayList<>();
		for (ModelPart.Cube cube : access.backflip$getCubes()) {
			BendableCube bendable = new BendableCube(cube);
			found.add(bendable);
			cubes.add(bendable);
		}
		access.backflip$setCubes(cubes);
	}

	@Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)V", at = @At("RETURN"))
	private void backflip$bend(AvatarRenderState state, CallbackInfo info) {
		var player = Minecraft.getInstance().player;
		// Leg armor is its own solid model, so stay straight under it.
		boolean mine = player != null && state.id == player.getId()
				&& state.legsEquipment.isEmpty() && state.feetEquipment.isEmpty();
		float left = mine ? (float) Math.toRadians(BackflipClient.knee(false)) : 0;
		float right = mine ? (float) Math.toRadians(BackflipClient.knee(true)) : 0;
		backflip$left.forEach(cube -> cube.bend = left);
		backflip$right.forEach(cube -> cube.bend = right);
		// A chestplate has solid sleeves, and a held item stays at the end of a straight arm.
		boolean arms = player != null && state.id == player.getId() && state.chestEquipment.isEmpty();
		float leftElbow = arms && player.getOffhandItem().isEmpty() ? (float) Math.toRadians(-BackflipClient.elbow(false)) : 0;
		float rightElbow = arms && player.getMainHandItem().isEmpty() ? (float) Math.toRadians(-BackflipClient.elbow(true)) : 0;
		backflip$leftElbow.forEach(cube -> cube.bend = leftElbow);
		backflip$rightElbow.forEach(cube -> cube.bend = rightElbow);
	}
}
