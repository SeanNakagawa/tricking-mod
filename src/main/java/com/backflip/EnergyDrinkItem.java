package com.backflip;

import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

// Two minutes of Height. Another can while it's active goes up a level, to a maximum of five.
public class EnergyDrinkItem extends Item {
	private static final int DURATION = 2 * 60 * 20;
	private static final int MAX_LEVEL = 5;

	public EnergyDrinkItem(Item.Properties properties) {
		super(properties);
	}

	@Override
	public ItemStack finishUsingItem(ItemStack stack, Level level, LivingEntity entity) {
		ItemStack left = super.finishUsingItem(stack, level, entity);
		if (!level.isClientSide()) {
			MobEffectInstance current = entity.getEffect(BackflipMod.HEIGHT);
			int amplifier = current == null ? 0 : Math.max(current.getAmplifier(), Math.min(MAX_LEVEL - 1, current.getAmplifier() + 1));
			entity.addEffect(new MobEffectInstance(BackflipMod.HEIGHT, DURATION, amplifier));
		}
		return left;
	}
}
