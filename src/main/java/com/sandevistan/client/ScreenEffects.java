package com.sandevistan.client;

import com.sandevistan.mixin.GameRendererAccessor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.util.Random;

/** Эффекты экрана: серый мир, виньетка, глитч, вспышка, таймер, предупреждение и киберпсихоз. */
public final class ScreenEffects {
    private static int appliedMode = 0;

    private ScreenEffects() {}

    public static void tick(MinecraftClient mc) {
        int mode = 0;
        if (mc.player != null) mode = ClientState.psychLeft > 0 ? 3 : ClientState.freezeMode;
        if (mode == appliedMode) return;
        if (mode == 0) {
            mc.gameRenderer.disablePostProcessor();
        } else {
            ((GameRendererAccessor) mc.gameRenderer).sande$loadPostProcessor(new Identifier("sandevistan",
                    mode == 3 ? "shaders/post/timestop_psy.json" : mode == 2 ? "shaders/post/timestop_ult.json" : "shaders/post/timestop.json"));
        }
        appliedMode = mode;
    }

    public static void render(DrawContext ctx) {
        MinecraftClient mc = MinecraftClient.getInstance();
        int w = ctx.getScaledWindowWidth(), h = ctx.getScaledWindowHeight();
        long now = System.currentTimeMillis();

        // вспышка при входе/выходе
        long since = now - ClientState.flashStart;
        if (since >= 0 && since < 450) {
            int a = (int) (190 * (1f - since / 450f));
            ctx.fill(0, 0, w, h, (a << 24) | (ClientState.flashColor & 0xFFFFFF));
        }

        if (ClientState.psychLeft > 0) {
            renderPsychosis(ctx, mc, w, h, now);
            return;
        }

        int mode = ClientState.freezeMode;
        if (mode == 0) return;
        boolean ult = mode == 2;
        boolean warn = ult && ClientState.freezeLeft <= 60 && (now / 200) % 2 == 0;

        // общий оттенок
        ctx.fill(0, 0, w, h, ult ? 0x30401020 : 0x28102848);

        // пульсирующая виньетка (жёлтая для Z, красная для ульта)
        int base = ult ? 0xFF2030 : 0xFFC81E;
        float pulse = 0.6f + 0.4f * (float) Math.sin(now / (warn ? 60.0 : 180.0));
        for (int i = 0; i < 28; i++) {
            float k = 1f - i / 28f;
            int a = (int) (k * k * (ult ? 150 : 110) * pulse);
            int c = (a << 24) | base;
            ctx.fill(0, i, w, i + 1, c);
            ctx.fill(0, h - 1 - i, w, h - i, c);
            ctx.fill(i, 0, i + 1, h, c);
            ctx.fill(w - 1 - i, 0, w - i, h, c);
        }

        // глитч-полосы
        Random rnd = new Random((now / 90) * 31 + 7);
        int bars = ult ? 7 : 4;
        for (int i = 0; i < bars; i++) {
            int y = rnd.nextInt(h);
            int bh = 1 + rnd.nextInt(4);
            int bx = rnd.nextInt(Math.max(1, w / 2));
            int bw = w / 4 + rnd.nextInt(Math.max(1, w / 2));
            int col = rnd.nextBoolean() ? 0x55FFD21F : 0x5540E6FF;
            ctx.fill(bx, y, bx + bw, y + bh, col);
        }
        // скан-линии
        for (int y = 0; y < h; y += 4) ctx.fill(0, y, w, y + 1, 0x12000000);

        // таймер
        int total = ult ? 200 : 100;
        float frac = Math.max(0f, Math.min(1f, ClientState.freezeLeft / (float) total));
        int bw = 140, bx = w / 2 - bw / 2, by = 22;
        ctx.fill(bx - 1, by - 1, bx + bw + 1, by + 5, 0xFF000000);
        ctx.fill(bx, by, bx + (int) (bw * frac), by + 4, ult ? (warn ? 0xFFFFFFFF : 0xFFFF3050) : 0xFFFFD21F);

        String secs = String.format("%.1f", ClientState.freezeLeft / 20f);
        String label;
        int color;
        if (warn) {
            label = Text.translatable("hud.sandevistan.psychosis_warning").getString() + " " + secs;
            color = 0xFFFF2040;
        } else {
            label = Text.translatable(ult ? "hud.sandevistan.timestop_ult" : "hud.sandevistan.timestop").getString() + "  " + secs;
            color = ult ? 0xFFFF6070 : 0xFFFFD21F;
        }
        ctx.drawCenteredTextWithShadow(mc.textRenderer, label, w / 2, 8, color);
        if (ult) {
            ctx.drawCenteredTextWithShadow(mc.textRenderer, Text.translatable("hud.sandevistan.ult_hint").getString(),
                    w / 2, 32, 0xFFFFFFFF);
        }
    }

    private static void renderPsychosis(DrawContext ctx, MinecraftClient mc, int w, int h, long now) {
        ctx.fill(0, 0, w, h, 0x45600010);

        for (int i = 0; i < 34; i++) {
            float k = 1f - i / 34f;
            int a = (int) (k * k * 190);
            int c = (a << 24) | 0xFF1030;
            ctx.fill(0, i, w, i + 1, c);
            ctx.fill(0, h - 1 - i, w, h - i, c);
            ctx.fill(i, 0, i + 1, h, c);
            ctx.fill(w - 1 - i, 0, w - i, h, c);
        }

        Random rnd = new Random(now / 45);
        for (int i = 0; i < 12; i++) { // глитч-полосы
            int y = rnd.nextInt(h);
            int bh = 1 + rnd.nextInt(6);
            int bx = rnd.nextInt(Math.max(1, w / 2));
            int bw = w / 5 + rnd.nextInt(Math.max(1, w / 2));
            int col = switch (rnd.nextInt(3)) { case 0 -> 0x66FF2040; case 1 -> 0x55FFFFFF; default -> 0x5540E6FF; };
            ctx.fill(bx, y, bx + bw, y + bh, col);
        }
        for (int i = 0; i < 70; i++) { // «шум»
            int x = rnd.nextInt(w), y = rnd.nextInt(h), sz = 2 + rnd.nextInt(5);
            ctx.fill(x, y, x + sz, y + sz * (1 + rnd.nextInt(2)), rnd.nextInt(3) == 0 ? 0x88FFFFFF : 0x66FF2040);
        }
        for (int y = 0; y < h; y += 3) ctx.fill(0, y, w, y + 1, 0x18000000);

        if ((now / 260) % 2 == 0) { // мигающая надпись
            MatrixStack ms = ctx.getMatrices();
            ms.push();
            ms.scale(2.5f, 2.5f, 1f);
            ctx.drawCenteredTextWithShadow(mc.textRenderer, Text.translatable("hud.sandevistan.psychosis").getString(),
                    (int) (w / 2 / 2.5f), (int) (h * 0.16f / 2.5f), 0xFFFF2040);
            ms.pop();
        }

        float frac = Math.max(0f, Math.min(1f, ClientState.psychLeft / 160f));
        int bw = 200, bx = w / 2 - bw / 2, by = h - 30;
        ctx.fill(bx - 1, by - 1, bx + bw + 1, by + 5, 0xFF000000);
        ctx.fill(bx, by, bx + (int) (bw * frac), by + 4, 0xFFFF2040);
        ctx.drawCenteredTextWithShadow(mc.textRenderer, String.format("%.1f", ClientState.psychLeft / 20f),
                w / 2, by - 12, 0xFFFFFFFF);
    }
}
