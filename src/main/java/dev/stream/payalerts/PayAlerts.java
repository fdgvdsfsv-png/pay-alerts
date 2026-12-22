package dev.stream.payalerts;

import java.util.ArrayDeque;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;

public class PayAlerts implements ClientModInitializer {
    // Change this if DonutSMP words its payment message differently.
    private static final Pattern PAID = Pattern.compile(
        "^(\\.?\\w{1,16}) paid you \\$\\s?([\\d,]+(?:\\.\\d+)?)\\s?([KMBT]?)\\.?$", Pattern.CASE_INSENSITIVE);

    // Tier thresholds and how long each tier stays on screen (ms).
    private static final double POPUP = 10e6, FIREWORKS = 100e6, JACKPOT = 250e6, NUKE = 500e6, BLACKHOLE = 1e9;
    private static final long[] LENGTH = {4000, 6000, 7000, 7000, 9000};

    private record Alert(String name, double amount, int tier) {}
    private final ArrayDeque<Alert> queue = new ArrayDeque<>();
    private final Random random = new Random();
    private Alert current;
    private long start;

    @Override
    public void onInitializeClient() {
        // Only server messages are read, so normal player chat is ignored.
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (overlay) return;
            Matcher m = PAID.matcher(message.getString().replaceAll("§.", "").trim());
            if (!m.matches()) return;
            double amount = Double.parseDouble(m.group(2).replace(",", ""));
            int unit = " KMBT".indexOf(m.group(3).isEmpty() ? " " : m.group(3).toUpperCase());
            add(m.group(1), amount * Math.pow(1000, unit));
        });

        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("payalerts", "alert"),
            (graphics, delta) -> draw(graphics));

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) ->
            dispatcher.register(ClientCommands.literal("payalert")
                .then(ClientCommands.literal("popup").executes(c -> { add("TestPlayer", POPUP); return 1; }))
                .then(ClientCommands.literal("fireworks").executes(c -> { add("TestPlayer", FIREWORKS); return 1; }))
                .then(ClientCommands.literal("jackpot").executes(c -> { add("TestPlayer", JACKPOT); return 1; }))
                .then(ClientCommands.literal("nuke").executes(c -> { add("TestPlayer", NUKE); return 1; }))
                .then(ClientCommands.literal("blackhole").executes(c -> { add("TestPlayer", BLACKHOLE); return 1; }))));
    }

    private void add(String name, double amount) {
        if (amount < POPUP) return;
        int tier = amount >= BLACKHOLE ? 4 : amount >= NUKE ? 3 : amount >= JACKPOT ? 2 : amount >= FIREWORKS ? 1 : 0;
        queue.add(new Alert(name, amount, tier));
    }

    private static void play(SoundEvent sound) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, 1.0F, 1.0F));
    }

    private static String money(double v) {
        if (v >= 1e12) return String.format("$%.2fT", v / 1e12);
        if (v >= 1e9) return String.format("$%.2fB", v / 1e9);
        if (v >= 1e6) return String.format("$%.2fM", v / 1e6);
        return String.format("$%.1fK", v / 1e3);
    }

    private void draw(GuiGraphicsExtractor g) {
        long now = System.currentTimeMillis();
        if (current == null || now - start > LENGTH[current.tier]) {
            current = queue.poll();
            if (current == null) return;
            start = now;
            play(switch (current.tier) {
                case 1 -> SoundEvents.FIREWORK_ROCKET_LARGE_BLAST;
                case 2 -> SoundEvents.UI_TOAST_CHALLENGE_COMPLETE;
                case 3 -> SoundEvents.LIGHTNING_BOLT_THUNDER;
                case 4 -> SoundEvents.END_PORTAL_SPAWN;
                default -> SoundEvents.PLAYER_LEVELUP;
            });
        }
        Font font = Minecraft.getInstance().font;
        long age = now - start;
        int w = g.guiWidth(), h = g.guiHeight(), tier = current.tier;

        if (tier == 0) {
            int x = w - (int) (170 * Math.min(1.0, age / 300.0));
            g.fill(x, 10, x + 160, 42, 0xDD101018);
            g.fill(x, 10, x + 3, 42, 0xFF55FF55);
            g.text(font, current.name, x + 10, 16, 0xFFFFFFFF);
            g.text(font, "sent " + money(current.amount), x + 10, 29, 0xFF55FF55);
            return;
        }

        int[] colors = {0xFFFF5555, 0xFFFFFF55, 0xFF55FF55, 0xFF55FFFF, 0xFFFF55FF};

        if (tier == 1) {
            // Fireworks: rings of sparks bursting one after another
            for (int i = 0; i < 9; i++) {
                long t = age - i * 500;
                if (t < 0 || t > 1200) continue;
                Random r = new Random(start + i);
                int cx = r.nextInt(Math.max(1, w)), cy = r.nextInt(Math.max(1, h / 2));
                for (int j = 0; j < 36; j++) {
                    double angle = j * Math.PI / 18, d = 70 * Math.sin(t / 1200.0 * Math.PI / 2);
                    dot(g, cx + Math.cos(angle) * d, cy + Math.sin(angle) * d + t * t / 40000.0, 3, colors[i % 5]);
                }
            }
        } else if (tier == 2) {
            // Jackpot: falling gold coins
            for (int i = 0; i < 120; i++) {
                Random r = new Random(i);
                double y = (r.nextInt(Math.max(1, h)) + age * (0.1 + r.nextDouble() * 0.15)) % h;
                dot(g, r.nextInt(Math.max(1, w)), y, 5, i % 3 == 0 ? 0xFFFFF2A0 : 0xFFFFC400);
            }
        } else if (tier == 3) {
            // Nuke: bomb falls, white flash, mushroom cloud
            if (age < 1200) {
                circle(g, w / 2, (int) (h * 0.8 * age / 1200), 10, 0xFF333333);
            } else {
                int grow = (int) Math.min(h / 4, (age - 1200) / 12);
                int base = (int) (h * 0.85), top = base - grow * 2;
                g.fill(w / 2 - grow / 4, top, w / 2 + grow / 4, base, 0xCCB34700);
                circle(g, w / 2, top, grow, 0xDDE25822);
                circle(g, w / 2 - grow, top + grow / 3, grow * 2 / 3, 0xDDB34700);
                circle(g, w / 2 + grow, top + grow / 3, grow * 2 / 3, 0xDDB34700);
                circle(g, w / 2, top - grow / 4, grow / 2, 0xEEFFC83D);
                int flash = (int) Math.max(0, 255 - (age - 1200) / 4);
                g.fill(0, 0, w, h, flash << 24 | 0xFFFFFF);
            }
        } else {
            // Black hole: screen darkens, matter spirals in
            int dark = (int) Math.min(150, age / 8);
            g.fill(0, 0, w, h, dark << 24);
            int size = (int) Math.min(h / 6, age / 15);
            for (int i = 0; i < 250; i++) {
                double p = ((age / 2500.0) + i / 250.0) % 1.0;
                double d = size + (1 - p) * w / 2, angle = i * 2.4 + p * 7;
                dot(g, w / 2.0 + Math.cos(angle) * d, h / 2.0 + Math.sin(angle) * d * 0.6, 3,
                    i % 2 == 0 ? 0xFFB266FF : 0xFFFF9933);
            }
            circle(g, w / 2, h / 2, size + 4, 0xFFFF9933);
            circle(g, w / 2, h / 2, size, 0xFF000000);
        }

        boolean spinning = tier == 2 && age < 2500;
        double shown = spinning ? random.nextDouble() * current.amount
            : current.amount * Math.min(1.0, age / 1500.0);
        int shake = (tier == 3 && age > 1200 && age < 2500) || (tier == 4 && age < 2000) ? random.nextInt(9) - 4 : 0;
        String[] titles = {"", "FIREWORKS!", "JACKPOT!", "NUKE!", "BLACK HOLE!"};

        g.pose().pushMatrix();
        g.pose().translate(w / 2f + shake, h / 6f + shake);
        g.pose().scale(tier >= 3 ? 3f : 2f);
        g.centeredText(font, titles[tier], 0, -14, colors[(int) (age / 150 % 5)]);
        g.centeredText(font, current.name, 0, 0, 0xFFFFFFFF);
        g.centeredText(font, money(shown), 0, 14, 0xFF55FF55);
        g.pose().popMatrix();
    }

    private static void dot(GuiGraphicsExtractor g, double x, double y, int size, int color) {
        g.fill((int) x, (int) y, (int) x + size, (int) y + size, color);
    }

    private static void circle(GuiGraphicsExtractor g, int x, int y, int radius, int color) {
        for (int dy = -radius; dy <= radius; dy++) {
            int half = (int) Math.sqrt(radius * radius - dy * dy);
            g.fill(x - half, y + dy, x + half, y + dy + 1, color);
        }
    }
}
