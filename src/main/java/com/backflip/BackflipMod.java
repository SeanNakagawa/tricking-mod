package com.backflip;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.Consumables;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.PushReaction;

public class BackflipMod implements ModInitializer {
	// Every flip goes one block higher per level. The jump itself is worked out in BackflipClient.
	public static final Holder<MobEffect> HEIGHT = Registry.registerForHolder(BuiltInRegistries.MOB_EFFECT,
			Identifier.fromNamespaceAndPath("backflip", "height"), new HeightEffect());

	private static class HeightEffect extends MobEffect {
		HeightEffect() {
			super(MobEffectCategory.BENEFICIAL, 0x37E0FF);
		}
	}

	@Override
	public void onInitialize() {
		List<Item> floors = new ArrayList<>();
		for (DyeColor color : DyeColor.values()) {
			// Blue keeps the original id, so floors you already placed stay put.
			String name = color == DyeColor.BLUE ? "spring_floor" : color.getSerializedName() + "_spring_floor";
			floors.add(registerBlock(name, SpringFloorBlock::new,
					BlockBehaviour.Properties.of().strength(0.8F).sound(SoundType.WOOL).noOcclusion()));
		}
		Item trampoline = registerBlock("trampoline", TrampolineBlock::new, BlockBehaviour.Properties.of()
				.strength(0.8F).sound(SoundType.WOOL).noOcclusion().pushReaction(PushReaction.IMMOVEABLE));
		Identifier drinkId = Identifier.fromNamespaceAndPath("backflip", "energy_drink");
		Item drink = Registry.register(BuiltInRegistries.ITEM, drinkId, new EnergyDrinkItem(new Item.Properties()
				.setId(ResourceKey.create(Registries.ITEM, drinkId)).stacksTo(16)
				.component(DataComponents.CONSUMABLE, Consumables.defaultDrink().build())));
		Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, Identifier.fromNamespaceAndPath("backflip", "tricking"),
				FabricCreativeModeTab.builder()
						.title(Component.translatable("itemGroup.backflip.tricking"))
						.icon(() -> new ItemStack(floors.get(DyeColor.BLUE.ordinal())))
						.displayItems((context, output) -> {
							output.accept(trampoline);
							output.accept(drink);
							floors.forEach(output::accept);
						})
						.build());
	}

	private static Item registerBlock(String name, Function<BlockBehaviour.Properties, Block> maker,
			BlockBehaviour.Properties properties) {
		Identifier id = Identifier.fromNamespaceAndPath("backflip", name);
		Block block = Registry.register(BuiltInRegistries.BLOCK, id,
				maker.apply(properties.setId(ResourceKey.create(Registries.BLOCK, id))));
		return Registry.register(BuiltInRegistries.ITEM, id, new BlockItem(block,
				new Item.Properties().setId(ResourceKey.create(Registries.ITEM, id)).useBlockDescriptionPrefix()));
	}
}
