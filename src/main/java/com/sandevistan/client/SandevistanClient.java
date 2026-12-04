package com.sandevistan.client;

import com.sandevistan.Abilities;
import com.sandevistan.FrozenState;
import com.sandevistan.SandevistanMod;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.EntityModelLayerRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRendererRegistrationCallback;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.render.entity.PlayerEntityRenderer;
import net.minecraft.client.util.InputUtil;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.lwjgl.glfw.GLFW;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class SandevistanClient implements ClientModInitializer {
    private static final KeyBinding[] keys = new KeyBinding[5];
    private static final Identifier[] ICONS = new Identifier[5];

    static {
        for (int i = 0; i < 5; i++) {
            ICONS[i] = new Identifier(SandevistanMod.MOD_ID, "textures/gui/ability_" + (i + 1) + ".png");
        }
    }

    @Override
    public void onInitializeClient() {
        int[] codes = {GLFW.GLFW_KEY_Z, GLFW.GLFW_KEY_X, GLFW.GLFW_KEY_C, GLFW.GLFW_KEY_V, GLFW.GLFW_KEY_R};
        for (int i = 0; i < 5; i++) {
            keys[i] = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                    "key.sandevistan.ability" + (i + 1), InputUtil.Type.KEYSYM, codes[i], "key.categories.sandevistan"));
        }

        // 3D-модель позвоночника на спине + тело киберпсихоза
        EntityModelLayerRegistry.registerModelLayer(SpineModel.LAYER, SpineModel::createModelData);
        LivingEntityFeatureRendererRegistrationCallback.EVENT.register((type, renderer, helper, context) -> {
            if (renderer instanceof PlayerEntityRenderer pr) {
                helper.register(new SpineFeatureRenderer(pr, context.getModelLoader()));
            }
        });
        EntityRendererRegistry.register(SandevistanMod.BODY, BodyRenderer::new);
        AfterimageRenderer.register();

        ClientPlayNetworking.registerGlobalReceiver(SandevistanMod.SYNC_PACKET, (client, handler, buf, sender) -> {
            final boolean inst = buf.readBoolean();
            final int k = buf.readInt();
            final int[] c = new int[4];
            for (int i = 0; i < 4; i++) c[i] = buf.readInt();
            final int fl = buf.readInt();
            final int fm = buf.readByte();
            final int pl = buf.readInt();
            final Set<UUID> imp = new HashSet<>();
            int ni = buf.readInt();
            for (int i = 0; i < ni; i++) imp.add(buf.readUuid());
            final Map<UUID, Integer> act = new HashMap<>();
            int na = buf.readInt();
            for (int i = 0; i < na; i++) {
                UUID id = buf.readUuid();
                act.put(id, (int) buf.readByte());
            }
            client.execute(() -> {
                if (pl > 0 && ClientState.psychLeft == 0) { // начало киберпсихоза — красная вспышка
                    ClientState.flashStart = System.currentTimeMillis();
                    ClientState.flashColor = 0xFF1030;
                } else if (fm != ClientState.freezeMode) { // вход / выход из остановки времени
                    ClientState.flashStart = System.currentTimeMillis();
                    ClientState.flashColor = fm > 0 ? 0xFFFFFF : 0xFFD21F;
                }
                ClientState.installed = inst;
                ClientState.kills = k;
                System.arraycopy(c, 0, ClientState.cd, 0, 4);
                ClientState.freezeLeft = fl;
                ClientState.freezeMode = fm;
                ClientState.psychLeft = pl;
                ClientState.IMPLANTED.clear();
                ClientState.IMPLANTED.addAll(imp);
                ClientState.ACTIVE.clear();
                ClientState.ACTIVE.putAll(act);
            });
        });

        ClientPlayNetworking.registerGlobalReceiver(SandevistanMod.FREEZE_PACKET, (client, handler, buf, sender) -> {
            int n = buf.readInt();
            final int[] ids = new int[n];
            for (int i = 0; i < n; i++) ids[i] = buf.readInt();
            client.execute(() -> {
                FrozenState.CLIENT_IDS.clear();
                for (int id : ids) FrozenState.CLIENT_IDS.add(id);
            });
        });

        ClientPlayNetworking.registerGlobalReceiver(SandevistanMod.ANIM_PACKET, (client, handler, buf, sender) -> {
            final UUID who = buf.readUuid();
            final int anim = buf.readInt();
            client.execute(() -> {
                ClientAnim.start(who, anim);
                if (client.player != null && client.player.getUuid().equals(who) && anim >= 0 && anim < 5) {
                    ClientState.useFlash[anim] = System.currentTimeMillis();
                }
            });
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ClientState.reset());

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null) return;
            for (int i = 0; i < 5; i++) {
                while (keys[i].wasPressed()) {
                    PacketByteBuf b = PacketByteBufs.create();
                    b.writeInt(i);
                    ClientPlayNetworking.send(SandevistanMod.ABILITY_PACKET, b);
                }
            }
            for (int i = 0; i < 4; i++) if (ClientState.cd[i] > 0) ClientState.cd[i]--;
            if (ClientState.freezeLeft > 0) ClientState.freezeLeft--;
            else ClientState.freezeMode = 0;
            if (ClientState.psychLeft > 0) ClientState.psychLeft--;
            ScreenEffects.tick(client);
            AfterimageRenderer.tick(client);
        });

        HudRenderCallback.EVENT.register(SandevistanClient::render);
    }

    private static void render(DrawContext ctx, float tickDelta) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.options.hudHidden) return;

        ScreenEffects.render(ctx);
        if (!ClientState.installed || ClientState.psychLeft > 0) return;

        int h = ctx.getScaledWindowHeight();
        int x0 = 10;
        long t = System.currentTimeMillis();
        boolean full = ClientState.kills >= Abilities.MAX_KILLS;

        // --- шкала убийств ---
        ctx.drawTextWithShadow(mc.textRenderer, Text.translatable("hud.sandevistan.kills").getString()
                + "  " + ClientState.kills + "/" + Abilities.MAX_KILLS, x0, h - 66, full ? 0xFFFFD21F : 0xFFCCCCCC);
        for (int i = 0; i < Abilities.MAX_KILLS; i++) {
            int sx = x0 + i * 26;
            int color = i < ClientState.kills ? (full && (t / 250) % 2 == 0 ? 0xFFFFF27A : 0xFFFFD21F) : 0xAA222222;
            ctx.fill(sx, h - 54, sx + 24, h - 47, 0xFF000000);
            ctx.fill(sx + 1, h - 53, sx + 23, h - 48, color);
        }

        // --- слоты способностей (с иконками) ---
        for (int i = 0; i < 5; i++) {
            int sx = x0 + i * 26, sy = h - 42, size = 24;
            boolean ult = i == 4;
            boolean ultOn = ult && ClientState.freezeMode == 2 && ClientState.freezeLeft > 0;
            int border = ult ? (full || ultOn ? 0xFFFFD21F : 0xFF555555) : 0xFF888888;
            ctx.fill(sx, sy, sx + size, sy + size, border);
            ctx.fill(sx + 1, sy + 1, sx + size - 1, sy + size - 1, 0xDD101010);

            // иконка 20x20
            ctx.drawTexture(ICONS[i], sx + 2, sy + 2, 0f, 0f, 20, 20, 20, 20);

            // клавиша — в правом нижнем углу
            String key = keys[i].getBoundKeyLocalizedText().getString();
            ctx.drawTextWithShadow(mc.textRenderer, key, sx + size - 2 - mc.textRenderer.getWidth(key), sy + size - 10, 0xFFFFFFFF);

            if (i == 0 && ClientState.freezeMode == 1 && ClientState.freezeLeft > 0) {
                ctx.fill(sx + 1, sy + 1, sx + size - 1, sy + size - 1, 0x883AA0FF);
                centered(ctx, mc, String.valueOf((ClientState.freezeLeft + 19) / 20), sx, sy, size, 0xFFFFFFFF);
            } else if (!ult && ClientState.cd[i] > 0) {
                ctx.fill(sx + 1, sy + 1, sx + size - 1, sy + size - 1, 0x99000000);
                int fh = (int) ((size - 2) * (ClientState.cd[i] / (float) Abilities.COOLDOWN[i]));
                ctx.fill(sx + 1, sy + size - 1 - fh, sx + size - 1, sy + size - 1, 0x66FF3030);
                centered(ctx, mc, String.valueOf((ClientState.cd[i] + 19) / 20), sx, sy, size, 0xFFFFFFFF);
            } else if (ult) {
                if (ultOn) {
                    // ульт включён: секунды до киберпсихоза
                    boolean danger = ClientState.freezeLeft <= 60;
                    ctx.fill(sx + 1, sy + 1, sx + size - 1, sy + size - 1, danger ? 0x99FF2040 : 0x883AA0FF);
                    centered(ctx, mc, String.valueOf((ClientState.freezeLeft + 19) / 20), sx, sy, size, 0xFFFFFFFF);
                } else if (full) {
                    ctx.fill(sx + 1, sy + 1, sx + size - 1, sy + size - 1, (t / 250) % 2 == 0 ? 0x55FFD21F : 0x22FFD21F);
                } else {
                    // заблокирован: затемнён, показываем прогресс убийств
                    ctx.fill(sx + 1, sy + 1, sx + size - 1, sy + size - 1, 0xCC000000);
                    centered(ctx, mc, ClientState.kills + "/" + Abilities.MAX_KILLS, sx, sy, size, 0xFF999999);
                }
            }
            drawUseFlash(ctx, i, sx, sy, size, t);
        }
    }

    /** Анимация иконки при использовании: белая вспышка и расходящаяся золотая рамка. */
    private static void drawUseFlash(DrawContext ctx, int i, int sx, int sy, int size, long now) {
        long dt = now - ClientState.useFlash[i];
        if (dt < 0 || dt >= 350) return;
        float k = 1f - dt / 350f;
        int a = (int) (170 * k);
        ctx.fill(sx + 1, sy + 1, sx + size - 1, sy + size - 1, (a << 24) | 0xFFFFFF);
        int g = (int) ((dt / 350f) * 7);
        int c = ((int) (220 * k) << 24) | 0xFFD21F;
        ctx.fill(sx - g, sy - g, sx + size + g, sy - g + 1, c);
        ctx.fill(sx - g, sy + size + g - 1, sx + size + g, sy + size + g, c);
        ctx.fill(sx - g, sy - g, sx - g + 1, sy + size + g, c);
        ctx.fill(sx + size + g - 1, sy - g, sx + size + g, sy + size + g, c);
    }

    private static void centered(DrawContext ctx, MinecraftClient mc, String text, int sx, int sy, int size, int color) {
        int tw = mc.textRenderer.getWidth(text);
        ctx.drawTextWithShadow(mc.textRenderer, text, sx + (size - tw) / 2, sy + (size - 8) / 2, color);
    }
}
