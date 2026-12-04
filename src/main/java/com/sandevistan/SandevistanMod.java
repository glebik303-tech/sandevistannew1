package com.sandevistan;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityCombatEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.item.v1.FabricItemSettings;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemGroups;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.Rarity;

public class SandevistanMod implements ModInitializer {
    public static final String MOD_ID = "sandevistan";
    public static final Identifier ABILITY_PACKET = new Identifier(MOD_ID, "ability");
    public static final Identifier SYNC_PACKET = new Identifier(MOD_ID, "sync");
    public static final Identifier FREEZE_PACKET = new Identifier(MOD_ID, "freeze");
    public static final Identifier ANIM_PACKET = new Identifier(MOD_ID, "anim");

    public static final Item IMPLANT = new SandevistanImplantItem(
            new FabricItemSettings().maxCount(1).rarity(Rarity.EPIC));

    /** Тело игрока в киберпсихозе. */
    public static final EntityType<CyberBodyEntity> BODY =
            EntityType.Builder.create(CyberBodyEntity::new, SpawnGroup.MISC)
                    .setDimensions(0.6f, 1.8f)
                    .maxTrackingRange(10)
                    .build("cyber_body");

    @Override
    public void onInitialize() {
        Registry.register(Registries.ITEM, new Identifier(MOD_ID, "sandevistan_implant"), IMPLANT);
        ItemGroupEvents.modifyEntriesEvent(ItemGroups.TOOLS).register(e -> e.add(IMPLANT));

        Registry.register(Registries.ENTITY_TYPE, new Identifier(MOD_ID, "cyber_body"), BODY);
        FabricDefaultAttributeRegistry.register(BODY, CyberBodyEntity.createBodyAttributes());

        ServerPlayNetworking.registerGlobalReceiver(ABILITY_PACKET, (server, player, handler, buf, sender) -> {
            int id = buf.readInt();
            server.execute(() -> Abilities.use(player, id));
        });

        ServerEntityCombatEvents.AFTER_KILLED_OTHER_ENTITY.register((world, entity, killed) -> {
            if (Abilities.suppressKills) return;
            if (!(entity instanceof ServerPlayerEntity sp)) return;
            if (Psychosis.isActive(sp.getUuid())) return; // убийства «тела» шкалу не заряжают
            if (killed == sp) return;
            if (!(killed instanceof MobEntity || killed instanceof PlayerEntity)) return;

            SandeState st = SandeState.get(world.getServer());
            SandeState.P p = st.of(sp.getUuid());
            if (!p.installed || p.kills >= Abilities.MAX_KILLS) return;

            p.kills++;
            st.markDirty();
            if (p.kills >= Abilities.MAX_KILLS) {
                sp.sendMessage(Text.translatable("msg.sandevistan.ult_ready"), true);
                sp.getServerWorld().playSound(null, sp.getBlockPos(), SoundEvents.ENTITY_PLAYER_LEVELUP,
                        SoundCategory.PLAYERS, 1f, 0.6f);
            }
        });

        TimeStop.init();
        Psychosis.init();
        ServerTickEvents.END_SERVER_TICK.register(Abilities::tick);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            Psychosis.shutdown(server);
            TimeStop.shutdown(server);
        });
    }
}
