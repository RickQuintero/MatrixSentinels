package com.matrixsentinels;

import com.matrixsentinels.registry.ModEntities;
import com.matrixsentinels.registry.ModItems;
import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;

/**
 * Matrix Sentinels — the machines that hunt players in The Real.
 *
 * Registers the Sentinel entity and its spawn egg. Attributes, spawn placement and the creative tab are in
 * {@link com.matrixsentinels.event.ModEventBusEvents}; the renderer is registered client-side in
 * {@link com.matrixsentinels.client.ClientModEvents}. Natural spawns come from the data-driven biome modifier
 * in data/matrixsentinels/neoforge/biome_modifier.
 */
@Mod(MatrixSentinels.MOD_ID)
public class MatrixSentinels {

    public static final String MOD_ID = "matrixsentinels";
    public static final Logger LOGGER = LogUtils.getLogger();

    public MatrixSentinels(IEventBus modBus) {
        ModEntities.ENTITIES.register(modBus);
        ModItems.ITEMS.register(modBus);
    }
}
