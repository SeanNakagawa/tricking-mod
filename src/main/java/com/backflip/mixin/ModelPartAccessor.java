package com.backflip.mixin;

import java.util.List;

import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ModelPart.class)
public interface ModelPartAccessor {
	@Accessor("cubes")
	List<ModelPart.Cube> backflip$getCubes();

	@Mutable
	@Accessor("cubes")
	void backflip$setCubes(List<ModelPart.Cube> cubes);
}
