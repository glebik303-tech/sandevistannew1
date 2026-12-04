package com.sandevistan.client;

import com.sandevistan.CyberBodyEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.render.entity.BipedEntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.feature.ArmorFeatureRenderer;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.render.entity.model.EntityModelLayers;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.client.util.DefaultSkinHelper;
import net.minecraft.util.Identifier;

import java.util.UUID;

/** Рисует «тело» киберпсихоза как игрока: со скином владельца, бронёй и предметом в руке. */
public class BodyRenderer extends BipedEntityRenderer<CyberBodyEntity, PlayerEntityModel<CyberBodyEntity>> {
    public BodyRenderer(EntityRendererFactory.Context ctx) {
        super(ctx, new PlayerEntityModel<>(ctx.getPart(EntityModelLayers.PLAYER), false), 0.5f);
        this.addFeature(new ArmorFeatureRenderer<>(this,
                new BipedEntityModel<>(ctx.getPart(EntityModelLayers.PLAYER_INNER_ARMOR)),
                new BipedEntityModel<>(ctx.getPart(EntityModelLayers.PLAYER_OUTER_ARMOR)),
                ctx.getModelManager()));
    }

    @Override
    public Identifier getTexture(CyberBodyEntity entity) {
        UUID id = entity.getOwnerUuid();
        if (id == null) return DefaultSkinHelper.getTexture();
        ClientPlayNetworkHandler h = MinecraftClient.getInstance().getNetworkHandler();
        PlayerListEntry entry = h == null ? null : h.getPlayerListEntry(id);
        return entry != null ? entry.getSkinTexture() : DefaultSkinHelper.getTexture(id);
    }
}
