package com.matrixsentinels.event;

import com.matrixsentinels.MatrixSentinels;
import com.matrixsentinels.entity.SentinelEntity;
import com.matrixsentinels.registry.ModEntities;
import com.matrixsentinels.registry.ModItems;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;

/** Mod-bus registration that runs on both client and server. */
@EventBusSubscriber(modid = MatrixSentinels.MOD_ID)
public final class ModEventBusEvents {

    private ModEventBusEvents() {}

    @SubscribeEvent
    public static void onAttributes(EntityAttributeCreationEvent event) {
        event.put(ModEntities.SENTINEL.get(), SentinelEntity.createAttributes().build());
    }

    /** Natural spawns: in the dark, on the ground, like other monsters. Where they spawn is set by the biome modifier. */
    @SubscribeEvent
    public static void onSpawnPlacements(RegisterSpawnPlacementsEvent event) {
        event.register(ModEntities.SENTINEL.get(), SpawnPlacementTypes.ON_GROUND,
            Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Monster::checkMonsterSpawnRules,
            RegisterSpawnPlacementsEvent.Operation.REPLACE);
    }

    @SubscribeEvent
    public static void onCreativeTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() == CreativeModeTabs.SPAWN_EGGS) {
            event.accept(ModItems.SENTINEL_SPAWN_EGG.get());
        }
    }
}
