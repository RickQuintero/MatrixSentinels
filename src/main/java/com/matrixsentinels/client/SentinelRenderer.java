package com.matrixsentinels.client;

import com.matrixsentinels.entity.SentinelEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

/** Renders the Sentinel; the eyes, claw tips, side seams and collar core glow from sentinel_glowmask.png. */
public class SentinelRenderer extends GeoEntityRenderer<SentinelEntity> {

    public SentinelRenderer(EntityRendererProvider.Context context) {
        super(context, new SentinelModel());
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
        this.shadowRadius = 0.7f;
    }
}
