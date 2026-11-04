package com.matrixsentinels.registry;

import com.matrixsentinels.MatrixSentinels;
import com.matrixsentinels.entity.SentinelEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModEntities {

    private ModEntities() {}

    public static final DeferredRegister<EntityType<?>> ENTITIES =
        DeferredRegister.create(Registries.ENTITY_TYPE, MatrixSentinels.MOD_ID);

    /** Hitbox covers the armoured body; the tentacles are visual only. */
    public static final DeferredHolder<EntityType<?>, EntityType<SentinelEntity>> SENTINEL =
        ENTITIES.register("sentinel", () -> EntityType.Builder.of(SentinelEntity::new, MobCategory.MONSTER)
            .sized(1.25f, 1.25f)
            .eyeHeight(0.8f)
            .clientTrackingRange(10)
            .build("sentinel"));
}
