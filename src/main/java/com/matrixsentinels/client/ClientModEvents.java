package com.matrixsentinels.client;

import com.matrixsentinels.MatrixSentinels;
import com.matrixsentinels.registry.ModEntities;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Client-only registration; never loaded on a dedicated server. */
@EventBusSubscriber(modid = MatrixSentinels.MOD_ID, value = Dist.CLIENT)
public final class ClientModEvents {

    private ClientModEvents() {}

    @SubscribeEvent
    public static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.SENTINEL.get(), SentinelRenderer::new);
    }
}
