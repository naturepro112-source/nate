package paynuke;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;

public class PayNuke implements ClientModInitializer {
    // Matches "Steve paid you $1,500" or "Steve paid you $ 2.5M".
    // Starts at the beginning of the line, so normal player chat can't fake it.
    private static final Pattern PAID = Pattern.compile(
            "^(\\.?\\w{1,16}) paid you \\$ ?([\\d,]+(?:\\.\\d+)?[KMBTkmbt]?)\\.?$");

    private static final long FLY_MS = 600;
    private static final long TOTAL_MS = 3000;
    private static final long CARD_MS = 8000;

    private record Payment(String name, String amount, long time) {}

    private final ArrayDeque<Payment> queue = new ArrayDeque<>();
    private final ArrayList<Payment> cards = new ArrayList<>();
    private Payment current;
    private long start;
    private boolean boomed;

    @Override
    public void onInitializeClient() {
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (overlay) return;
            String text = message.getString().replaceAll("§.", "").trim();
            Matcher m = PAID.matcher(text);
            if (m.matches()) add(m.group(1), m.group(2));
        });

        // Type /testnuke in game to try it without getting paid.
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(ClientCommands.literal("testnuke").executes(context -> {
                    add("Steve", "10M");
                    add("Alex", "1B");
                    return 1;
                })));

        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("paynuke", "nuke"), this::draw);
    }

    private void add(String name, String amount) {
        Payment payment = new Payment(name, amount.toUpperCase(), System.currentTimeMillis());
        queue.add(payment);
        cards.add(0, payment);
        if (cards.size() > 6) cards.remove(cards.size() - 1);
    }

    private void draw(GuiGraphicsExtractor g, DeltaTracker delta) {
        long now = System.currentTimeMillis();
        drawRocket(g, now);
        drawCards(g, now);
    }

    private void drawRocket(GuiGraphicsExtractor g, long now) {
        if (current == null) {
            current = queue.poll();
            if (current == null) return;
            start = now;
            boomed = false;
        }
        long t = now - start;
        if (t > TOTAL_MS) {
            current = null;
            return;
        }

        int w = g.guiWidth();
        int h = g.guiHeight();
        int cx = w / 2;
        float fly = Math.min(1f, t / (float) FLY_MS);
        int y = h + 10 - (int) ((h * 0.32f + 10) * fly);
        float fade = t > TOTAL_MS - 600 ? (TOTAL_MS - t) / 600f : 1f;

        if (t >= FLY_MS) {
            if (!boomed) {
                boomed = true;
                Minecraft.getInstance().getSoundManager().play(
                        SimpleSoundInstance.forUI(SoundEvents.GENERIC_EXPLODE.value(), 0.7f));
            }
            // blast: a haze over the screen with orange glow from the bottom
            float blast = Math.max(0f, 1f - (t - FLY_MS) / 2000f);
            g.fill(0, 0, w, h, color(0xFFF1DC, blast * 0.6f));
            g.fillGradient(0, h / 3, w, h, color(0xFF8A1E, 0f), color(0xFF8A1E, blast * 0.8f));
        }

        // rocket
        triangle(g, cx, y - 36, 12, 11, color(0xE8503A, fade));
        g.fill(cx - 12, y - 25, cx + 12, y + 14, color(0xF4F1E8, fade));
        triangle(g, cx - 16, y + 3, 5, 11, color(0xE8503A, fade));
        triangle(g, cx + 16, y + 3, 5, 11, color(0xE8503A, fade));
        int flame = (int) (now / 80 % 2) * 4;
        g.fill(cx - 6, y + 14, cx + 6, y + 19 + flame, color(0xFFC23C, fade));
        face(g, cx - 8, y - 17, 2, fade);

        if (t >= FLY_MS) {
            String first = current.name() + " paid you ";
            String money = "$ " + current.amount();
            var font = Minecraft.getInstance().font;
            int x = cx - (font.width(first) + font.width(money)) / 2;
            g.text(font, first, x, y + 28, color(0xFFFFFF, fade));
            g.text(font, money, x + font.width(first), y + 28, color(0x55FF55, fade));
        }
    }

    private void drawCards(GuiGraphicsExtractor g, long now) {
        cards.removeIf(c -> now - c.time() > CARD_MS);
        var font = Minecraft.getInstance().font;
        int y = 8;
        for (Payment c : cards) {
            long age = now - c.time();
            // slide in from the right, slide out at the end
            float in = Math.min(1f, Math.min(age, CARD_MS - age) / 250f);
            String money = "+$" + c.amount();
            int width = Math.max(90, 34 + Math.max(font.width(c.name()), font.width(money)));
            int x = g.guiWidth() - (int) ((width + 4) * in);
            // purple for a billion or more, green for the rest
            int accent = c.amount().endsWith("B") || c.amount().endsWith("T") ? 0xAA66FF : 0x55FF55;

            g.fill(x, y, x + width, y + 28, 0xD0222222);
            g.fill(x, y, x + 2, y + 28, color(accent, 1f));
            face(g, x + 6, y + 6, 2, 1f);
            g.text(font, c.name(), x + 28, y + 5, 0xFFFFFFFF);
            g.text(font, money, x + 28, y + 16, color(accent, 1f));
            y += 31;
        }
    }

    // a simple 8x8 pixel face
    private static void face(GuiGraphicsExtractor g, int x, int y, int s, float alpha) {
        g.fill(x, y, x + 8 * s, y + 8 * s, color(0xC68E6A, alpha));
        g.fill(x, y, x + 8 * s, y + 2 * s, color(0x3B2616, alpha));
        g.fill(x + s, y + 4 * s, x + 3 * s, y + 5 * s, color(0x2E4A8A, alpha));
        g.fill(x + 5 * s, y + 4 * s, x + 7 * s, y + 5 * s, color(0x2E4A8A, alpha));
        g.fill(x + 2 * s, y + 6 * s, x + 6 * s, y + 7 * s, color(0x6B3A2A, alpha));
    }

    // a triangle pointing up
    private static void triangle(GuiGraphicsExtractor g, int x, int top, int half, int height, int color) {
        for (int i = 0; i < height; i++) {
            int w = Math.max(1, half * (i + 1) / height);
            g.fill(x - w, top + i, x + w, top + i + 1, color);
        }
    }

    private static int color(int rgb, float alpha) {
        int a = Math.max(4, Math.min(255, (int) (alpha * 255)));
        return (a << 24) | rgb;
    }
}
