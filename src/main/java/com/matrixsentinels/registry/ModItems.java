package com.matrixsentinels.registry;

import com.matrixsentinels.MatrixSentinels;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModItems {

    private ModItems() {}

    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MatrixSentinels.MOD_ID);

    /** Gunmetal egg with machine-red spots. */
    public static final DeferredItem<DeferredSpawnEggItem> SENTINEL_SPAWN_EGG = ITEMS.register("sentinel_spawn_egg",
        () -> new DeferredSpawnEggItem(ModEntities.SENTINEL, 0x1E2124, 0xFF2A1F, new Item.Properties()));
}
